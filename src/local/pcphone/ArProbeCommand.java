package local.pcphone;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

final class ArProbeCommand {

    static final String AR_VISION_BUSY = "AR is running (a figure in the camera pane, or Scan frame with the AR switch on): clear the figure or turn Scan frame off first";
    static final String CAMERA_BUSY = "the camera view is on and holds the camera (CameraService/LiveCamera): turn it off first";

    private final Context context;
    private final Consumer<JSONObject> reply;

    ArProbeCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context;
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals("arprobe") || line.startsWith("arprobe ");
    }

    void run(String line) {
        String choice = line.equals("arprobe") ? "status" : line.substring("arprobe ".length()).trim();
        try {
            if (choice.equals("start")) {
                start();
            } else if (choice.equals("stop")) {
                stop();
            } else if (choice.equals("status")) {
                reply.accept(ArProbe.latest().json());
            } else {
                reply.accept(failure("use arprobe start|stop|status"));
            }
        } catch (JSONException | RuntimeException e) {
            reply.accept(failure(e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    private void start() throws JSONException {
        if (ArProbe.running()) {
            reply.accept(failure("the AR probe is already running"));
            return;
        }
        if (ArVision.active() || CameraService.arRunning()) {
            reply.accept(failure(AR_VISION_BUSY));
            return;
        }
        if (CameraService.modeOn()) {
            reply.accept(failure(CAMERA_BUSY));
            return;
        }
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            reply.accept(failure("the app has no camera permission"));
            return;
        }
        context.startForegroundService(new Intent(context, CameraService.class).setAction(CameraService.ACTION_ARPROBE));
        reply.accept(new JSONObject().put("event", "arprobe").put("ok", true).put("starting", true)
            .put("session", ArProbe.SESSION_KIND).put("auto_stop_ms", ArProbe.AUTO_STOP_MS));
    }

    private void stop() {
        if (!ArProbe.running()) {
            reply.accept(failure("the AR probe is not running"));
            return;
        }
        new Thread(() -> {
            ArProbe.stopAndWait("stop command");
            try {
                reply.accept(ArProbe.latest().json());
            } catch (JSONException e) {
                reply.accept(failure(e.getMessage()));
            }
        }, "arprobe-stop").start();
    }

    private static JSONObject failure(String message) {
        try {
            return new JSONObject().put("event", "arprobe").put("ok", false).put("error", message);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }
}
