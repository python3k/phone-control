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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// NPCs for the session: a picture the user attaches is cut out ahead of time on a worker thread and waits; a tap on
// the camera picture anchors it there with ARCore and it is drawn as a flat sprite facing the screen each AR frame.
// Several figures stand at once: attaching another one adds it, and a figure still being placed is fixed where it
// stands first. The latest placed figure stays movable: a tap or a one-finger drag anywhere on the picture re-anchors
// its feet on the surface under the finger, where the yellow placing dot shows (no new cut-out), a pinch sets its
// height and a twist leans it, until Fix here. Undo and redo step through one linear history of whole scenes (attach,
// place, move, pinch, Fix, tray X); a new action drops the redo steps. The eraser wipes all figures and the history.
// A long press does nothing. A figure waiting or placed, or a step to undo or redo, asks the camera for AR by itself.
// Nothing here reaches the AI or the disk: it goes when the conversation or session ends, the camera turns off or the
// pane closes, and (for placed ones and the history) when AR ends. Main thread only, except the status getters,
// sprites(), pictureFor(), heightFor(), leanFor() and outlined().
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
        final boolean guessed;

        Sprite(long id, NpcMath.Billboard billboard, Bitmap picture, boolean tracking, boolean movable, double leanDegrees, boolean guessed) {
            this.id = id;
            this.billboard = billboard;
            this.picture = picture;
            this.tracking = tracking;
            this.movable = movable;
            this.leanDegrees = leanDegrees;
            this.guessed = guessed;
        }

        double widthPerHeight() {
            return (double) picture.getWidth() / picture.getHeight();
        }
    }

    // One figure of a scene in the history: waiting (no feet), movable or fixed, as it stood.
    static final class Shot {
        final NpcFigure figure;
        final float[] feet;
        final boolean movable;
        final double heightM;
        final double leanDegrees;
        final double frontAzimuth;
        final boolean guessed;

        Shot(NpcFigure figure, float[] feet, boolean movable, double heightM, double leanDegrees, double frontAzimuth, boolean guessed) {
            this.figure = figure;
            this.feet = feet;
            this.movable = movable;
            this.heightM = heightM;
            this.leanDegrees = leanDegrees;
            this.frontAzimuth = frontAzimuth;
            this.guessed = guessed;
        }
    }

    private static final class Placed {
        final NpcFigure figure;
        // The world point the anchor was made at; undo and redo anchor here again.
        final float[] feet;
        final double frontAzimuth;
        // No surface was found under the finger: the feet stand at ArPlacement.FALLBACK_DISTANCE_M along the ray.
        final boolean guessed;
        volatile double heightM;
        volatile double leanDegrees;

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
    static final String CUTTING_TEXT = "Cutting out\u2026";
    static final String READY_TEXT = "Tap a spot to place";
    static final String UNAVAILABLE_TEXT = "AR not available: ";
    static final String PLACING_TEXT = "Placing\u2026";
    static final String NOT_MOVED_TEXT = "Could not move: ";
    static final String MOVE_HINT = "Tap or drag to move the dot, pinch to resize, twist to lean, then Fix here";
    static final String GUESSED_TEXT = "No surface under the dot: distance guessed";
    // ArVision.placeNpc's source when neither the hit test nor the depth image found a surface.
    static final String GUESSED_SOURCE = "approx";
    static final String REMOVED_TEXT = "All figures removed";
    static final String UNDONE_TEXT = "Undone";
    static final String REDONE_TEXT = "Redone";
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
    private final FigureHistory<List<Shot>> history = new FigureHistory<>();
    private final Set<Long> unanchored = new HashSet<>();
    private List<Shot> shapeBefore;
    private boolean dragGesture;
    private boolean dragRecorded;
    private volatile int figuresNow;
    private volatile boolean canUndoNow;
    private volatile boolean canRedoNow;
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

    // True while a figure is being cut out, waits to be placed or stands placed, or a step can be undone or redone (its
    // world points need the same AR session): the camera then runs AR for it.
    boolean wantsAr() {
        return wantsArNow;
    }

    // The tray's thumbnails, one per figure in the order they were attached (the waiting one last); while a picture is
    // cut out, an empty one (null) stands for it last.
    List<Bitmap> trayPictures() {
        List<Bitmap> pictures = new ArrayList<>();
        for (Placed one : placed.values()) {
            pictures.add(one.figure.front().picture);
        }
        if (pending != null) {
            pictures.add(pending.front().picture);
        } else if (state == State.CUTTING) {
            pictures.add(null);
        }
        return pictures;
    }

    // Which thumbnail has the yellow border and the X: the figure cut out, waiting or being placed; -1 when all are fixed.
    int trayCurrent() {
        if (pending != null || state == State.CUTTING) {
            return placed.size();
        }
        if (!placing()) {
            return -1;
        }
        return new ArrayList<>(placed.keySet()).indexOf(movableId);
    }

    // True while a figure exists: waiting to be placed, being placed or fixed. The eraser shows only then.
    boolean hasFigure() {
        return pending != null || !placed.isEmpty();
    }

    int figureCount() {
        return figuresNow;
    }

    // The eraser, a full cleanse: every figure goes at once (their anchors too, and a running cut-out) and the whole
    // undo/redo history with them, so nothing can be undone or redone. False when there was nothing to remove.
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
        publishPlaced();
        forgetMovable();
        history.clear();
        AppLog.info("npc removed all: " + count + " and the history (eraser)");
        show(State.IDLE, "");
        return true;
    }

    boolean canUndo() {
        return history.canUndo();
    }

    boolean canRedo() {
        return history.canRedo();
    }

    boolean canUndoNow() {
        return canUndoNow;
    }

    boolean canRedoNow() {
        return canRedoNow;
    }

    // One step back in the history: the whole scene as it was, anchors made again at the same world points.
    boolean undo() {
        List<Shot> target = history.undo(snapshot());
        if (target == null) {
            return false;
        }
        apply(target);
        AppLog.info("npc undo: figures=" + target.size() + " undo=" + history.undoSteps() + " redo=" + history.redoSteps());
        return true;
    }

    boolean redo() {
        List<Shot> target = history.redo(snapshot());
        if (target == null) {
            return false;
        }
        apply(target);
        AppLog.info("npc redo: figures=" + target.size() + " undo=" + history.undoSteps() + " redo=" + history.redoSteps());
        return true;
    }

    // The scene as it stands, for the history: values copied, pictures shared.
    private List<Shot> snapshot() {
        List<Shot> shots = new ArrayList<>();
        for (Placed one : placed.values()) {
            shots.add(new Shot(one.figure, one.feet, one.figure.id == movableId, one.heightM, one.leanDegrees, one.frontAzimuth, one.guessed));
        }
        if (pending != null) {
            shots.add(new Shot(pending, null, false, pendingHeightM, pendingLeanDegrees, 0, false));
        }
        return Collections.unmodifiableList(shots);
    }

    // Undo or redo: the stage becomes the scene; anchors go for figures no longer placed and are made again for those
    // placed anew or at another point. A running cut-out or placement is dropped.
    private void apply(List<Shot> target) {
        endGestures();
        generation++;
        Map<Long, float[]> feetBefore = feetOf(placed);
        placed.clear();
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        forgetMovable();
        latestId = NONE;
        for (Shot shot : target) {
            if (shot.feet == null) {
                pending = shot.figure;
                pendingHeightM = shot.heightM;
                pendingLeanDegrees = shot.leanDegrees;
                continue;
            }
            placed.put(shot.figure.id, new Placed(shot.figure, shot.feet, shot.frontAzimuth, shot.guessed, shot.heightM, shot.leanDegrees));
            latestId = shot.figure.id;
            if (shot.movable) {
                movableId = shot.figure.id;
            }
        }
        publishPlaced();
        AnchorDiff diff = AnchorDiff.between(feetBefore, feetOf(placed));
        for (Long id : diff.removed) {
            unanchored.remove(id);
            CameraService.npcRemove(id);
        }
        for (Long id : diff.anchored) {
            anchor(id, placed.get(id).feet);
        }
        show(pending != null ? State.READY : State.IDLE, pending != null ? READY_TEXT : "");
    }

    private static Map<Long, float[]> feetOf(Map<Long, Placed> figures) {
        Map<Long, float[]> feet = new LinkedHashMap<>();
        for (Map.Entry<Long, Placed> entry : figures.entrySet()) {
            feet.put(entry.getKey(), entry.getValue().feet);
        }
        return feet;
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
        dragGesture = false;
        shapeBefore = null;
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

    // A two-finger gesture on the movable figure begins: its height and lean change together as one step.
    void shapeStart() {
        dragGesture = false;
        shapeBefore = placing() ? snapshot() : null;
    }

    void movableLeanDone() {
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc lean id=%d deg=%.0f (twist)", movableId, placed.get(movableId).leanDegrees));
        }
        shapeDone();
    }

    void movableHeightDone() {
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc height id=%d m=%.2f (pinch)", movableId, placed.get(movableId).heightM));
        }
        shapeDone();
    }

    private void shapeDone() {
        List<Shot> before = shapeBefore;
        shapeBefore = null;
        if (before == null || !placing()) {
            return;
        }
        Placed now = placed.get(movableId);
        for (Shot shot : before) {
            if (shot.figure.id == movableId && (shot.heightM != now.heightM || shot.leanDegrees != now.leanDegrees)) {
                history.record(before);
                changed();
                return;
            }
        }
    }

    // True when a tap places a figure: only one waiting to be placed. A figure being placed moves by moveTo instead.
    boolean takesTaps() {
        return pending != null;
    }

    // The figure stays where it is and as tall as it is; undo can make it movable again.
    void fix() {
        if (!placing()) {
            return;
        }
        history.record(snapshot());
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

    // Attach: one step. The figure being placed is fixed where it stands, a figure still waiting gives way to the new
    // one, and the picture is cut out on the worker; earlier figures stay.
    void upload(Uri picture) {
        if (context == null) {
            return;
        }
        List<Shot> before = snapshot();
        int ticket = ++generation;
        long id = nextId++;
        if (placing()) {
            AppLog.info("npc fixed id=" + movableId + " (new picture)");
            forgetMovable();
        }
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        endGestures();
        history.record(before);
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

    // The tray's X: a running cut-out, the waiting figure and the one still being placed go (one step); fixed ones stay.
    void discardCurrent() {
        List<Shot> before = snapshot();
        boolean takes = pending != null || placing();
        generation++;
        pending = null;
        pendingHeightM = Double.NaN;
        pendingLeanDegrees = 0;
        endGestures();
        if (takes) {
            history.record(before);
        }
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

    // A tap while placing: the movable figure's feet go to the surface under this point (upright picture shares), as a
    // drag does, as a step of its own; while a placement is in flight the point waits and goes when it returns.
    void moveTo(double across, double down, int turn) {
        if (!placing()) {
            return;
        }
        dragGesture = false;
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
        if (!dragging) {
            dragGesture = true;
            dragRecorded = false;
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
                one.leanDegrees, one.guessed));
        }
        return sprites;
    }

    void clearPlaced(String reason) {
        int count = placed.size();
        history.clear();
        unanchored.clear();
        placed.clear();
        forgetMovable();
        publishPlaced();
        CameraService.npcRemoveAll(reason);
        if (count > 0) {
            AppLog.info("npc placed cleared: " + count + " (" + reason + ")");
        }
        changed();
    }

    // The anchors went with AR, and with them the world points the history kept; a figure waiting stays.
    void arEnded() {
        handler.post(() -> {
            if (!placed.isEmpty() || history.canUndo() || history.canRedo()) {
                AppLog.info("npc placed figures and history gone with AR: " + placed.size());
            }
            placed.clear();
            unanchored.clear();
            history.clear();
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
        history.clear();
        unanchored.clear();
        endGestures();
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
            Placed kept = placed.get(figure.id);
            if (kept == null) {
                CameraService.npcRemove(figure.id);
            } else {
                anchor(figure.id, kept.feet);
            }
            return;
        }
        List<Shot> before = snapshot();
        if (!moved || !dragGesture) {
            history.record(before);
        } else if (!dragRecorded) {
            history.record(before);
            dragRecorded = true;
        }
        double height = moved ? placed.get(figure.id).heightM : Double.isNaN(pendingHeightM) ? heightM : pendingHeightM;
        double lean = moved ? placed.get(figure.id).leanDegrees : pendingLeanDegrees;
        boolean guessed = GUESSED_SOURCE.equals(source);
        placed.put(figure.id, new Placed(figure, feet, NpcMath.azimuthDegrees(feet, camera), guessed, height, lean));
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
            show(State.IDLE, NOT_MOVED_TEXT + why);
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
        long current = movableNow ? movableId : latestId;
        currentHeightNow = placed.containsKey(current) ? placed.get(current).heightM : heightM;
        currentLeanNow = placed.containsKey(current) ? placed.get(current).leanDegrees : 0;
        figuresNow = placed.size() + (pending != null ? 1 : 0);
        canUndoNow = history.canUndo();
        canRedoNow = history.canRedo();
        shownMessage = message();
        boolean wanted = pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty()
            || history.canUndo() || history.canRedo();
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
