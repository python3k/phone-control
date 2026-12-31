package local.pcphone;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

// One cut-out figure, ready before it is placed: its views around it, each kept for the direction it was seen from
// (azimuth 0: the side seen when it was placed; elevation 0: level with its eye line). A 2D figure has one view; a 3D
// figure one per picture it was built from (ViewAngles for the angles). A figure with a mesh (FigureMesh) keeps it for the
// live 3D drawing; when that drawing was expected at build time it starts with its front view only and draws the rest
// (ViewsLater) on a low-priority thread the first time a picture of another side is asked for (blend, facing): the
// processor drawing, or the graphics chip without the live mesh. Until they are there the front view stands for all.
final class NpcFigure {

    // The share of a figure's height its eye line stands at; the elevation of the camera is measured from there.
    static final double EYE_SHARE = 0.9;

    static final class View {
        final double angleDegrees;
        final double elevationDegrees;
        final Bitmap picture;

        View(double angleDegrees, Bitmap picture) {
            this(angleDegrees, 0, picture);
        }

        View(double angleDegrees, double elevationDegrees, Bitmap picture) {
            this.angleDegrees = angleDegrees;
            this.elevationDegrees = elevationDegrees;
            this.picture = picture;
        }
    }

    // The two views shown from one direction, the second cross-faded over the first by secondWeight (0 to 0.5).
    static final class Blend {
        final View first;
        final View second;
        final double secondWeight;

        Blend(View first, View second, double secondWeight) {
            this.first = first;
            this.second = second;
            this.secondWeight = secondWeight;
        }

        boolean blended() {
            return second != first && secondWeight > 0;
        }
    }

    // One picture shown alone (a live mesh's front picture, for its outline, shadow and feet trim).
    static Blend still(Bitmap picture) {
        View only = new View(0, picture);
        return new Blend(only, only, 0);
    }

    // Draws every view, the front first; on the figure's later-views thread.
    interface ViewsLater {
        List<View> draw() throws Exception;
    }

    private static final ExecutorService LATER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "npc-views-later");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    static volatile Consumer<String> log = AppLog::info;

    final long id;
    final FigureMesh mesh;
    private final ViewsLater later;
    private final int plannedViews;
    private final AtomicBoolean asked = new AtomicBoolean();
    private volatile List<View> views;
    private volatile boolean complete;
    // A rigged GLB's animated NPC (drawn skinned in AR instead of the still mesh), set once after the build; or null.
    private volatile NpcActor actor;

    NpcFigure(long id, List<View> views) {
        this(id, views, null);
    }

    NpcFigure(long id, List<View> views, FigureMesh mesh) {
        this(id, views, mesh, null, views.size());
    }

    // firstViews: the views there now (at least the front); later draws all plannedViews when one is needed.
    NpcFigure(long id, List<View> firstViews, FigureMesh mesh, ViewsLater later, int plannedViews) {
        this.id = id;
        this.mesh = mesh;
        this.later = later;
        this.plannedViews = later == null ? firstViews.size() : plannedViews;
        this.views = Collections.unmodifiableList(new ArrayList<>(firstViews));
        this.complete = later == null;
    }

    static NpcFigure single(long id, Bitmap front) {
        return new NpcFigure(id, Collections.singletonList(new View(0, front)));
    }

    List<View> views() {
        return views;
    }

    void actor(NpcActor animated) {
        actor = animated;
    }

    NpcActor actor() {
        return actor;
    }

    // The views this figure has or will have: for the tray and the status.
    int viewCount() {
        return complete ? views.size() : plannedViews;
    }

    // How it shows (NpcStage.figureModesText): animated (a rigged GLB drawn skinned), animated-kept (one shown still),
    // mesh, mesh-kept (a mesh shown as pictures), splat, splat-kept (splats shown as pictures), views or 2d.
    String mode(boolean drawnAsMesh) {
        if (actor != null && mesh != null && !mesh.isSplat()) {
            return drawnAsMesh ? "animated" : "animated-kept";
        }
        if (mesh != null) {
            String kind = mesh.isSplat() ? "splat" : "mesh";
            return drawnAsMesh ? kind : kind + "-kept";
        }
        return viewCount() > 1 ? "views" : "2d";
    }

    // A 3D figure: a mesh or splat, or more than one view (as the thumbnail's 3D badge counts them). Only a 3D figure
    // turns (turn handle, two-finger twist); a 2D figure is one flat cut-out.
    boolean threeD() {
        return mesh != null || viewCount() > 1;
    }

    // True while the views of the other sides are not drawn yet.
    boolean viewsPending() {
        return !complete;
    }

    // The views of every side are wanted: they are drawn once, in the background, unless they are there or on their way;
    // after a failure the front view stays for every side.
    void needViews() {
        if (complete || !asked.compareAndSet(false, true)) {
            return;
        }
        LATER.execute(this::drawLater);
    }

    private void drawLater() {
        long started = System.nanoTime();
        String result;
        try {
            List<View> drawn = later.draw();
            if (drawn.isEmpty()) {
                throw new IllegalStateException("no views");
            }
            views = Collections.unmodifiableList(new ArrayList<>(drawn));
            complete = true;
            result = "views=" + drawn.size();
        } catch (Exception | OutOfMemoryError problem) {
            result = "failed: " + problem.getClass().getSimpleName() + ": " + problem.getMessage();
        }
        log.accept("npc mesh views later id=" + id + " " + result + " ms=" + (System.nanoTime() - started) / 1_000_000);
    }

    View front() {
        return views.get(0);
    }

    View facing(double cameraAngleDegrees) {
        needViews();
        List<View> views = this.views;
        double[] angles = new double[views.size()];
        for (int i = 0; i < angles.length; i++) {
            angles[i] = views.get(i).angleDegrees;
        }
        return views.get(Math.max(0, NpcMath.nearestView(angles, cameraAngleDegrees)));
    }

    Blend blend(double cameraAngleDegrees, double cameraElevationDegrees) {
        needViews();
        List<View> views = this.views;
        double[] angles = new double[views.size()];
        double[] elevations = new double[views.size()];
        for (int i = 0; i < angles.length; i++) {
            angles[i] = views.get(i).angleDegrees;
            elevations[i] = views.get(i).elevationDegrees;
        }
        ViewBlend pick = ViewBlend.of(angles, elevations, cameraAngleDegrees, cameraElevationDegrees);
        return new Blend(views.get(pick.first), views.get(pick.second), pick.secondWeight);
    }
}
