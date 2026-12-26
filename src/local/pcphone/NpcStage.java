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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// NPCs for the session: a picture the user uploads is cut out ahead of time on a worker thread and kept ready; a tap
// on the camera picture anchors it there with ARCore and it is drawn as a flat sprite facing the screen each AR frame.
// The latest placed figure stays movable: a one-finger drag that starts on or near it re-anchors it under the finger
// (no new cut-out), a pinch sets its height and a twist leans it, until it is fixed for good; a plain tap no longer
// moves it. One figure at a time: a new upload replaces the placed one, fixed or not. A long press does nothing.
// A figure waiting or placed asks the camera for AR by itself, without Scan frame; nothing here reaches the AI.
// Everything is transient: it goes when the conversation or session ends, the camera turns off, or (for placed ones)
// AR ends. Main thread only, except the status getters, sprites(), pictureFor(), heightFor(), leanFor() and outlined().
final class NpcStage {

    enum State { IDLE, CUTTING, READY, PLACING, FAILED }

    // A placed NPC as one AR frame shows it.
    static final class Sprite {
        final long id;
        final NpcMath.Billboard billboard;
        final Bitmap picture;
        final boolean tracking;
        final boolean movable;
        final double leanDegrees;

        Sprite(long id, NpcMath.Billboard billboard, Bitmap picture, boolean tracking, boolean movable, double leanDegrees) {
            this.id = id;
            this.billboard = billboard;
            this.picture = picture;
            this.tracking = tracking;
            this.movable = movable;
            this.leanDegrees = leanDegrees;
        }

        double widthPerHeight() {
            return (double) picture.getWidth() / picture.getHeight();
        }

        // The leaned rectangle (NpcMath.spriteCorners, as GL draws it) in pixels of a picture this size.
        float[] corners(double pictureWidth, double pictureHeight) {
            return NpcMath.spriteCorners(billboard.feetX * pictureWidth, billboard.feetY * pictureHeight, billboard.headX * pictureWidth,
                billboard.headY * pictureHeight, billboard.upX, billboard.upY, widthPerHeight(), leanDegrees);
        }
    }

    // What the eraser took, so Undo can bring it back as it was.
    private static final class Removed {
        final NpcFigure figure;
        final boolean wasPlaced;
        final boolean wasMovable;
        final double heightM;
        final double leanDegrees;
        final double frontAzimuth;
        final float[] feet;

        Removed(NpcFigure figure, boolean wasPlaced, boolean wasMovable, double heightM, double leanDegrees, double frontAzimuth,
                float[] feet) {
            this.figure = figure;
            this.wasPlaced = wasPlaced;
            this.wasMovable = wasMovable;
            this.heightM = heightM;
            this.leanDegrees = leanDegrees;
            this.frontAzimuth = frontAzimuth;
            this.feet = feet;
        }
    }

    private static final class Placed {
        final NpcFigure figure;
        final double frontAzimuth;
        volatile double heightM;
        volatile double leanDegrees;

        Placed(NpcFigure figure, double frontAzimuth, double heightM, double leanDegrees) {
            this.figure = figure;
            this.frontAzimuth = frontAzimuth;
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
    static final String CUTTING_TEXT = "Cutting out\u2026";
    static final String READY_TEXT = "Tap a spot to place";
    static final String UNAVAILABLE_TEXT = "AR not available: ";
    static final String PLACING_TEXT = "Placing\u2026";
    static final String NOT_MOVED_TEXT = "Could not move: ";
    static final String MOVE_HINT = "Drag to move, pinch to resize, twist to lean, then Fix here";
    static final String REMOVED_TEXT = "Figure removed";
    static final String RESTORED_AS_PENDING_TEXT = "AR stopped: tap a spot to place the figure again";
    // How near the figure a drag may start, as a share of the picture's height.
    static final double GRAB_MARGIN_SHARE = 0.06;
    private static final long NONE = 0;
    // Older builds kept each cut-out here; nothing reads it, so it is only removed.
    private static final String OLD_CACHE_FOLDER = "npc";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<Long, Placed> placed = new LinkedHashMap<>();
    private volatile Map<Long, Placed> placedNow = new LinkedHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private Context context;
    private NpcCutout cutout;
    private NpcFigure pending;
    private State state = State.IDLE;
    private String message = "";
    private long nextId = 1;
    private int generation;
    private volatile boolean pendingNow;
    private volatile boolean wantsArNow;
    private double[] tapWaiting;
    private final FigureUndo<Removed> undo = new FigureUndo<>();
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
        File oldCache = new File(context.getCacheDir(), OLD_CACHE_FOLDER);
        worker.execute(() -> deleteOldCache(oldCache));
        heightM = context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE)
            .getFloat(HEIGHT_KEY, (float) DEFAULT_HEIGHT_M);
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

    // The tray's thumbnail: the figure waiting to be placed, else the one still being placed.
    Bitmap trayPicture() {
        return pending != null ? pending.front().picture : placing() ? placed.get(movableId).figure.front().picture : null;
    }

    // True while a figure exists: waiting to be placed, being placed or fixed. The eraser shows only then.
    boolean hasFigure() {
        return pending != null || !placed.isEmpty();
    }

    // The eraser: the figure goes at once (its anchor too; AR stops when nothing else wants it). Undo can bring it back
    // within FigureUndo.WINDOW_MS. False when there was nothing to remove.
    boolean removeFigure(long nowMs) {
        Removed taken = null;
        ArView view = CameraService.arView();
        if (!placed.isEmpty()) {
            Map.Entry<Long, Placed> last = null;
            for (Map.Entry<Long, Placed> entry : placed.entrySet()) {
                last = entry;
            }
            Placed one = last.getValue();
            float[] feet = view == null ? null : view.npcs.get(last.getKey());
            taken = new Removed(one.figure, true, last.getKey() == movableId, one.heightM, one.leanDegrees, one.frontAzimuth, feet);
        } else if (pending != null) {
            taken = new Removed(pending, false, false, Double.isNaN(pendingHeightM) ? heightM : pendingHeightM, pendingLeanDegrees, 0, null);
        }
        if (taken == null) {
            return false;
        }
        generation++;
        pending = null;
        tapWaiting = null;
        dragTarget = null;
        dragging = false;
        for (Long id : new ArrayList<>(placed.keySet())) {
            CameraService.npcRemove(id);
        }
        placed.clear();
        publishPlaced();
        forgetMovable();
        undo.offer(taken, nowMs);
        AppLog.info("npc removed id=" + taken.figure.id + " (eraser)" + (taken.wasPlaced ? "" : " waiting"));
        show(State.IDLE, "");
        return true;
    }

    // Undo of the eraser, within the window: a placed figure comes back at the same spot with its height and its
    // placing or fixed state while AR tracks; otherwise it waits to be placed again, and the tray says so.
    boolean undoRemove(long nowMs) {
        Removed taken = undo.take(nowMs);
        if (taken == null || pending != null || !placed.isEmpty() || state == State.CUTTING) {
            return false;
        }
        ArView view = CameraService.arView();
        boolean tracking = view != null && view.tracking;
        int ticket = generation;
        if (taken.wasPlaced && taken.feet != null && tracking && CameraService.npcRestore(taken.figure.id, taken.feet,
            () -> handler.post(() -> restored(ticket, taken)), why -> handler.post(() -> restoreAsPending(ticket, taken)))) {
            AppLog.info("npc undo id=" + taken.figure.id + ": anchor at the same spot");
            return true;
        }
        restoreAsPending(ticket, taken);
        return true;
    }

    boolean undoAvailable(long nowMs) {
        return undo.available(nowMs);
    }

    void forgetUndo() {
        undo.clear();
    }

    private void restored(int ticket, Removed taken) {
        if (ticket != generation || pending != null || !placed.isEmpty()) {
            CameraService.npcRemove(taken.figure.id);
            return;
        }
        placed.put(taken.figure.id, new Placed(taken.figure, taken.frontAzimuth, taken.heightM, taken.leanDegrees));
        publishPlaced();
        movableId = taken.wasMovable ? taken.figure.id : NONE;
        latestId = taken.figure.id;
        show(State.IDLE, "");
    }

    private void restoreAsPending(int ticket, Removed taken) {
        if (ticket != generation || pending != null || !placed.isEmpty()) {
            return;
        }
        pending = taken.figure;
        pendingHeightM = taken.heightM;
        pendingLeanDegrees = taken.leanDegrees;
        AppLog.info("npc undo id=" + taken.figure.id + ": waits to be placed again");
        show(State.READY, taken.wasPlaced ? RESTORED_AS_PENDING_TEXT : READY_TEXT);
    }

    // True while the tray's X has something to discard: a cut-out running, a figure waiting or one still being placed.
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
        placed.get(movableId).leanDegrees = FigureTwist.wrap(degrees);
        currentLeanNow = placed.get(movableId).leanDegrees;
    }

    void movableLeanDone() {
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc lean id=%d deg=%.0f (twist)", movableId, placed.get(movableId).leanDegrees));
        }
    }

    void movableHeightDone() {
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc height id=%d m=%.2f (pinch)", movableId, placed.get(movableId).heightM));
        }
    }

    // True when a tap goes to a figure: only one waiting to be placed. A placed figure moves by drag, never by a tap.
    boolean takesTaps() {
        return pending != null;
    }

    // Final: the figure stays where it is and as tall as it is; only a long press removes it.
    void fix() {
        if (!placing()) {
            return;
        }
        tapWaiting = null;
        dragTarget = null;
        dragging = false;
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

    // Cuts the picture out on the worker; the result replaces any figure still waiting to be placed.
    void upload(Uri picture) {
        if (context == null) {
            return;
        }
        int ticket = ++generation;
        long id = nextId++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        undo.clear();
        tapWaiting = null;
        replacePlaced();
        show(State.CUTTING, CUTTING_TEXT);
        ContentResolver resolver = context.getContentResolver();
        worker.execute(() -> {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                Bitmap source = decode(resolver, picture);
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

    // The tray's X: a running cut-out, the waiting figure and the one still being placed go; a fixed one stays.
    void discardCurrent() {
        generation++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        tapWaiting = null;
        dragTarget = null;
        dragging = false;
        if (movableId != NONE && placed.remove(movableId) != null) {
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

    // The movable figure's feet as upright picture shares when the point (shares of a picture of this size) lies on or
    // near it; null when it does not, or no figure is movable.
    double[] movableFeetAt(double across, double down, int pictureWidth, int pictureHeight) {
        ArView view = CameraService.arView();
        if (!placing() || view == null) {
            return null;
        }
        for (Sprite sprite : sprites(view)) {
            NpcMath.Billboard b = sprite.billboard;
            if (sprite.id == movableId && NpcMath.coversNear(sprite.corners(pictureWidth, pictureHeight), across * pictureWidth,
                down * pictureHeight, GRAB_MARGIN_SHARE * pictureHeight)) {
                return new double[] {b.feetX, b.feetY};
            }
        }
        return null;
    }

    // A drag of the movable figure: its feet go to this point (upright picture shares). One AR placement is in flight
    // at a time; the newest point waits and goes when it returns, so the moves follow the AR frames.
    void dragTo(double across, double down, int turn) {
        if (!placing()) {
            return;
        }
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
        String shown = message();
        if (!shown.equals(shownMessage)) {
            changed();
        }
    }

    // For the GL drawing on the AR thread: the picture a placed NPC shows from this camera position (the view nearest
    // the camera's angle around it), or null when it is not placed.
    Bitmap pictureFor(long id, float[] feet, float[] camera) {
        Placed one = placedNow.get(id);
        if (one == null) {
            return null;
        }
        return one.figure.facing(NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth).picture;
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

    // The placed NPCs as this AR frame shows them, each with the view nearest the camera's angle around it.
    List<Sprite> sprites(ArView view) {
        List<Sprite> sprites = new ArrayList<>();
        Map<Long, Placed> now = placedNow;
        if (view == null || now.isEmpty()) {
            return sprites;
        }
        float[] camera = ArMath.translation(view.pose);
        for (Map.Entry<Long, Placed> entry : now.entrySet()) {
            float[] feet = view.npcs.get(entry.getKey());
            if (feet == null) {
                continue;
            }
            Placed one = entry.getValue();
            NpcMath.Billboard billboard = NpcMath.billboard(feet, one.heightM, view.pose, view.model, view.turn);
            if (billboard == null) {
                continue;
            }
            double angle = NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth;
            sprites.add(new Sprite(entry.getKey(), billboard, one.figure.facing(angle).picture, view.tracking, entry.getKey() == outlinedNow,
                one.leanDegrees));
        }
        return sprites;
    }

    void clearPlaced(String reason) {
        int count = placed.size();
        undo.clear();
        placed.clear();
        forgetMovable();
        publishPlaced();
        CameraService.npcRemoveAll(reason);
        if (count > 0) {
            AppLog.info("npc placed cleared: " + count + " (" + reason + ")");
        }
        changed();
    }

    // The anchors went with AR; a figure being placed comes back as waiting.
    void arEnded() {
        handler.post(() -> {
            placed.clear();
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
        undo.clear();
        tapWaiting = null;
        placed.clear();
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
            CameraService.npcRemove(figure.id);
            return;
        }
        double height = moved ? placed.get(figure.id).heightM : Double.isNaN(pendingHeightM) ? heightM : pendingHeightM;
        double lean = moved ? placed.get(figure.id).leanDegrees : pendingLeanDegrees;
        placed.put(figure.id, new Placed(figure, NpcMath.azimuthDegrees(feet, camera), height, lean));
        publishPlaced();
        if (!moved) {
            pending = null;
            pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
            movableId = figure.id;
        }
        latestId = figure.id;
        boolean midDrag = moved && (dragging || dragTarget != null);
        if (midDrag) {
            dragMoves++;
        } else {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc %s id=%d source=%s feet=%.2f,%.2f,%.2f height=%.2f lean=%.0f",
                moved ? "moved" : "placed", figure.id, source, feet[0], feet[1], feet[2], height, lean));
        }
        show(State.IDLE, "");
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
            show(State.IDLE, NOT_MOVED_TEXT + why);
        }
    }

    // A new upload replaces the placed figure, movable or fixed: one figure at a time.
    private void replacePlaced() {
        for (Long id : new ArrayList<>(placed.keySet())) {
            placed.remove(id);
            CameraService.npcRemove(id);
            AppLog.info("npc replaced id=" + id + " (new picture)");
        }
        publishPlaced();
        forgetMovable();
        dragTarget = null;
        dragging = false;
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
        long current = movableNow ? movableId : latestId;
        currentHeightNow = placed.containsKey(current) ? placed.get(current).heightM : heightM;
        currentLeanNow = placed.containsKey(current) ? placed.get(current).leanDegrees : 0;
        shownMessage = message();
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

    private void publishPlaced() {
        placedNow = new LinkedHashMap<>(placed);
    }

    private static Bitmap decode(ContentResolver resolver, Uri picture) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, picture), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                if (longest > MAX_SIDE) {
                    double scale = (double) MAX_SIDE / longest;
                    decoder.setTargetSize((int) Math.round(info.getSize().getWidth() * scale), (int) Math.round(info.getSize().getHeight() * scale));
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
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > MAX_SIDE) {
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
