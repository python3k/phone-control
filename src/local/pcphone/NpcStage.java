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
// on the camera picture anchors it there with ARCore and the overlay draws it as an upright billboard each AR frame.
// The latest placed figure stays movable: each tap re-anchors it at the new spot (no new cut-out) and a pinch sets its
// height, until it is fixed for good. A new upload replaces a movable figure and leaves a fixed one standing.
// A figure waiting or placed asks the camera for AR by itself, without Scan frame; nothing here reaches the AI.
// Everything is transient: it goes when the conversation or session ends, the camera turns off, or (for placed ones)
// AR ends. Main thread only, except the status getters and sprites().
final class NpcStage {

    enum State { IDLE, CUTTING, READY, PLACING, FAILED }

    // A placed NPC as one AR frame shows it.
    static final class Sprite {
        final long id;
        final NpcMath.Billboard billboard;
        final Bitmap picture;
        final boolean tracking;
        final boolean movable;

        Sprite(long id, NpcMath.Billboard billboard, Bitmap picture, boolean tracking, boolean movable) {
            this.id = id;
            this.billboard = billboard;
            this.picture = picture;
            this.tracking = tracking;
            this.movable = movable;
        }

        double widthPerHeight() {
            return (double) picture.getWidth() / picture.getHeight();
        }
    }

    private static final class Placed {
        final NpcFigure figure;
        final double frontAzimuth;
        volatile double heightM;

        Placed(NpcFigure figure, double frontAzimuth, double heightM) {
            this.figure = figure;
            this.frontAzimuth = frontAzimuth;
            this.heightM = heightM;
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
    private long movableId = NONE;
    private long latestId = NONE;
    private volatile long outlinedNow = NONE;
    private volatile boolean movableNow;
    private volatile double currentHeightNow = DEFAULT_HEIGHT_M;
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
        return message;
    }

    // True while a figure is being cut out, waits to be placed or stands placed: the camera then runs AR for it.
    boolean wantsAr() {
        return wantsArNow;
    }

    Bitmap pendingPicture() {
        return pending == null ? null : pending.front().picture;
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

    // A placed figure follows taps and pinches: the pane shows "Fix here".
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

    void movableHeightDone() {
        if (placing()) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc height id=%d m=%.2f (pinch)", movableId, placed.get(movableId).heightM));
        }
    }

    // True when a tap goes to a figure: one waiting to be placed, or the movable one while it is not fixed.
    boolean takesTaps() {
        return pending != null || placing();
    }

    // Final: the figure stays where it is and as tall as it is; only a long press removes it.
    void fix() {
        if (!placing()) {
            return;
        }
        tapWaiting = null;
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
        tapWaiting = null;
        replaceMovable();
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

    void discardPending() {
        generation++;
        pending = null;
        tapWaiting = null;
        show(State.IDLE, "");
        AppLog.info("npc pending discarded");
    }

    // A tap at upright picture shares of the shown frame; true when it was taken by a figure: the waiting one is placed
    // there, else the movable one is re-anchored there (same cut-out, no upload). Before AR tracks, the latest tap is
    // kept and used once it does.
    boolean placeAt(double across, double down, int turn) {
        NpcFigure figure = pending != null ? pending : placing() ? placed.get(movableId).figure : null;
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
        double[] sensor = ArMath.uprightToSensor(across, down, turn);
        int ticket = generation;
        boolean asked = CameraService.npcPlace(figure.id, sensor[0], sensor[1],
            (feet, camera, source) -> handler.post(() -> placedAt(ticket, figure, feet, camera, source)),
            why -> handler.post(() -> notPlaced(ticket, figure, why)));
        if (!asked) {
            tapWaiting = new double[] {across, down, turn};
            show(pending != null ? State.READY : State.IDLE, pending != null ? READY_TEXT : "");
            return true;
        }
        show(State.PLACING, pending != null ? PLACING_TEXT : "");
        return true;
    }

    // AR's state or frame changed: a tap kept while AR was starting is placed once it tracks, and the pane follows.
    void arChanged() {
        double[] tap = tapWaiting;
        ArView view = CameraService.arView();
        boolean waiting = pending != null ? state == State.READY : placing() && state != State.PLACING;
        if (tap != null && waiting && view != null && view.tracking) {
            placeAt(tap[0], tap[1], (int) tap[2]);
            return;
        }
        String shown = message();
        if (!shown.equals(shownMessage)) {
            changed();
        }
    }

    // A long press at upright picture shares of a picture of this size; true when a placed NPC there was removed.
    boolean removeAt(double across, double down, int pictureWidth, int pictureHeight) {
        ArView view = CameraService.arView();
        if (view == null) {
            return false;
        }
        List<Sprite> shown = sprites(view);
        for (int i = shown.size() - 1; i >= 0; i--) {
            Sprite sprite = shown.get(i);
            NpcMath.Billboard b = sprite.billboard;
            if (NpcMath.covers(b.feetX * pictureWidth, b.feetY * pictureHeight, b.headX * pictureWidth, b.headY * pictureHeight,
                sprite.widthPerHeight(), across * pictureWidth, down * pictureHeight)) {
                placed.remove(sprite.id);
                if (sprite.id == movableId) {
                    forgetMovable();
                }
                publishPlaced();
                CameraService.npcRemove(sprite.id);
                AppLog.info("npc removed id=" + sprite.id + " (long press)");
                changed();
                return true;
            }
        }
        return false;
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
            sprites.add(new Sprite(entry.getKey(), billboard, one.figure.facing(angle).picture, view.tracking, entry.getKey() == outlinedNow));
        }
        return sprites;
    }

    void clearPlaced(String reason) {
        int count = placed.size();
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
        double height = moved ? placed.get(figure.id).heightM : heightM;
        placed.put(figure.id, new Placed(figure, NpcMath.azimuthDegrees(feet, camera), height));
        publishPlaced();
        if (!moved) {
            pending = null;
            movableId = figure.id;
        }
        latestId = figure.id;
        AppLog.info(String.format(java.util.Locale.ROOT, "npc %s id=%d source=%s feet=%.2f,%.2f,%.2f height=%.2f", moved ? "moved" : "placed",
            figure.id, source, feet[0], feet[1], feet[2], height));
        show(State.IDLE, "");
    }

    private void notPlaced(int ticket, NpcFigure figure, String why) {
        if (ticket != generation) {
            return;
        }
        if (pending == figure) {
            AppLog.info("npc not placed: " + why);
            show(State.READY, "Could not place: " + why);
        } else {
            AppLog.info("npc not moved: " + why);
            show(State.IDLE, NOT_MOVED_TEXT + why);
        }
    }

    // A new upload: a movable figure is replaced; a fixed one stays where it is.
    private void replaceMovable() {
        if (movableId != NONE && placed.remove(movableId) != null) {
            publishPlaced();
            CameraService.npcRemove(movableId);
            AppLog.info("npc replaced id=" + movableId + " (new picture)");
        }
        forgetMovable();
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
