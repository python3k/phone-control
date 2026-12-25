package local.pcphone;

import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.view.Display;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

// Vision transcription: while it is on, every camera picture (interval or snapshot) joins one FIFO queue, the AI host
// takes the items one at a time over the selected session's listen connection and answers with the objects it found (vision-result);
// the app keeps them for the session as world directions and draws them over the camera picture as the phone turns.
// Main thread only, except the status getters. Nothing is written to disk.
final class VisionMode {

    static final VisionMode shared = new VisionMode();
    static final long REDRAW_EVERY_MS = 100;
    static final double REDRAW_DEGREES = 1.0;
    static final int MAX_KNOWN_PER_ITEM = 30;
    static final String TARGET_LANGUAGE = "en";
    static final String RULES = "List the objects and texts you see with a box (0..1 of the picture); give the original "
        + "text of text objects; add new objects or detail, use same_as for a known object you refine; label people only "
        + "\"person\", never who they are.";
    private static final long EXPIRY_CHECK_MS = 5000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final VisionQueue queue = new VisionQueue();
    private final VisionStore store = new VisionStore();
    private final ObjectPlacement placement = new StationaryPlacement();
    private final Map<Long, CapturedPhoto> pictures = new HashMap<>();
    private final VisionListeners<Consumer<JSONObject>> listeners = new VisionListeners<>();
    private final Executor encoder = Executors.newSingleThreadExecutor();
    private final Runnable expiryCheck = this::checkExpiry;
    private final Runnable throttledRedraw = () -> redraw(this.forcePending);
    private Context context;
    private VisionOrientation orientation;
    private long nextItemId = 1;
    private double[] drawnRotation;
    private long drawnAtMs;
    private long diagAtMs;
    private boolean forcePending;
    private volatile boolean on;
    private volatile boolean translationOn;
    private volatile int waitingNow;
    private volatile int knownNow;
    private volatile boolean busyNow;
    private volatile int droppedNow;
    private volatile boolean listenerNow;

    private VisionMode() {
    }

    void start(Context appContext) {
        context = appContext.getApplicationContext();
        orientation = new VisionOrientation(context, () -> redraw(false), this::orientationRestarted);
    }

    boolean on() {
        return on;
    }

    boolean translationOn() {
        return translationOn;
    }

    // null when done, else why not
    String setOn(boolean wanted, String why) {
        if (wanted && !CameraService.modeOn()) {
            return "turn the camera on first: tap the eye";
        }
        if (wanted == on) {
            return null;
        }
        on = wanted;
        AppLog.info("vision transcription " + (wanted ? "on" : "off") + ": " + why);
        if (!wanted) {
            CameraService.arDetachAll("Scan frame off");
        }
        CameraService.visionChanged();
        cameraChanged();
        stateChanged();
        return null;
    }

    String setTranslation(boolean wanted, String why) {
        if (wanted && !CameraService.modeOn()) {
            return "turn the camera on first: tap the eye";
        }
        if (wanted == translationOn) {
            return null;
        }
        translationOn = wanted;
        AppLog.info("vision translation " + (wanted ? "on" : "off") + ": " + why);
        if (wanted && !store.needingTranslation().isEmpty() && queue.waitingOf(VisionKind.TRANSLATE) == 0) {
            queue.offer(new VisionItem(nextItemId++, VisionKind.TRANSLATE, null, SystemClock.uptimeMillis()));
            dispatch();
        }
        stateChanged();
        return null;
    }

    void cameraChanged() {
        if (orientation == null) {
            return;
        }
        orientation.listen(CameraService.modeOn());
        redraw(true);
    }

    // The game rotation vector's heading reference restarts at registration: directions kept so far no longer match.
    private void orientationRestarted() {
        int known = store.size();
        store.clear();
        int forgotten = queue.forgetPoses();
        CameraService.arDetachAll("orientation restarted");
        AppLog.info("vision orientation restarted: cleared known=" + known + " forgot poses=" + forgotten);
        stateChanged();
    }

    void pictureTaken(CapturedPhoto photo, VisionKind kind) {
        if (!on || orientation == null) {
            return;
        }
        PhotoLevel.Dimensions size = photo.sizeAt(PhotoLevel.MEDIUM);
        double[] rotation = orientation.settled();
        long now = SystemClock.uptimeMillis();
        int turn = photo.deviceTurn();
        int display = displayRotation();
        CapturePose pose = rotation == null ? null
            : new CapturePose(rotation, turn, CameraService.currentFov(), size.width, size.height, display, null, now);
        VisionItem item = new VisionItem(nextItemId++, kind, pose, now);
        item.ar = photo.ar();
        AppLog.info(VisionDiag.picture(item.id, kind, rotation, turn, display, orientation.sensorName()));
        pictures.put(item.id, photo);
        for (VisionItem gone : queue.offer(item)) {
            gone.ar = null;
            pictures.remove(gone.id);
            AppLog.info("vision queue full: dropped interval picture id=" + gone.id);
        }
        dispatch();
        stateChanged();
    }

    void listenerOpened(Object connection, String sessionId, Consumer<JSONObject> send, String selected) {
        receiverChanged(listeners.opened(connection, sessionId, send, selected));
    }

    void listenerClosed(Object connection, String selected) {
        receiverChanged(listeners.closed(connection, selected));
    }

    void selectionChanged(String selected) {
        receiverChanged(listeners.choose(selected));
    }

    // The item in flight always belongs to the current receiver: a new receiver gets it again from the queue.
    private void receiverChanged(boolean changed) {
        if (!changed) {
            return;
        }
        VisionItem held = queue.inFlight();
        if (held != null) {
            afterExpiry(held, queue.giveBack());
        }
        dispatch();
        stateChanged();
    }

    void result(long id, String body, Consumer<JSONObject> reply) {
        VisionItem item = queue.inFlight();
        if (item == null || item.id != id) {
            reply.accept(failure("vision_result", "item " + id + " is not handed out now (answered, skipped or timed out)"));
            return;
        }
        List<VisionResult.Found> found;
        try {
            found = VisionResult.parse(body);
        } catch (VisionResult.Invalid invalid) {
            reply.accept(failure("vision_result", invalid.getMessage()));
            return;
        }
        VisionStore.Merge merge = store.merge(found, item.pose, placement, SystemClock.uptimeMillis());
        anchor(found, merge, item.ar);
        finish(id);
        AppLog.info("vision result id=" + id + " added=" + merge.added + " updated=" + merge.updated + " ignored=" + merge.ignored);
        reply.accept(json("vision_result").put("ok", true).put("id", id).put("added", merge.added).put("updated", merge.updated)
            .put("ignored", merge.ignored).put("known", store.size()).put("waiting", queue.waitingCount()).json);
        stateChanged();
    }

    // While AR runs, each box of the result is anchored where its picture saw it; same_as or a refined object
    // replaces that object's anchor.
    private void anchor(List<VisionResult.Found> found, VisionStore.Merge merge, ArCapture capture) {
        if (!arAnchoring()) {
            return;
        }
        CameraService.arKeepOnly(store.ids());
        if (capture == null) {
            return;
        }
        int anchored = 0;
        int approx = 0;
        for (int i = 0; i < found.size() && i < merge.objectIds.size(); i++) {
            long objectId = merge.objectIds.get(i);
            VisionBox box = found.get(i).box;
            if (objectId == 0 || box == null) {
                continue;
            }
            ArPlacement.Request request = ArPlacement.anchorRequest(box, capture);
            CameraService.arAnchor(objectId, request.points);
            anchored++;
            approx += request.approx ? 1 : 0;
        }
        AppLog.info("vision ar anchored=" + anchored + " approx=" + approx + " depth=" + (capture.depth == null ? "none" : capture.depthWidth + "x" + capture.depthHeight));
    }

    // Also while AR runs only for a figure: the redraw keeps the AR chip and the drawn figures in step.
    void arFrame() {
        redraw(true);
    }

    // Vision boxes follow AR only with the AR switch on; AR run for a figure alone leaves Scan frame as P1.
    private boolean arAnchoring() {
        return CameraService.arRunning() && context != null && VoiceService.arAnchorOn(context);
    }

    private ArView visionArView() {
        return arAnchoring() ? CameraService.arView() : null;
    }

    void arChanged() {
        stateChanged();
    }

    void skip(long id, Consumer<JSONObject> reply) {
        VisionItem item = queue.inFlight();
        if (item == null || item.id != id) {
            reply.accept(failure("vision_skip", "item " + id + " is not handed out now"));
            return;
        }
        finish(id);
        reply.accept(json("vision_skip").put("ok", true).put("id", id).put("waiting", queue.waitingCount()).json);
        stateChanged();
    }

    // Session end: the queue, its pictures and every known object go.
    void clear(String reason) {
        List<Long> held = queue.clear();
        pictures.clear();
        store.clear();
        CameraService.arDetachAll(reason);
        AppLog.info("vision cleared: " + reason + " items=" + held.size());
        stateChanged();
    }

    JSONObject status(String eventName) {
        return json(eventName).put("vision_on", on).put("translation_on", translationOn).put("vision_queue", waitingNow)
            .put("vision_busy", busyNow).put("vision_known", knownNow).put("vision_dropped", droppedNow)
            .put("vision_listener", listenerNow).put("vision_placement", visionArView() != null ? ArPlacement.NAME : StationaryPlacement.NAME)
            .put("vision_sensor", orientation != null && orientation.available())
            .put("vision_fov_deg", Math.round(CameraService.currentFov().longSideDegrees()))
            .put("vision_fov_source", CameraService.currentFov().source).json;
    }

    int waiting() {
        return waitingNow;
    }

    int known() {
        return knownNow;
    }

    boolean busy() {
        return busyNow;
    }

    int dropped() {
        return droppedNow;
    }

    boolean listenerPresent() {
        return listenerNow;
    }

    private void finish(long id) {
        VisionItem item = queue.inFlight();
        if (item != null && item.id == id) {
            item.ar = null;
        }
        queue.finish(id);
        pictures.remove(id);
        redraw(true);
        dispatch();
    }

    private void dispatch() {
        if (queue.busy() || !listeners.present()) {
            return;
        }
        VisionItem item = queue.handOut(SystemClock.uptimeMillis());
        if (item == null) {
            return;
        }
        handOver(item, listeners.send());
    }

    private void handOver(VisionItem item, Consumer<JSONObject> send) {
        handler.removeCallbacks(expiryCheck);
        handler.postDelayed(expiryCheck, EXPIRY_CHECK_MS);
        Builder line = json("vision_item").put("id", item.id).put("kind", item.kind.code).put("translate", translationOn)
            .put("waiting", queue.waitingCount()).put("rules", RULES);
        if (translationOn) {
            line.put("target", TARGET_LANGUAGE);
        }
        if (item.kind == VisionKind.TRANSLATE) {
            JSONArray texts = new JSONArray();
            for (VisionObject object : store.needingTranslation()) {
                texts.put(objectJson(object, null));
            }
            if (texts.length() == 0) {
                finish(item.id);
                return;
            }
            send.accept(line.put("texts", texts).json);
            stateChanged();
            return;
        }
        line.put("known", item.ar != null && visionArView() != null ? knownInAr(item.ar) : knownIn(item.pose));
        CapturedPhoto photo = pictures.get(item.id);
        if (photo == null) {
            finish(item.id);
            return;
        }
        stateChanged();
        encoder.execute(() -> {
            try {
                byte[] jpeg = photo.jpegAt(PhotoLevel.MEDIUM);
                PhotoLevel.Dimensions size = photo.sizeAt(PhotoLevel.MEDIUM);
                send.accept(line.put("width", size.width).put("height", size.height)
                    .put("jpeg", Base64.encodeToString(jpeg, Base64.NO_WRAP)).json);
            } catch (OutOfMemoryError | RuntimeException e) {
                send.accept(line.put("error", "the picture could not be encoded").json);
            }
        });
    }

    private JSONArray knownIn(CapturePose pose) {
        JSONArray known = new JSONArray();
        if (pose == null) {
            return known;
        }
        for (VisionStore.Placed placed : store.placedIn(pose, placement)) {
            if (known.length() >= MAX_KNOWN_PER_ITEM) {
                break;
            }
            VisionBox box = placed.box.clipped();
            if (box != null) {
                known.put(objectJson(placed.object, box));
            }
        }
        return known;
    }

    private JSONArray knownInAr(ArCapture capture) {
        JSONArray known = new JSONArray();
        ArView view = visionArView();
        for (VisionObject object : store.all()) {
            float[] points = view == null ? null : view.anchors.get(object.id);
            VisionBox box = points == null ? null : ArPlacement.place(points, capture);
            box = box == null ? null : box.clipped();
            if (box != null && known.length() < MAX_KNOWN_PER_ITEM) {
                known.put(objectJson(object, box));
            }
        }
        return known;
    }

    private static JSONObject objectJson(VisionObject object, VisionBox box) {
        Builder item = new Builder().put("id", object.id).put("label", object.label).put("kind", object.text ? "text" : "object");
        if (object.original != null) {
            item.put("text", object.original);
        }
        if (object.translation != null) {
            item.put("translation", object.translation);
        }
        if (object.detail != null) {
            item.put("detail", object.detail);
        }
        if (box != null) {
            item.put("box", new Builder().put("x", round(box.x)).put("y", round(box.y)).put("w", round(box.w)).put("h", round(box.h)).json);
        }
        return item.json;
    }

    private void checkExpiry() {
        VisionItem item = queue.inFlight();
        if (item == null) {
            return;
        }
        VisionQueue.Expiry expiry = queue.expire(SystemClock.uptimeMillis());
        if (expiry == VisionQueue.Expiry.NONE) {
            handler.postDelayed(expiryCheck, EXPIRY_CHECK_MS);
            return;
        }
        afterExpiry(item, expiry);
        dispatch();
        stateChanged();
    }

    private void afterExpiry(VisionItem item, VisionQueue.Expiry expiry) {
        if (item == null || expiry == VisionQueue.Expiry.NONE) {
            return;
        }
        AppLog.info("vision item id=" + item.id + " not answered in time: " + (expiry == VisionQueue.Expiry.DROPPED ? "dropped" : "offered again"));
        if (expiry == VisionQueue.Expiry.DROPPED) {
            pictures.remove(item.id);
        }
    }

    private void stateChanged() {
        waitingNow = queue.waitingCount();
        busyNow = queue.busy();
        knownNow = store.size();
        droppedNow = queue.droppedCount();
        listenerNow = listeners.present();
        redraw(true);
        if (context != null) {
            context.sendBroadcast(new Intent(VoiceService.ACTION_MODE_CHANGED).setPackage(context.getPackageName()));
        }
    }

    // At most every REDRAW_EVERY_MS, and only when the phone turned more than REDRAW_DEGREES (or force).
    private void redraw(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (now - drawnAtMs < REDRAW_EVERY_MS) {
            forcePending |= force;
            handler.removeCallbacks(throttledRedraw);
            handler.postAtTime(throttledRedraw, drawnAtMs + REDRAW_EVERY_MS);
            return;
        }
        forcePending = false;
        ArView arView = visionArView();
        if (on && arView != null) {
            drawnRotation = null;
            drawnAtMs = now;
            arRedraw(arView, now);
            return;
        }
        CameraService.CameraView view = CameraService.view();
        double[] rotation = orientation == null ? null : orientation.latest();
        if (on && now - diagAtMs >= VisionDiag.VIEW_EVERY_MS) {
            diagAtMs = now;
            logView(view, rotation, now);
        }
        if (!on) {
            drawnRotation = null;
            drawnAtMs = now;
            ArStatus.Mode mode = ArStatus.mode();
            DrawingBoard.shared.showVision(VisionOverlay.marks(java.util.Collections.<VisionStore.Placed>emptyList(), false,
                ArStatus.figureChip(mode, ArStatus.reason()), ArStatus.dot(mode), false));
            return;
        }
        if (view == null || rotation == null) {
            drawnRotation = null;
            drawnAtMs = now;
            DrawingBoard.shared.showVision(java.util.Collections.<VisionMark>emptyList());
            return;
        }
        if (!force && drawnRotation != null && Vectors.turnDegrees(drawnRotation, rotation) < REDRAW_DEGREES) {
            return;
        }
        drawnRotation = rotation;
        drawnAtMs = now;
        CapturePose pose = new CapturePose(rotation, view.turn, view.fov, view.width, view.height, displayRotation(), null, now);
        CameraFrames frames = CameraFrames.current;
        String chip = VisionOverlay.chip(queue.busy(), queue.waitingCount(), queue.waitingOf(VisionKind.SNAPSHOT), store.size(),
            frames != null && frames.intervalOn(), listeners.present());
        ArStatus.Mode arMode = ArStatus.mode();
        String arChip = context != null && VoiceService.arAnchorOn(context) ? ArStatus.chip(arMode, ArStatus.reason(), store.size()) : null;
        DrawingBoard.shared.showVision(VisionOverlay.marks(store.placedIn(pose, placement), translationOn,
            arChip == null ? chip : arChip, arChip == null ? 0 : ArStatus.dot(arMode), false));
    }

    // AR replaces the stationary placement: every anchored object is projected with the frame's own pose and camera
    // model, through the same picture shares the panes map; dashed while tracking is lost.
    private void arRedraw(ArView view, long now) {
        List<VisionStore.Placed> placed = arPlaced(view);
        if (now - diagAtMs >= VisionDiag.VIEW_EVERY_MS) {
            diagAtMs = now;
            AppLog.info(VisionDiag.ar(placed.size(), store.size(), placed.isEmpty() ? null : placed.get(0).box, ArMath.translation(view.pose)));
        }
        ArStatus.Mode mode = ArStatus.mode();
        String chip = ArStatus.chip(mode, ArStatus.reason(), store.size());
        DrawingBoard.shared.showVision(VisionOverlay.marks(placed, translationOn, chip, ArStatus.dot(mode), !view.tracking));
    }

    private List<VisionStore.Placed> arPlaced(ArView view) {
        List<VisionStore.Placed> placed = new java.util.ArrayList<>();
        for (VisionObject object : store.all()) {
            float[] points = view.anchors.get(object.id);
            VisionBox box = points == null ? null : ArPlacement.place(points, view);
            if (box != null) {
                placed.add(new VisionStore.Placed(object, box));
            }
        }
        return placed;
    }

    private void logView(CameraService.CameraView view, double[] rotation, long now) {
        String sensor = orientation == null ? "none" : orientation.sensorName();
        if (view == null || rotation == null) {
            AppLog.info(VisionDiag.view(null, 0, displayRotation(), sensor + (view == null ? " view=none" : ""), 0, store.size(), null, null));
            return;
        }
        CapturePose pose = new CapturePose(rotation, view.turn, view.fov, view.width, view.height, displayRotation(), null, now);
        int placed = store.placedIn(pose, placement).size();
        AppLog.info(VisionDiag.view(rotation, view.turn, pose.displayRotation, sensor, placed, store.size(), store.first(), pose));
    }

    private int displayRotation() {
        DisplayManager displays = context == null ? null : context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        return display == null ? 0 : display.getRotation() * 90;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private static Builder json(String event) {
        return new Builder().put("event", event);
    }

    private static JSONObject failure(String event, String message) {
        return json(event).put("ok", false).put("error", message).json;
    }

    private static final class Builder {
        final JSONObject json = new JSONObject();

        Builder put(String key, Object value) {
            try {
                json.put(key, value);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            return this;
        }
    }
}
