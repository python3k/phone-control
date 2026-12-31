package local.pcphone;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// NPCs for the session: a picture the user attaches is cut out ahead of time on a worker thread and waits (several
// pictures from the 3D+ button are built into one 3D figure by the chosen FigureBuilder instead); a tap on
// the camera picture anchors it there with ARCore and it is drawn as a flat sprite facing the screen each AR frame.
// Several figures stand at once: attaching another one adds it, and a figure still being placed is fixed where it
// stands first. The latest placed figure stays movable: a tap or a one-finger drag anywhere on the picture re-anchors
// its feet on the surface under the finger, where the yellow placing dot shows (no new cut-out), a pinch sets its
// height and a twist leans it, until Fix here. Editing is per figure (mockup L1_TAP_TO_ADJUST): tapping a figure's
// thumbnail makes it movable again (the one movable before is fixed where it stands), its X removes only that figure,
// and the eraser wipes all. A long press does nothing. A figure waiting or placed asks the camera for AR by itself.
// While no figure is movable, a two-finger twist on (or near) a placed figure turns it around its vertical axis
// (FigureYaw); while a 3D figure is movable, a press and sideways slide on the yellow turn handle beside its placing dot
// turns it the same way. Only 3D figures turn.
// The turn stays with the figure, also when it is moved later. Every adjustment of a placed figure (a move by tap or
// drag, a pinch and twist, a turn, a mirror flip) is one step of that figure's own history (FigureEdits): the undo and
// redo arrows at the pane's bottom step through the adjustable figure's history, and reset puts it back as it was
// when it was first placed, as a step that can be undone too. The eye on a placed figure's thumbnail hides
// it (FigureFlags) without removing it: it keeps its place and shape and comes back as it was when shown again.
// Nothing here reaches the AI or the disk: it goes when the conversation or session ends, the camera turns off or the
// pane closes, and (for placed ones) when AR ends. Main thread only, except the status getters,
// sprites(), blendFor(), heightFor(), leanFor(), hiddenNow() and outlined().
final class NpcStage {

    enum State { IDLE, CUTTING, READY, PLACING, FAILED }

    // A placed NPC as one AR frame shows it.
    static final class Sprite {
        final long id;
        final NpcMath.Billboard billboard;
        final Bitmap picture;
        // The second view cross-faded over the first by secondWeight; the same picture with weight 0 when there is one.
        final Bitmap second;
        final double secondWeight;
        final boolean tracking;
        final boolean movable;
        final double leanDegrees;
        final boolean guessed;
        final NpcGround.ProjectedShadow shadow;
        // The feet trim of the first view (NpcFeet.shift), across counted in the width of the rectangle drawn
        // (widthPerHeight), so every view moves the same distance and stays on the same feet.
        final double[] footShift;
        // A 3D figure (NpcFigure.threeD): the placing dot gets the turn handle beside it; a 2D one the mirror handle.
        final boolean turnable;

        Sprite(long id, NpcMath.Billboard billboard, NpcFigure.Blend blend, boolean tracking, boolean movable, double leanDegrees, boolean guessed,
               NpcGround.ProjectedShadow shadow, double[] footShift, boolean turnable) {
            this.id = id;
            this.turnable = turnable;
            this.billboard = billboard;
            this.picture = blend.first.picture;
            this.second = blend.second.picture;
            this.secondWeight = blend.blended() ? blend.secondWeight : 0;
            this.tracking = tracking;
            this.movable = movable;
            this.leanDegrees = leanDegrees;
            this.guessed = guessed;
            this.shadow = shadow;
            this.footShift = NpcFeet.inWidth(footShift, aspect(picture), widthPerHeight());
        }

        // The wider of the two views: the rectangle drawn, outlined and grabbed.
        double widthPerHeight() {
            return Math.max(aspect(picture), aspect(second));
        }

        static double aspect(Bitmap view) {
            return (double) view.getWidth() / view.getHeight();
        }
    }

    private static final class Placed {
        final NpcFigure figure;
        // The world point the anchor was made at; a dropped move anchors the figure here again.
        final float[] feet;
        final double frontAzimuth;
        // No surface was found under the finger: the feet stand at ArPlacement.FALLBACK_DISTANCE_M along the ray.
        final boolean guessed;
        volatile double heightM;
        volatile double leanDegrees;
        // The figure's own turn around its vertical axis (FigureYaw, two-finger twist), on top of frontAzimuth.
        volatile double turnDegrees;
        volatile boolean turned;

        Placed(NpcFigure figure, float[] feet, double frontAzimuth, boolean guessed, double heightM, double leanDegrees) {
            this.figure = figure;
            this.feet = feet;
            this.frontAzimuth = frontAzimuth;
            this.guessed = guessed;
            this.heightM = heightM;
            this.leanDegrees = leanDegrees;
        }
    }

    static final NpcStage shared = new NpcStage();
    static final String HEIGHT_KEY = "npc_height_m";
    static final double DEFAULT_HEIGHT_M = 1.7;
    static final double MIN_HEIGHT_M = 0.1;
    static final double MAX_HEIGHT_M = 10;
    static final int MAX_SIDE = 1600;
    static final int VIEW_MAX_HEIGHT = ViewFrame.MAX_HEIGHT_PX;
    static final int VIEW_MAX_WIDTH = 2 * ViewFrame.MAX_HEIGHT_PX;
    static final int MAX_VIEWS = 48;
    static final String CUTTING_TEXT = "Cutting out\u2026";
    static final String BUILDING_TEXT = "Building 3D\u2026";
    static final String BUILD_FAILED_TEXT = "3D build failed: ";
    static final String READY_TEXT = "Tap a spot to place";
    static final String UNAVAILABLE_TEXT = "AR not available: ";
    static final String PLACING_TEXT = "Placing\u2026";
    static final String NOT_MOVED_TEXT = "Could not move: ";
    static final String MOVE_HINT = "Tap or drag to move the dot, pinch to resize, twist to lean, then Fix here (by the dot: slide the arrows to turn a 3D figure, tap the mirror to flip a 2D one)";
    static final String GUESSED_TEXT = "No surface under the dot: distance guessed";
    // ArVision.placeNpc's source when neither the hit test nor the depth image found a surface.
    static final String GUESSED_SOURCE = "approx";
    static final String REMOVED_TEXT = "All figures removed";
    static final String WAITING_FIRST_TEXT = "Place or remove the waiting figure first";
    static final String HIDDEN_TEXT = "Hidden: tap its eye to show it";
    static final String UNDONE_TEXT = "Undone";
    static final String REDONE_TEXT = "Redone";
    static final String RESET_TEXT = "Back as it was placed";
    private static final long NONE = 0;
    // Older builds kept each cut-out here; nothing reads it, so it is only removed.
    private static final String OLD_CACHE_FOLDER = "npc";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<Long, Placed> placed = new LinkedHashMap<>();
    private final FigureFlags visibility = new FigureFlags();
    private final FigureFlags mirrors = new FigureFlags();
    private final FigureEdits edits = new FigureEdits();
    private volatile boolean canUndoNow;
    private volatile boolean canRedoNow;
    private volatile boolean canResetNow;
    private volatile long selectedNow = NONE;
    private volatile long animatedNow = NONE;
    // The next build's model key for a rigged GLB's animated NPC (the file's SHA-256, asked after the build).
    private java.util.function.Supplier<String> nextModelKey = () -> null;
    // Each mirrored picture, made once from its picture (weakly kept, as the drawing caches are).
    private static final Map<Bitmap, Bitmap> MIRRORED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<Bitmap, Bitmap>());
    private volatile String mirroredIdsNow = "";
    private volatile String hiddenIdsNow = "";
    private volatile String figureIdsNow = "";
    private volatile Map<Long, Placed> placedNow = new LinkedHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private Context context;
    private NpcCutout cutout;
    private NpcFigure pending;
    private State state = State.IDLE;
    private String message = "";
    private long nextId = 1;
    private volatile int generation;
    private long buildingId = NONE;
    private volatile int buildPercentNow = -1;
    private volatile String viewCountsNow = "";
    private volatile String figureModesNow = "";
    private volatile Set<Long> meshDrawnNow = new HashSet<>();
    private volatile String buildSourceNow = "";
    private volatile String buildBuilderNow = "";
    private volatile int buildTrianglesNow;
    private volatile int buildViewsNow;
    private volatile boolean pendingNow;
    private volatile boolean wantsArNow;
    private double[] tapWaiting;
    private final Set<Long> unanchored = new HashSet<>();
    private volatile int figuresNow;
    private double pendingHeightM = Double.NaN;
    private double pendingLeanDegrees;
    private double[] dragTarget;
    private boolean dragging;
    private int dragMoves;
    private long movableId = NONE;
    private long latestId = NONE;
    private volatile long outlinedNow = NONE;
    private volatile boolean movableNow;
    private volatile double currentHeightNow = DEFAULT_HEIGHT_M;
    private volatile double currentLeanNow;
    private String shownMessage = "";
    private volatile long cutoutMs;
    private volatile double heightM = DEFAULT_HEIGHT_M;

    private NpcStage() {
    }

    void start(Context appContext) {
        if (context != null) {
            return;
        }
        context = appContext.getApplicationContext();
        cutout = new NpcCutout(context);
        NpcMeshes.shared.start(context);
        File oldCache = new File(context.getCacheDir(), OLD_CACHE_FOLDER);
        worker.execute(() -> deleteOldCache(oldCache));
        heightM = context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE)
            .getFloat(HEIGHT_KEY, (float) DEFAULT_HEIGHT_M);
        NpcGroundSettings.load(context);
        NpcMeshSettings.load(context);
        FigureTextureSettings.load(context);
        currentHeightNow = heightM;
    }

    void listen(Runnable listener) {
        listeners.add(listener);
    }

    void unlisten(Runnable listener) {
        listeners.remove(listener);
    }

    State state() {
        return state;
    }

    // What the pane shows next to the thumbnail; empty when nothing. A ready figure follows AR's state.
    String message() {
        if (state == State.READY && READY_TEXT.equals(message)) {
            return NpcMath.readyText(ArStatus.mode(), ArStatus.reason());
        }
        if (message.isEmpty() && placing()) {
            return MOVE_HINT;
        }
        return message;
    }

    // True while a figure is being cut out, waits to be placed or stands placed: the camera then runs AR for it.
    boolean wantsAr() {
        return wantsArNow;
    }

    // The tray's thumbnails, one per figure in the order they were attached (the waiting one last), never in the map's
    // order; while a picture is cut out, an empty one (null) stands for it last.
    List<Bitmap> trayPictures() {
        List<Bitmap> pictures = new ArrayList<>();
        for (Long id : NpcMath.attachOrder(placed.keySet())) {
            pictures.add(placed.get(id).figure.front().picture);
        }
        if (pending != null) {
            pictures.add(pending.front().picture);
        } else if (state == State.CUTTING) {
            pictures.add(null);
        }
        return pictures;
    }

    // The figure ids behind trayPictures(), in the same order; NONE for the picture still being cut out.
    List<Long> trayIds() {
        List<Long> ids = NpcMath.attachOrder(placed.keySet());
        if (pending != null) {
            ids.add(pending.id);
        } else if (state == State.CUTTING) {
            ids.add(NONE);
        }
        return ids;
    }

    // The number of views behind each of trayIds(): 1 for a 2D figure, the pictures kept for a 3D one, 0 while one is
    // being cut out or built.
    List<Integer> trayViewCounts() {
        List<Integer> counts = new ArrayList<>();
        for (Long id : NpcMath.attachOrder(placed.keySet())) {
            counts.add(placed.get(id).figure.viewCount());
        }
        if (pending != null) {
            counts.add(pending.viewCount());
        } else if (state == State.CUTTING) {
            counts.add(0);
        }
        return counts;
    }

    // Behind each of trayIds(): true when that placed figure is hidden, false when it shows, null for a figure not placed
    // yet (cut out, built or waiting), which has no eye.
    List<Boolean> trayHidden() {
        List<Boolean> hiddenOnes = new ArrayList<>();
        for (Long id : NpcMath.attachOrder(placed.keySet())) {
            hiddenOnes.add(visibility.has(id));
        }
        if (pending != null || state == State.CUTTING) {
            hiddenOnes.add(null);
        }
        return hiddenOnes;
    }

    boolean hidden(long id) {
        return visibility.has(id);
    }

    // For the GL drawing on the AR thread: true while a placed figure is hidden.
    boolean hiddenNow(long id) {
        return visibility.hasNow(id);
    }

    // The eye on a placed figure's thumbnail (and npc hide|show N): hidden, the figure is not drawn nor grabbed, but
    // keeps its anchor, height, lean and turn, and its views and mesh go on in the background; shown, it is back as it
    // was. Hiding the adjustable figure fixes it first. False when the id is not a placed figure.
    boolean setHidden(long id, boolean hide) {
        if (!placed.containsKey(id)) {
            return false;
        }
        if (!visibility.set(id, hide)) {
            return true;
        }
        AppLog.info("npc " + (hide ? "hidden" : "shown") + " id=" + id);
        if (hide && placing() && movableId == id) {
            AppLog.info("npc fixed id=" + id + " (hidden)");
            endEdit();
            endGestures();
            generation++;
            forgetMovable();
            show(State.IDLE, "");
        } else {
            changed();
        }
        return true;
    }

    boolean toggleHidden(long id) {
        return setHidden(id, !visibility.has(id));
    }

    // Status: the ids of the placed figures in attach order ("1,2,4") and of the hidden ones among them ("2").
    String figureIdsText() {
        return figureIdsNow;
    }

    // Status: the mirrored figures among the placed ones ("3").
    String mirroredIdsText() {
        return mirroredIdsNow;
    }

    // True for a placed 2D figure that shows: only those mirror (the mirror handle beside the placing dot).
    boolean mirrorable(long id) {
        Placed one = placed.get(id);
        return one != null && !visibility.has(id) && !one.figure.threeD();
    }

    boolean mirrored(long id) {
        return mirrors.has(id);
    }

    // The mirror handle's tap: a 2D figure flips left to right, or back. The flag stays with the figure through Fix
    // here, moves and hide/show, like its turn. False when the id is not a placed, shown 2D figure.
    boolean toggleMirror(long id) {
        if (!mirrorable(id)) {
            return false;
        }
        boolean on = !mirrors.has(id);
        if (on) {
            mirrorOf(placed.get(id).figure.front().picture);
        }
        beginEdit(id);
        mirrors.set(id, on);
        endEdit();
        AppLog.info("npc mirrored id=" + id + " " + (on ? "on" : "off"));
        changed();
        return true;
    }

    // The picture flipped left to right: drawn through a matrix with scale x -1 (any thread).
    static Bitmap mirrorOf(Bitmap picture) {
        Bitmap known = MIRRORED.get(picture);
        if (known == null) {
            android.graphics.Matrix flip = new android.graphics.Matrix();
            flip.setScale(-1, 1);
            known = Bitmap.createBitmap(picture, 0, 0, picture.getWidth(), picture.getHeight(), flip, true);
            MIRRORED.put(picture, known);
        }
        return known;
    }

    String hiddenIdsText() {
        return hiddenIdsNow;
    }

    // The 3D build's progress (0 to 100) while one runs, else -1.
    int buildPercent() {
        return buildPercentNow;
    }

    // Status: what the latest 3D build was made from (pictures or file; empty before any), the triangles of its mesh
    // file (0 for pictures) and its views once built (0 while it runs or when it failed).
    String buildSource() {
        return buildSourceNow;
    }

    // The builder of the latest 3D build (views, hull, triposr or file); empty before any.
    String buildBuilder() {
        return buildBuilderNow;
    }

    int buildTriangles() {
        return buildTrianglesNow;
    }

    int buildViews() {
        return buildViewsNow;
    }

    // Status: the views of every figure in attach order, the waiting one last ("1,8"); empty when there is none.
    String viewCountsText() {
        return viewCountsNow;
    }

    // Which thumbnail has the yellow border: the figure cut out, waiting or being placed; -1 when all are fixed.
    int trayCurrent() {
        if (pending != null || state == State.CUTTING) {
            return placed.size();
        }
        if (!placing()) {
            return -1;
        }
        return NpcMath.attachOrder(placed.keySet()).indexOf(movableId);
    }

    // True while a figure exists: waiting to be placed, being placed or fixed. The eraser shows only then.
    boolean hasFigure() {
        return pending != null || !placed.isEmpty();
    }

    int figureCount() {
        return figuresNow;
    }

    // The eraser: every figure goes at once (their anchors too, and a running cut-out). False when there was nothing.
    boolean removeAll() {
        if (!hasFigure()) {
            return false;
        }
        int count = placed.size() + (pending != null ? 1 : 0);
        endGestures();
        generation++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        for (Long id : new ArrayList<>(placed.keySet())) {
            CameraService.npcRemove(id);
        }
        placed.clear();
        unanchored.clear();
        edits.clear();
        publishPlaced();
        forgetMovable();
        AppLog.info("npc removed all: " + count + " (eraser)");
        show(State.IDLE, "");
        return true;
    }

    // A tap on a placed figure's thumbnail: it becomes the movable one again (dot, drag, pinch, twist, Fix here); the one
    // movable before is fixed where it stands and a move still in flight for it is dropped. False when the id is not a
    // placed figure, or while a figure waits or is cut out (the tray then shows WAITING_FIRST_TEXT).
    boolean select(long id) {
        if (!placed.containsKey(id)) {
            return false;
        }
        if (pending != null || state == State.CUTTING || visibility.has(id)) {
            return false;
        }
        if (placing() && movableId == id) {
            return true;
        }
        if (placing()) {
            AppLog.info("npc fixed id=" + movableId + " (another figure picked)");
        }
        endEdit();
        endGestures();
        generation++;
        movableId = id;
        AppLog.info("npc adjust id=" + id + " (thumbnail)");
        show(State.IDLE, "");
        return true;
    }

    // A thumbnail's X on a placed figure: only that figure goes, with its anchor; a move in flight for it is dropped.
    boolean remove(long id) {
        if (!placed.containsKey(id)) {
            return false;
        }
        boolean wasMovable = placing() && movableId == id;
        placed.remove(id);
        unanchored.remove(id);
        edits.forget(id);
        publishPlaced();
        CameraService.npcRemove(id);
        AppLog.info("npc removed id=" + id + " (thumbnail X)");
        if (latestId == id) {
            latestId = NONE;
        }
        if (wasMovable) {
            endGestures();
            generation++;
            forgetMovable();
            show(State.IDLE, "");
        } else {
            changed();
        }
        return true;
    }

    // A new anchor at the figure's world point; while AR does not track it waits and goes once it does (arChanged).
    private void anchor(long id, float[] feet) {
        unanchored.remove(id);
        if (!CameraService.npcRestore(id, feet, () -> { }, why -> handler.post(() -> notAnchored(id, feet, why)))) {
            unanchored.add(id);
        }
    }

    private void notAnchored(long id, float[] feet, String why) {
        Placed one = placed.get(id);
        if (one != null && one.feet == feet) {
            unanchored.add(id);
            AppLog.info("npc anchor id=" + id + " waits for AR: " + why);
        }
    }

    private void endGestures() {
        tapWaiting = null;
        dragTarget = null;
        dragging = false;
    }

    // True while there is something to discard: a cut-out running, a figure waiting or one still being placed.
    boolean discardable() {
        return pending != null || state == State.CUTTING || placing();
    }

    boolean hasPending() {
        return pending != null;
    }

    boolean pendingNow() {
        return pendingNow;
    }

    int placedCount() {
        return placedNow.size();
    }

    // For the feet trim's log line, any thread: each placed figure's shift up from its picture's bottom, by id.
    List<String> footOffsets() {
        List<String> offsets = new ArrayList<>();
        Map<Long, Placed> now = placedNow;
        for (Long id : NpcMath.attachOrder(now.keySet())) {
            offsets.add(NpcFeet.offsetText(id, NpcFeet.of(id, now.get(id).figure.front().picture)));
        }
        return offsets;
    }

    // A placed figure follows drags and pinches: the pane shows "Fix here".
    boolean placing() {
        return movable();
    }

    boolean movableNow() {
        return movableNow;
    }

    // The height of the movable figure, else of the latest placed one, else the default for the next one.
    double currentHeightNow() {
        return currentHeightNow;
    }

    // The movable figure's height; the default when none is movable.
    double movableHeightM() {
        return placing() ? placed.get(movableId).heightM : heightM;
    }

    // A pinch while placing: the movable figure's own height, clamped; it grows from its feet.
    void setMovableHeight(double metres) {
        if (!placing()) {
            return;
        }
        beginEdit(movableId);
        placed.get(movableId).heightM = FigurePinch.clamp(metres);
        currentHeightNow = placed.get(movableId).heightM;
    }

    // The movable figure's lean in the picture, degrees; 0 when none is movable.
    double movableLeanDegrees() {
        return placing() ? placed.get(movableId).leanDegrees : 0;
    }

    double currentLeanNow() {
        return currentLeanNow;
    }

    // A twist while placing: the movable figure leans around its feet; it keeps the lean when dragged.
    void setMovableLean(double degrees) {
        if (!placing()) {
            return;
        }
        beginEdit(movableId);
        placed.get(movableId).leanDegrees = FigureTwist.wrap(degrees);
        currentLeanNow = placed.get(movableId).leanDegrees;
    }

    void movableLeanDone() {
        endEdit();
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc lean id=%d deg=%.0f (twist)", movableId, placed.get(movableId).leanDegrees));
        }
        changed();
    }

    void movableHeightDone() {
        endEdit();
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc height id=%d m=%.2f (pinch)", movableId, placed.get(movableId).heightM));
        }
        changed();
    }

    // True when a tap places a figure: only one waiting to be placed. A figure being placed moves by moveTo instead.
    boolean takesTaps() {
        return pending != null;
    }

    // The figure stays where it is and as tall as it is; tapping its thumbnail makes it movable again.
    void fix() {
        if (!placing()) {
            return;
        }
        endEdit();
        endGestures();
        AppLog.info("npc fixed id=" + movableId);
        forgetMovable();
        changed();
    }

    long cutoutMs() {
        return cutoutMs;
    }

    double heightM() {
        return heightM;
    }

    // null when done, else why not
    String setHeight(double metres) {
        if (!(metres >= MIN_HEIGHT_M && metres <= MAX_HEIGHT_M)) {
            return "height must be between " + MIN_HEIGHT_M + " and " + MAX_HEIGHT_M + " m";
        }
        heightM = metres;
        if (context != null) {
            context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putFloat(HEIGHT_KEY, (float) metres).apply();
        }
        AppLog.info("npc height " + metres + " m");
        changed();
        return null;
    }

    // Attach: the figure being placed is fixed where it stands, a figure still waiting gives way to the new
    // one, and the picture is cut out on the worker; earlier figures stay.
    void upload(Uri picture) {
        if (context == null) {
            return;
        }
        int ticket = ++generation;
        long id = nextId++;
        endEdit();
        if (placing()) {
            AppLog.info("npc fixed id=" + movableId + " (new picture)");
            forgetMovable();
        }
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        endGestures();
        buildingId = NONE;
        buildPercentNow = -1;
        show(State.CUTTING, CUTTING_TEXT);
        ContentResolver resolver = context.getContentResolver();
        worker.execute(() -> {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                Bitmap source = decode(resolver, picture, MAX_SIDE, MAX_SIDE);
                Bitmap figure = cutout.cut(source);
                long took = SystemClock.elapsedRealtime() - startedAt;
                if (figure == null) {
                    handler.post(() -> cutFailed(ticket, "no subject found in the picture"));
                    return;
                }
                AppLog.info("npc cutout ms=" + took + " size=" + figure.getWidth() + "x" + figure.getHeight() + " source=" + source.getWidth() + "x" + source.getHeight());
                handler.post(() -> cutDone(ticket, NpcFigure.single(id, figure), took));
            } catch (Exception | OutOfMemoryError problem) {
                AppLog.info("npc cutout failed: " + problem.getClass().getSimpleName() + ": " + problem.getMessage());
                handler.post(() -> cutFailed(ticket, "the cut-out failed (" + problem.getClass().getSimpleName() + ")"));
            } finally {
                cutout.release();
            }
        });
    }

    // 3D+: the pictures, each with its {azimuth, elevation}, become one 3D figure through the FigureBuilder chosen in
    // the angle sheet (kind; null: the stored one) on the worker, decoded one at a time no taller than VIEW_MAX_HEIGHT.
    void uploadViews(List<Uri> pictures, double[][] angles, FigureBuilders.Kind kind) {
        if (context == null || pictures.isEmpty()) {
            return;
        }
        ContentResolver resolver = context.getContentResolver();
        List<AngledPicture> angled = new ArrayList<>();
        for (int i = 0; i < pictures.size(); i++) {
            Uri picture = pictures.get(i);
            angled.add(new AngledPicture(() -> decode(resolver, picture, VIEW_MAX_WIDTH, VIEW_MAX_HEIGHT), angles[i][0], angles[i][1]));
        }
        build(FigureInput.pictures(angled), "pictures=" + pictures.size(), kind == null ? FigureBuilders.stored(context) : kind);
    }

    // 3D+ long press: one 3D file (OBJ or PLY; bytes -1 when unknown) becomes one 3D figure through MeshFileBuilder. The
    // file's SHA-256 is taken while it is read: a rigged GLB's animated NPC keeps its saved poses under it, as the
    // full-screen viewer does for the same file in the chat.
    void uploadFile(Uri file, String name, long bytes) {
        if (context == null) {
            return;
        }
        ContentResolver resolver = context.getContentResolver();
        java.security.MessageDigest digest = sha256();
        nextModelKey = () -> digest == null ? null : hex(digest.digest());
        build(FigureInput.file(name, bytes, () -> {
            InputStream stream = resolver.openInputStream(file);
            if (stream == null) {
                throw new IOException("the file could not be opened");
            }
            if (digest == null) {
                return stream;
            }
            digest.reset();
            return new java.security.DigestInputStream(stream, digest);
        }), "file bytes=" + bytes, FigureBuilders.stored(context));
    }

    private static java.security.MessageDigest sha256() {
        try {
            return java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        }
        return out.toString();
    }

    // As with upload(), the figure being placed is fixed and a waiting one gives way. Progress shows on the new
    // thumbnail.
    private void build(FigureInput input, String what, FigureBuilders.Kind kind) {
        java.util.function.Supplier<String> modelKey = nextModelKey;
        nextModelKey = () -> null;
        int ticket = ++generation;
        long id = nextId++;
        endEdit();
        if (placing()) {
            AppLog.info("npc fixed id=" + movableId + " (new 3D figure)");
            forgetMovable();
        }
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        endGestures();
        buildingId = id;
        buildPercentNow = 0;
        buildSourceNow = input.kind();
        buildBuilderNow = input.isFile() ? FigureInput.FILE : kind.code();
        buildTrianglesNow = 0;
        buildViewsNow = 0;
        show(State.CUTTING, BUILDING_TEXT);
        MeshPlan plan = MeshPlan.of(NpcMeshSettings.live, ArDrawSettings.gpuOn(context));
        FigureBuilder builder = FigureBuilders.create(kind, cutout, input, MeshFit.stored(context), HullSettings.stored(context), DepthSettings.stored(context), plan);
        AppLog.info("npc 3d build id=" + id + " " + what + " builder=" + buildBuilderNow + " keeps=" + plan.describe());
        FigureBuilder.Progress progress = new FigureBuilder.Progress() {
            @Override
            public void at(int done, int total) {
                int percent = total <= 0 ? 0 : Math.max(0, Math.min(100, done * 100 / total));
                handler.post(() -> buildProgress(ticket, percent));
            }

            @Override
            public boolean cancelled() {
                return ticket != generation;
            }
        };
        worker.execute(() -> {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                NpcFigure figure = builder.build(id, input, progress);
                long took = SystemClock.elapsedRealtime() - startedAt;
                if (builder instanceof MeshFileBuilder) {
                    buildTrianglesNow = ((MeshFileBuilder) builder).triangles();
                    GlbModel rigged = ((MeshFileBuilder) builder).rigged();
                    if (rigged != null && ticket == generation) {
                        animate(figure, rigged, modelKey.get());
                    }
                }
                AppLog.info("npc 3d built id=" + id + " views=" + figure.views().size() + " ms=" + took);
                handler.post(() -> buildDone(ticket, figure, took));
            } catch (Exception | OutOfMemoryError problem) {
                AppLog.info("npc 3d build failed id=" + id + ": " + problem.getClass().getSimpleName() + ": " + problem.getMessage());
                String why = problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage();
                handler.post(() -> buildFailed(ticket, why));
            } finally {
                cutout.release();
            }
        });
    }

    // On the worker: a rigged GLB's figure gets its animated NPC (NpcActor), drawn skinned in AR from then on; a failure
    // leaves it standing still as before.
    private void animate(NpcFigure figure, GlbModel rigged, String key) {
        long started = SystemClock.elapsedRealtime();
        try {
            NpcActor actor = NpcActor.load(context, rigged, key == null ? "ar-" + figure.id : key);
            figure.actor(actor);
            if (figure.mesh != null) {
                figure.mesh.dropPacked();
            }
            AppLog.info("npc ar animated id=" + figure.id + " joints=" + rigged.rig.jointCount + " clips=" + rigged.rig.clips.size()
                + " playing=" + actor.animator.player.playing() + " body_fit_ms=" + actor.bodyFitMs + " ms=" + (SystemClock.elapsedRealtime() - started)
                + " model=" + actor.key);
        } catch (Exception | OutOfMemoryError problem) {
            AppLog.info("npc ar animation unavailable id=" + figure.id + ": " + problem.getClass().getSimpleName() + ": " + problem.getMessage()
                + "; the figure stands still");
        }
    }

    private void buildProgress(int ticket, int percent) {
        if (ticket == generation && state == State.CUTTING && percent > buildPercentNow) {
            buildPercentNow = percent;
            changed();
        }
    }

    private void buildDone(int ticket, NpcFigure figure, long took) {
        if (ticket != generation) {
            return;
        }
        buildViewsNow = figure.viewCount();
        buildingId = NONE;
        buildPercentNow = -1;
        cutDone(ticket, figure, took);
    }

    private void buildFailed(int ticket, String why) {
        if (ticket != generation) {
            return;
        }
        buildingId = NONE;
        buildPercentNow = -1;
        show(State.FAILED, BUILD_FAILED_TEXT + why);
    }

    // The X on the thumbnail being cut out or waiting (and `npc clear`): a running cut-out, the waiting figure and the
    // one still being placed go; fixed ones stay.
    void discardCurrent() {
        generation++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        endGestures();
        if (movableId != NONE && placed.remove(movableId) != null) {
            edits.forget(movableId);
            publishPlaced();
            CameraService.npcRemove(movableId);
            AppLog.info("npc discarded id=" + movableId + " (tray X)");
        }
        forgetMovable();
        show(State.IDLE, "");
        AppLog.info("npc pending discarded");
    }

    // A tap at upright picture shares of the shown frame; true when the waiting figure took it and is placed there.
    // Before AR tracks, the latest tap is kept and used once it does.
    boolean placeAt(double across, double down, int turn) {
        NpcFigure figure = pending;
        if (figure == null || state == State.PLACING) {
            return false;
        }
        ArView view = CameraService.arView();
        if (view == null || !view.tracking) {
            tapWaiting = new double[] {across, down, turn};
            AppLog.info("npc tap kept until AR tracks");
            changed();
            return true;
        }
        tapWaiting = null;
        if (!anchorAt(figure, across, down, turn)) {
            tapWaiting = new double[] {across, down, turn};
            show(State.READY, READY_TEXT);
            return true;
        }
        show(State.PLACING, PLACING_TEXT);
        return true;
    }

    // A tap while placing: the movable figure's feet go to the surface under this point (upright picture shares), as a
    // drag does, as a step of its own; while a placement is in flight the point waits and goes when it returns.
    void moveTo(double across, double down, int turn) {
        if (!placing()) {
            return;
        }
        beginEdit(movableId);
        if (state == State.PLACING) {
            dragTarget = new double[] {across, down, turn};
            return;
        }
        moveMovable(across, down, turn);
    }

    // A drag of the movable figure: its feet go to this point (upright picture shares). One AR placement is in flight
    // at a time; the newest point waits and goes when it returns, so the moves follow the AR frames.
    void dragTo(double across, double down, int turn) {
        if (!placing()) {
            return;
        }
        beginEdit(movableId);
        dragging = true;
        if (state == State.PLACING) {
            dragTarget = new double[] {across, down, turn};
            return;
        }
        moveMovable(across, down, turn);
    }

    void dragEnd() {
        if (!dragging) {
            return;
        }
        dragging = false;
        AppLog.info("npc dragged id=" + movableId + " moves=" + dragMoves);
        dragMoves = 0;
        if (state != State.PLACING) {
            sendDragTarget();
        }
        if (state != State.PLACING) {
            endEdit();
            changed();
        }
    }

    boolean dragging() {
        return dragging;
    }

    private void moveMovable(double across, double down, int turn) {
        ArView view = CameraService.arView();
        if (view == null || !view.tracking || !anchorAt(placed.get(movableId).figure, across, down, turn)) {
            return;
        }
        show(State.PLACING, "");
    }

    private void sendDragTarget() {
        double[] target = dragTarget;
        dragTarget = null;
        if (target != null && placing()) {
            moveMovable(target[0], target[1], (int) target[2]);
        }
    }

    private boolean anchorAt(NpcFigure figure, double across, double down, int turn) {
        double[] sensor = ArMath.uprightToSensor(across, down, turn);
        int ticket = generation;
        return CameraService.npcPlace(figure.id, sensor[0], sensor[1],
            (feet, camera, source) -> handler.post(() -> placedAt(ticket, figure, feet, camera, source)),
            why -> handler.post(() -> notPlaced(ticket, figure, why)));
    }

    // AR's state or frame changed: a tap kept while AR was starting is placed once it tracks, and the pane follows.
    void arChanged() {
        double[] tap = tapWaiting;
        ArView view = CameraService.arView();
        boolean waiting = pending != null && state == State.READY;
        if (tap != null && waiting && view != null && view.tracking) {
            placeAt(tap[0], tap[1], (int) tap[2]);
            return;
        }
        if (!unanchored.isEmpty() && view != null && view.tracking) {
            for (Long id : new ArrayList<>(unanchored)) {
                Placed one = placed.get(id);
                if (one == null) {
                    unanchored.remove(id);
                } else {
                    anchor(id, one.feet);
                }
            }
        }
        String shown = message();
        if (!shown.equals(shownMessage)) {
            changed();
        }
    }

    // For the GL drawing on the AR thread: the views a placed NPC shows from this camera position (the two nearest
    // the camera's direction around it, cross-faded), or null when it is not placed.
    NpcFigure.Blend blendFor(long id, float[] feet, float[] camera) {
        Placed one = placedNow.get(id);
        return one == null || visibility.hasNow(id) ? null : blendOf(id, one, feet, camera);
    }

    // A mirrored 2D figure shows its picture flipped left to right (mirrorOf), so every path that draws from the blend
    // (canvas, GL, shadow, feet trim, outline) shows it mirrored.
    private NpcFigure.Blend blendOf(long id, Placed one, float[] feet, float[] camera) {
        if (mirrors.hasNow(id) && !one.figure.threeD()) {
            return NpcFigure.still(mirrorOf(one.figure.front().picture));
        }
        return one.figure.blend(FigureYaw.viewAzimuth(NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth, one.turnDegrees), ViewBlend.cameraElevationDegrees(feet, one.heightM, camera));
    }

    // For the GL drawing on the AR thread: a placed NPC's mesh for the live 3D drawing, or null when it has none, is not
    // placed, or npc-mesh-live is off.
    FigureMesh liveMeshFor(long id) {
        Placed one = placedNow.get(id);
        return one == null || !NpcMeshSettings.live ? null : one.figure.mesh;
    }

    // For the AR thread: a placed figure's animated NPC, or null when it has none or is not placed.
    NpcActor actorFor(long id) {
        Placed one = placedNow.get(id);
        return one == null ? null : one.figure.actor();
    }

    // Main thread: a placed figure's animated NPC, or null.
    NpcActor actorNow(long id) {
        Placed one = placed.get(id);
        return one == null ? null : one.figure.actor();
    }

    // Main thread: the placed animated figure the controls and the npc commands act on (ArNpcHost.choose): the adjustable
    // one when it is animated, else the one chosen before, else the one placed last, while placed, animated and shown.
    long animatedNow() {
        return animatedNow;
    }

    // For the GL drawing on the AR thread: the turn of a placed NPC around its vertical axis (MeshLive.yawDegrees): the
    // direction it faced when placed plus its own turn (FigureYaw).
    double frontAzimuthFor(long id) {
        Placed one = placedNow.get(id);
        return one == null ? 0 : FigureYaw.facing(one.frontAzimuth, one.turnDegrees);
    }

    // The placed 3D figure that is drawn at or near this point of the view (nearest first), or 0 when none; fit: the
    // pane's picture rectangle, margin: view pixels around each figure. Main thread, for a two-finger twist, which turns
    // only 3D figures (a flat 2D cut-out has no sides to show).
    long figureAt(PictureFit fit, float x, float y, float margin) {
        ArView view = CameraService.arView();
        if (fit == null || view == null) {
            return NONE;
        }
        List<Sprite> shown = sprites(view);
        for (int i = shown.size() - 1; i >= 0; i--) {
            Sprite sprite = shown.get(i);
            float[] corners = ArGlRenderer.spriteOnSurface(sprite.billboard, sprite.widthPerHeight(), sprite.leanDegrees, sprite.footShift, fit);
            if (corners != null && NpcMath.coversNear(corners, x, y, margin) && turnable(sprite.id)) {
                return sprite.id;
            }
        }
        return NONE;
    }

    // True for a placed 3D figure that shows: only those turn (twist on a fixed one, the turn handle while placing).
    boolean turnable(long id) {
        Placed one = placed.get(id);
        return one != null && !visibility.has(id) && one.figure.threeD();
    }

    // A placed figure's own turn (FigureYaw), degrees 0..360; 0 when it is not placed.
    double turnDegrees(long id) {
        Placed one = placed.get(id);
        return one == null ? 0 : one.turnDegrees;
    }

    // A two-finger twist on a placed figure: it turns around its vertical axis; no views are rendered again.
    void setTurn(long id, double degrees) {
        Placed one = placed.get(id);
        if (one == null || !turnable(id)) {
            return;
        }
        beginEdit(id);
        one.turnDegrees = FigureYaw.wrap360(degrees);
        one.turned = true;
    }

    // The end of a turn; how: twist or button, for the log.
    void turnDone(long id, String how) {
        endEdit();
        Placed one = placed.get(id);
        if (one != null) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc rotated id=%d yaw=%.0f (%s)", id, one.turnDegrees, how));
        }
        changed();
    }

    // Status: how each figure is shown, in attach order, the waiting one last: 2d (one picture), views (pictures around
    // it), mesh (drawn as a live mesh in the latest GL frame) or mesh-kept (it has a mesh, but shows pictures now:
    // waiting, processor drawing, npc-mesh-live off or a GL failure); splat and splat-kept likewise for splat figures.
    String figureModesText() {
        return figureModesNow;
    }

    // For the GL drawing on the AR thread: the figures it drew as live meshes in this frame.
    void meshesDrawn(Set<Long> ids) {
        if (!ids.equals(meshDrawnNow)) {
            meshDrawnNow = ids;
            handler.post(this::changed);
        }
    }

    // For the GL drawing on the AR thread: a placed NPC's own height (pinch while placing), or 0 when it is not placed.
    double heightFor(long id) {
        Placed one = placedNow.get(id);
        return one == null ? 0 : one.heightM;
    }

    // For the GL drawing on the AR thread: a placed NPC's lean in the picture (twist while placing), degrees.
    double leanFor(long id) {
        Placed one = placedNow.get(id);
        return one == null ? 0 : one.leanDegrees;
    }

    boolean outlined(long id) {
        return id == outlinedNow;
    }

    // The placed NPCs as this AR frame shows them, farthest first, each with the views nearest the camera's direction;
    // hidden ones are left out, so neither the drawing, its shadows and outline nor figureAt sees them.
    List<Sprite> sprites(ArView view) {
        List<Sprite> sprites = new ArrayList<>();
        Map<Long, Placed> now = placedNow;
        if (view == null || now.isEmpty()) {
            return sprites;
        }
        float[] camera = ArMath.translation(view.pose);
        for (Long id : NpcMath.farthestFirst(view.npcs, camera)) {
            Placed one = now.get(id);
            if (one == null || visibility.hasNow(id)) {
                continue;
            }
            float[] feet = view.npcs.get(id);
            NpcMath.Billboard billboard = NpcMath.billboard(feet, one.heightM, view.pose, view.model, view.turn);
            if (billboard == null) {
                continue;
            }
            // The shadow and the feet trim follow the view shown most (the nearest one), so they match its cut-out.
            NpcFigure.Blend blend = blendOf(id, one, feet, camera);
            Bitmap picture = blend.first.picture;
            sprites.add(new Sprite(id, billboard, blend, view.tracking, id == outlinedNow, one.leanDegrees, one.guessed,
                NpcShadow.under(id, picture, feet, one.heightM, view.pose, view.model, view.turn), NpcFeet.shift(id, picture), one.figure.threeD()));
        }
        return sprites;
    }

    void clearPlaced(String reason) {
        int count = placed.size();
        unanchored.clear();
        placed.clear();
        edits.clear();
        forgetMovable();
        publishPlaced();
        CameraService.npcRemoveAll(reason);
        if (count > 0) {
            AppLog.info("npc placed cleared: " + count + " (" + reason + ")");
        }
        changed();
    }

    // The anchors went with AR, and with them the placed figures; a figure waiting stays.
    void arEnded() {
        handler.post(() -> {
            if (!placed.isEmpty()) {
                AppLog.info("npc placed figures gone with AR: " + placed.size());
            }
            placed.clear();
            unanchored.clear();
            edits.clear();
            endGestures();
            forgetMovable();
            publishPlaced();
            if (state == State.PLACING) {
                show(pending != null ? State.READY : State.IDLE, pending != null ? READY_TEXT : "");
            } else {
                changed();
            }
        });
    }

    // Session end, conversation change or camera off: every figure and the loaded model go.
    void clear(String reason) {
        boolean had = pending != null || !placed.isEmpty() || state != State.IDLE;
        generation++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        unanchored.clear();
        endGestures();
        placed.clear();
        edits.clear();
        forgetMovable();
        publishPlaced();
        CameraService.npcRemoveAll(reason);
        show(State.IDLE, "");
        NpcCutout model = cutout;
        worker.execute(() -> {
            if (model != null) {
                model.release();
            }
        });
        if (had) {
            AppLog.info("npc cleared: " + reason);
        }
    }

    private void cutDone(int ticket, NpcFigure figure, long took) {
        if (ticket != generation) {
            return;
        }
        cutoutMs = took;
        pending = figure;
        show(State.READY, READY_TEXT);
    }

    private void cutFailed(int ticket, String why) {
        if (ticket != generation) {
            return;
        }
        show(State.FAILED, why);
    }

    private void placedAt(int ticket, NpcFigure figure, float[] feet, float[] camera, String source) {
        boolean moved = pending == null && figure.id == movableId && placed.containsKey(figure.id);
        if (ticket != generation || (pending != figure && !moved)) {
            Placed kept = placed.get(figure.id);
            if (kept == null) {
                CameraService.npcRemove(figure.id);
            } else {
                anchor(figure.id, kept.feet);
            }
            return;
        }
        double height = moved ? placed.get(figure.id).heightM : Double.isNaN(pendingHeightM) ? heightM : pendingHeightM;
        double lean = moved ? placed.get(figure.id).leanDegrees : pendingLeanDegrees;
        boolean guessed = GUESSED_SOURCE.equals(source);
        Placed before = moved ? placed.get(figure.id) : null;
        Placed now = new Placed(figure, feet, NpcMath.azimuthDegrees(feet, camera), guessed, height, lean);
        if (before != null && before.turned) {
            now.turnDegrees = FigureYaw.yawAfterMove(before.frontAzimuth, before.turnDegrees, now.frontAzimuth);
            now.turned = true;
        }
        placed.put(figure.id, now);
        publishPlaced();
        if (!moved) {
            pending = null;
            pendingHeightM = Double.NaN;
            pendingLeanDegrees = 0;
            movableId = figure.id;
            edits.added(figure.id, pose(figure.id));
        }
        latestId = figure.id;
        boolean midDrag = moved && (dragging || dragTarget != null);
        if (midDrag) {
            dragMoves++;
        } else {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc %s id=%d source=%s feet=%.2f,%.2f,%.2f height=%.2f lean=%.0f",
                moved ? "moved" : "placed", figure.id, source, feet[0], feet[1], feet[2], height, lean));
        }
        if (moved && !midDrag) {
            endEdit();
        }
        show(State.IDLE, guessed ? GUESSED_TEXT : "");
        sendDragTarget();
    }

    private void notPlaced(int ticket, NpcFigure figure, String why) {
        if (ticket != generation) {
            return;
        }
        if (pending == figure) {
            AppLog.info("npc not placed: " + why);
            show(State.READY, "Could not place: " + why);
        } else if (dragging || dragTarget != null) {
            show(State.IDLE, "");
            sendDragTarget();
        } else {
            AppLog.info("npc not moved: " + why);
            endEdit();
            show(State.IDLE, NOT_MOVED_TEXT + why);
        }
    }

    // The undo arrow: the adjustable figure goes one step back in its own history (a move in flight is dropped). False
    // when no figure is adjustable or it has nothing to undo.
    boolean undo() {
        return step(UNDONE_TEXT);
    }

    // The redo arrow: the step undone last is made again.
    boolean redo() {
        return step(REDONE_TEXT);
    }

    // Reset: the adjustable figure stands, faces, sizes, leans and turns as when it was first placed (feet at that
    // world point, its height and lean then, no own turn, not mirrored); one undoable step. False when no figure is
    // adjustable or it already stands so.
    boolean reset() {
        return step(RESET_TEXT);
    }

    private boolean step(String what) {
        if (!placing()) {
            return false;
        }
        long id = movableId;
        endEdit();
        FigurePose now = pose(id);
        FigurePose to = UNDONE_TEXT.equals(what) ? edits.undo(id, now) : REDONE_TEXT.equals(what) ? edits.redo(id, now) : edits.reset(id, now);
        if (to == null) {
            return false;
        }
        endGestures();
        generation++;
        apply(id, to);
        AppLog.info(String.format(java.util.Locale.ROOT, "npc %s id=%d height=%.2f lean=%.0f yaw=%.0f mirrored=%b",
            UNDONE_TEXT.equals(what) ? "undo" : REDONE_TEXT.equals(what) ? "redo" : "reset", id, to.heightM, to.leanDegrees, to.turnDegrees, to.mirrored));
        show(State.IDLE, "");
        return true;
    }

    // Status: the adjustable figure has something to undo, to redo, or stands otherwise than when it was placed.
    boolean canUndoNow() {
        return canUndoNow;
    }

    boolean canRedoNow() {
        return canRedoNow;
    }

    boolean canResetNow() {
        return canResetNow;
    }

    // The adjustable figure (yellow border, outline and placing dot) the arrows and reset act on, or 0.
    long selectedNow() {
        return selectedNow;
    }

    // What the user can adjust on a placed figure, as it is now; null when it is not placed.
    private FigurePose pose(long id) {
        Placed one = placed.get(id);
        if (one == null) {
            return null;
        }
        return new FigurePose(one.feet, one.frontAzimuth, one.guessed, one.heightM, one.leanDegrees, one.turnDegrees, one.turned, mirrors.has(id));
    }

    // The figure takes this pose; it gets a new anchor only when its feet go to another world point.
    private void apply(long id, FigurePose pose) {
        Placed old = placed.get(id);
        Placed now = new Placed(old.figure, pose.feet, pose.frontAzimuth, pose.guessed, pose.heightM, pose.leanDegrees);
        now.turnDegrees = pose.turnDegrees;
        now.turned = pose.turned;
        placed.put(id, now);
        publishPlaced();
        if (pose.mirrored) {
            mirrorOf(old.figure.front().picture);
        }
        mirrors.set(id, pose.mirrored);
        if (old.feet != pose.feet) {
            anchor(id, pose.feet);
        }
    }

    // An adjustment of figure id begins: its pose now is kept for one undo step (an open step of another figure ends).
    private void beginEdit(long id) {
        if (edits.openId() != FigureEdits.NONE && edits.openId() != id) {
            endEdit();
        }
        edits.begin(id, pose(id));
    }

    // The adjustment under way is over: one undo step when it changed the figure.
    private void endEdit() {
        long id = edits.openId();
        if (id != FigureEdits.NONE) {
            edits.end(pose(id));
        }
    }

    private void forgetMovable() {
        movableId = NONE;
    }

    private boolean movable() {
        return movableId != NONE && pending == null && state != State.CUTTING && placed.containsKey(movableId);
    }

    private void show(State wanted, String text) {
        state = wanted;
        message = text;
        changed();
    }

    private void changed() {
        pendingNow = pending != null;
        movableNow = movable();
        outlinedNow = placing() ? movableId : NONE;
        long selected = movableNow ? movableId : NONE;
        selectedNow = selected;
        canUndoNow = selected != NONE && edits.canUndo(selected);
        canRedoNow = selected != NONE && edits.canRedo(selected);
        canResetNow = selected != NONE && edits.canReset(selected, pose(selected));
        animatedNow = ArNpcHost.choose(id -> placed.containsKey(id) && placed.get(id).figure.actor() != null && !visibility.has(id),
            selected, animatedNow, latestId);
        long current = movableNow ? movableId : latestId;
        currentHeightNow = placed.containsKey(current) ? placed.get(current).heightM : heightM;
        currentLeanNow = placed.containsKey(current) ? placed.get(current).leanDegrees : 0;
        figuresNow = placed.size() + (pending != null ? 1 : 0);
        visibility.keepOnly(placed.keySet());
        mirrors.keepOnly(placed.keySet());
        List<Long> placedIds = NpcMath.attachOrder(placed.keySet());
        StringBuilder ids = new StringBuilder();
        for (Long id : placedIds) {
            ids.append(ids.length() == 0 ? "" : ",").append(id);
        }
        figureIdsNow = ids.toString();
        hiddenIdsNow = visibility.text(placedIds);
        mirroredIdsNow = mirrors.text(placedIds);
        if (state != State.CUTTING) {
            buildingId = NONE;
            buildPercentNow = -1;
        }
        StringBuilder counts = new StringBuilder();
        for (Integer count : trayViewCounts()) {
            if (count > 0) {
                counts.append(counts.length() == 0 ? "" : ",").append(count);
            }
        }
        viewCountsNow = counts.toString();
        StringBuilder modes = new StringBuilder();
        Set<Long> drawnAsMesh = meshDrawnNow;
        for (Long id : NpcMath.attachOrder(placed.keySet())) {
            modes.append(modes.length() == 0 ? "" : ",").append(placed.get(id).figure.mode(drawnAsMesh.contains(id)));
        }
        if (pending != null) {
            modes.append(modes.length() == 0 ? "" : ",").append(pending.mode(false));
        }
        figureModesNow = modes.toString();
        shownMessage = message();
        NpcMeshes.shared.keepOnly(figureIds());
        boolean wanted = pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty();
        if (wanted != wantsArNow) {
            wantsArNow = wanted;
            AppLog.info("npc " + (wanted ? "asks for AR" : "no longer needs AR"));
            CameraService.npcChanged();
        }
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    private List<Long> figureIds() {
        List<Long> ids = new ArrayList<>(placed.keySet());
        if (pending != null) {
            ids.add(pending.id);
        }
        if (buildingId != NONE) {
            ids.add(buildingId);
        }
        return ids;
    }

    private void publishPlaced() {
        placedNow = new LinkedHashMap<>(placed);
    }

    // The picture no wider than maxWidth and no taller than maxHeight (older systems: halved until it fits).
    static Bitmap decode(ContentResolver resolver, Uri picture, int maxWidth, int maxHeight) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, picture), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                double scale = Math.min((double) maxWidth / info.getSize().getWidth(), (double) maxHeight / info.getSize().getHeight());
                if (scale < 1) {
                    decoder.setTargetSize(Math.max(1, (int) Math.round(info.getSize().getWidth() * scale)),
                        Math.max(1, (int) Math.round(info.getSize().getHeight() * scale)));
                }
            });
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(picture)) {
            BitmapFactory.decodeStream(input, null, bounds);
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / options.inSampleSize > maxWidth || bounds.outHeight / options.inSampleSize > maxHeight) {
            options.inSampleSize *= 2;
        }
        try (InputStream input = resolver.openInputStream(picture)) {
            Bitmap decoded = BitmapFactory.decodeStream(input, null, options);
            if (decoded == null) {
                throw new IOException("not a picture");
            }
            return decoded;
        }
    }

    private static void deleteOldCache(File folder) {
        File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (!file.delete()) {
                AppLog.info("npc old cache file not deleted: " + file.getName());
            }
        }
        if (!folder.delete()) {
            AppLog.info("npc old cache folder not deleted");
        }
    }
}
