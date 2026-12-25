package local.pcphone;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// The scenes of every drawing target and the views that show them. A target can be drawn on only while its view is
// attached (shown). Main thread only, except counts(), which status reads from any thread.
final class DrawingBoard {

    interface Surface {
        void show(List<DrawShape> shapes);
    }

    // A camera surface that also shows the vision overlay, apart from the drawn scene (it never counts as shapes).
    interface VisionSurface {
        void showVision(List<VisionMark> marks);
    }

    interface Listener {
        void cleared(DrawTarget target, String reason);
    }

    static final DrawingBoard shared = new DrawingBoard();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<DrawTarget, DrawScene> scenes = new EnumMap<>(DrawTarget.class);
    private final Map<DrawTarget, Surface> surfaces = new EnumMap<>(DrawTarget.class);
    private final Map<DrawTarget, Integer> counts = new ConcurrentHashMap<>();
    private final Runnable expire = this::expireNow;
    private List<VisionMark> visionMarks = java.util.Collections.emptyList();
    private volatile Listener listener;

    private DrawingBoard() {
        for (DrawTarget target : DrawTarget.values()) {
            scenes.put(target, new DrawScene());
            counts.put(target, 0);
        }
    }

    void listen(Listener wanted) {
        listener = wanted;
    }

    void attach(DrawTarget target, Surface surface) {
        surfaces.put(target, surface);
        surface.show(scenes.get(target).live(now()));
        if (target.camera && surface instanceof VisionSurface) {
            ((VisionSurface) surface).showVision(visionMarks);
        }
    }

    // The same marks on every camera target shown: their numbers are shares of the camera picture.
    void showVision(List<VisionMark> marks) {
        visionMarks = new java.util.ArrayList<>(marks);
        for (DrawTarget target : DrawTarget.values()) {
            Surface surface = surfaces.get(target);
            if (target.camera && surface instanceof VisionSurface) {
                ((VisionSurface) surface).showVision(visionMarks);
            }
        }
    }

    void detach(DrawTarget target, Surface surface) {
        if (surfaces.get(target) != surface) {
            return;
        }
        surfaces.remove(target);
        clear(target, "view_closed");
    }

    boolean attached(DrawTarget target) {
        return surfaces.containsKey(target);
    }

    void apply(DrawRequest request) throws DrawRequest.Invalid {
        if (!attached(request.target)) {
            throw new DrawRequest.Invalid(request.target.notVisible);
        }
        DrawScene scene = scenes.get(request.target);
        scene.apply(request, now());
        refresh(request.target);
        scheduleExpiry();
    }

    int size(DrawTarget target) {
        return scenes.get(target).size();
    }

    // target null: every target
    void clear(DrawTarget target, String reason) {
        for (DrawTarget each : DrawTarget.values()) {
            if ((target == null || target == each) && !scenes.get(each).isEmpty()) {
                scenes.get(each).clear();
                refresh(each);
                announce(each, reason);
            }
        }
        scheduleExpiry();
    }

    // A lens switch or a turn of the phone moves what the camera shows: its drawings no longer match.
    void cameraChanged(String reason) {
        for (DrawTarget target : DrawTarget.values()) {
            if (target.camera) {
                clear(target, reason);
            }
        }
    }

    Map<String, Integer> counts() {
        Map<String, Integer> named = new LinkedHashMap<>();
        for (DrawTarget target : DrawTarget.values()) {
            named.put(target.code, counts.get(target));
        }
        return named;
    }

    private void refresh(DrawTarget target) {
        List<DrawShape> live = scenes.get(target).live(now());
        counts.put(target, live.size());
        Surface surface = surfaces.get(target);
        if (surface != null) {
            surface.show(live);
        }
    }

    private void expireNow() {
        long now = now();
        for (DrawTarget target : DrawTarget.values()) {
            DrawScene scene = scenes.get(target);
            int before = scene.size();
            if (before > 0 && scene.nextExpiryMs() <= now) {
                refresh(target);
                if (scene.isEmpty()) {
                    announce(target, "ttl");
                }
            }
        }
        scheduleExpiry();
    }

    private void scheduleExpiry() {
        handler.removeCallbacks(expire);
        long next = Long.MAX_VALUE;
        for (DrawScene scene : scenes.values()) {
            next = Math.min(next, scene.nextExpiryMs());
        }
        if (next != Long.MAX_VALUE) {
            handler.postAtTime(expire, next);
        }
    }

    private void announce(DrawTarget target, String reason) {
        AppLog.info("drawing cleared on " + target.code + ": " + reason);
        Listener current = listener;
        if (current != null) {
            current.cleared(target, reason);
        }
    }

    private static long now() {
        return SystemClock.uptimeMillis();
    }
}
