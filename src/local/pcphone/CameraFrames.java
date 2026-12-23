package local.pcphone;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

final class CameraFrames {

    static final String ACTION_FRAME_TAKEN = "local.pcphone.CAMERA_FRAME_TAKEN";
    static volatile CameraFrames current;
    static volatile boolean takingPictureNow;
    static volatile CapturedPhoto lastPicture;
    static volatile int lastPictureId;
    static volatile boolean lastPictureIsSnapshot;
    static final int MIN_INTERVAL_S = 3;
    static final int MAX_INTERVAL_S = 60;
    // provisional: the default interval and the automatic switch-off are guesses until the user settles them
    static final int DEFAULT_INTERVAL_S = 5;
    private static final long AUTO_OFF_MS = 10 * 60_000L;
    private static final long FIRST_FRAME_DELAY_MS = 3000;
    private static final int MAX_FAILURES_IN_A_ROW = 5;
    private static final long SNAPSHOT_RETRY_MS = 1500;
    private static final int SNAPSHOT_RETRIES = 3;
    private static final String KIND_INTERVAL = "interval";
    private static final String KIND_SNAPSHOT = "snapshot";

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Consumer<JSONObject> announce;
    private final Consumer<String> reportError;
    private final Runnable tick = this::takeIntervalFrame;
    private volatile int intervalSeconds = DEFAULT_INTERVAL_S;
    private volatile int frameCount;
    private volatile boolean intervalOn;
    private volatile String lastFailure = "";
    private int failuresInARow;
    private long loopStartedAtMs;
    private boolean looping;

    CameraFrames(Context context, Consumer<JSONObject> announce, Consumer<String> reportError) {
        this.context = context;
        this.announce = announce;
        this.reportError = reportError;
        current = this;
    }

    int intervalSeconds() {
        return intervalSeconds;
    }

    boolean intervalOn() {
        return intervalOn;
    }

    void toggleInterval() {
        handler.post(() -> applyIntervalOn(!intervalOn));
    }

    void setIntervalOn(boolean on) {
        handler.post(() -> applyIntervalOn(on));
    }

    private void applyIntervalOn(boolean on) {
        if (!CameraService.modeOn()) {
            reportError.accept("turn the camera view on first: tap the eye");
            return;
        }
        intervalOn = on;
        syncLoopWithCamera();
        context.sendBroadcast(new Intent(VoiceService.ACTION_MODE_CHANGED).setPackage(context.getPackageName()));
    }

    void continueNumbering() {
        SavedPictures.findHighestId(context, highest -> frameCount = Math.max(frameCount, highest));
    }

    void announceCleared(long clearedAtMs) {
        try {
            announce.accept(new JSONObject().put("event", "pictures_cleared").put("cleared_at", clearedAtMs));
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    int frameCount() {
        return frameCount;
    }

    String lastFailure() {
        return lastFailure;
    }

    void setIntervalSeconds(int seconds) {
        intervalSeconds = seconds;
        cameraChanged();
    }

    void cameraChanged() {
        handler.post(this::syncLoopWithCamera);
    }

    void takeSnapshot() {
        handler.post(() -> attemptSnapshot(0));
    }

    void announceSnapshot(CapturedPhoto photo) {
        handler.post(() -> keepSnapshot(photo));
    }

    void snapshotFailed(String reason) {
        handler.post(() -> {
            lastFailure = reason;
            reportError.accept("snapshot failed: " + reason);
        });
    }

    private void syncLoopWithCamera() {
        boolean cameraOn = CameraService.modeOn();
        if (!cameraOn) {
            intervalOn = false;
        }
        boolean wanted = cameraOn && intervalOn && intervalSeconds > 0;
        if (wanted && !looping) {
            looping = true;
            AppLog.info("camera interval pictures started every_s=" + intervalSeconds);
            failuresInARow = 0;
            loopStartedAtMs = SystemClock.elapsedRealtime();
            handler.postDelayed(tick, FIRST_FRAME_DELAY_MS);
        } else if (!wanted && looping) {
            looping = false;
            handler.removeCallbacks(tick);
            AppLog.info("camera interval pictures stopped");
        }
    }

    private void takeIntervalFrame() {
        CameraService service = CameraService.current;
        if (service == null || !looping) {
            looping = false;
            return;
        }
        if (SystemClock.elapsedRealtime() - loopStartedAtMs > AUTO_OFF_MS) {
            AppLog.info("camera is about to switch off: time limit");
            looping = false;
            context.stopService(new Intent(context, CameraService.class));
            return;
        }
        seeing(true);
        service.takeNewPhoto(this::afterIntervalFrame, this::afterIntervalFailure);
    }

    private void afterIntervalFrame(CapturedPhoto photo) {
        failuresInARow = 0;
        frameCount++;
        announceFrame(photo, KIND_INTERVAL, frameCount, false);
        scheduleNextFrame();
    }

    private void afterIntervalFailure(String reason) {
        seeing(false);
        lastFailure = reason;
        failuresInARow++;
        if (failuresInARow >= MAX_FAILURES_IN_A_ROW) {
            looping = false;
            reportError.accept("camera frames stopped after " + MAX_FAILURES_IN_A_ROW + " failures in a row: " + reason);
            return;
        }
        scheduleNextFrame();
    }

    private void scheduleNextFrame() {
        if (looping) {
            handler.postDelayed(tick, intervalSeconds * 1000L);
        }
    }

    private void attemptSnapshot(int attempt) {
        CameraService service = CameraService.current;
        if (service == null) {
            reportError.accept("snapshot needs camera mode on: tap the eye first");
            return;
        }
        seeing(true);
        service.takeNewPhoto(this::keepSnapshot, reason -> retrySnapshot(attempt, reason));
    }

    private void retrySnapshot(int attempt, String reason) {
        seeing(false);
        if (attempt < SNAPSHOT_RETRIES) {
            handler.postDelayed(() -> attemptSnapshot(attempt + 1), SNAPSHOT_RETRY_MS);
        } else {
            lastFailure = reason;
            reportError.accept("snapshot failed: " + reason);
        }
    }

    private void keepSnapshot(CapturedPhoto photo) {
        frameCount++;
        int id = frameCount;
        AppLog.info("delegate to storage: save picture id=" + id);
        SavedPictures.save(context, id, photo, failure -> {
            AppLog.info("back from storage: picture id=" + id + " saved=" + (failure == null));
            if (failure != null) {
                lastFailure = "picture not saved: " + failure;
                reportError.accept(lastFailure);
            }
            announceFrame(photo, KIND_SNAPSHOT, id, failure == null);
        });
    }

    private void seeing(boolean now) {
        if (takingPictureNow == now) {
            return;
        }
        takingPictureNow = now;
        context.sendBroadcast(new Intent(VoiceService.ACTION_MODE_CHANGED).setPackage(context.getPackageName()));
    }

    private void announceFrame(CapturedPhoto photo, String kind, int id, boolean saved) {
        lastPicture = photo;
        lastPictureId = id;
        lastPictureIsSnapshot = KIND_SNAPSHOT.equals(kind);
        takingPictureNow = false;
        PhotoLevel.Dimensions size = photo.sizeAt(PhotoLevel.MEDIUM);
        JSONObject json = new JSONObject();
        try {
            json.put("event", "camera_frame");
            json.put("id", id);
            json.put("kind", kind);
            json.put("saved", saved);
            json.put("width", size.width);
            json.put("height", size.height);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        announce.accept(json);
        context.sendBroadcast(new Intent(ACTION_FRAME_TAKEN).setPackage(context.getPackageName()));
    }
}
