package local.pcphone;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

final class CameraEye {

    enum Route { T1_FROM_THE_ACCESSIBILITY_SERVICE, T2_WITH_A_VISIBLE_STRIP, T3_FROM_A_NOTIFICATION_BUTTON }

    // provisional: the live test on the phone picks one route, then the other two are deleted
    static volatile Route route = Route.T1_FROM_THE_ACCESSIBILITY_SERVICE;
    static volatile String lastResult = "not tried yet";
    static volatile long lastResultAtMs;

    private static final String TAG = "PCCAM";
    private static final String CHANNEL_ID = "pcphone_camera_eye";
    private static final int NOTIFICATION_ID = 3;
    private static final int NOTIFICATION_REQUEST = 3;
    private static final long START_WAIT_MS = 2500;
    private static final int STRIP_WIDTH_DP = 160;
    private static final int STRIP_HEIGHT_DP = 90;
    private static final int STRIP_TOP_DP = 48;
    private static final int STRIP_SIDE_DP = 12;
    private static final int STRIP_COLOUR = 0xE6C62828;

    private final Context context;
    private final WindowManager windowManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextView strip;
    private boolean startPending;

    CameraEye(Context context, WindowManager windowManager) {
        this.context = context;
        this.windowManager = windowManager;
    }

    void toggle() {
        if (CameraService.floatingShown()) {
            turnOff();
            return;
        }
        if (CameraService.modeOn()) {
            CameraService.showIn(context, false, true);
            return;
        }
        CameraService.floatingView = true;
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            report("Camera permission needed: tap Allow on the next screen");
            askForCameraPermission();
            return;
        }
        if (route == Route.T3_FROM_A_NOTIFICATION_BUTTON) {
            postNotificationButton();
            return;
        }
        if (route == Route.T2_WITH_A_VISIBLE_STRIP) {
            showStrip();
        }
        startCameraService();
    }

    void snapshot() {
        if (CameraService.modeOn()) {
            context.startService(new Intent(context, VoiceService.class).setAction(VoiceService.ACTION_SNAPSHOT));
            return;
        }
        report("Turn the camera view on first: tap the eye");
    }

    void cycleRoute() {
        Route[] routes = Route.values();
        route = routes[(route.ordinal() + 1) % routes.length];
        Toast.makeText(context, "Camera test route " + route, Toast.LENGTH_SHORT).show();
        report("route set to " + route);
    }

    void syncStrip() {
        if (!CameraService.modeOn() && !startPending) {
            hideStrip();
        }
    }

    void hideStrip() {
        if (strip == null) {
            return;
        }
        windowManager.removeView(strip);
        strip = null;
    }

    private void turnOff() {
        CameraService.showIn(context, false, false);
        hideStrip();
        report(route + ": camera view turned off with the eye");
    }

    private void startCameraService() {
        startPending = true;
        try {
            context.startForegroundService(new Intent(context, CameraService.class));
        } catch (RuntimeException refused) {
            startPending = false;
            hideStrip();
            report(route + ": Android refused to start the camera service (" + refused.getClass().getSimpleName() + ": " + refused.getMessage() + ")");
            return;
        }
        mainHandler.postDelayed(this::probePhoto, START_WAIT_MS);
    }

    private void probePhoto() {
        startPending = false;
        CameraService service = CameraService.current;
        if (service == null) {
            hideStrip();
            report(route + ": the camera service did not stay up (" + CameraService.lastStartError + ")");
            return;
        }
        service.takeNewPhoto(this::reportPhoto, reason -> report(route + ": the service is up but the probe photo failed (" + reason + ")"));
    }

    private void reportPhoto(CapturedPhoto photo) {
        int bytes = photo.jpegAt(PhotoLevel.SMALL).length;
        HeldPhoto.discard();
        report(route + ": the service is up and a probe photo worked (" + bytes + " bytes, not viewed, discarded)");
    }

    private void showStrip() {
        if (strip != null) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        TextView view = new TextView(context);
        view.setText("PC camera");
        view.setTextColor(Color.WHITE);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundColor(STRIP_COLOUR);
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(
            (int) (STRIP_WIDTH_DP * density),
            (int) (STRIP_HEIGHT_DP * density),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.END;
        layout.x = (int) (STRIP_SIDE_DP * density);
        layout.y = (int) (STRIP_TOP_DP * density);
        windowManager.addView(view, layout);
        strip = view;
    }

    private void postNotificationButton() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "PC Phone camera test", NotificationManager.IMPORTANCE_HIGH));
        Intent start = new Intent(context, CameraService.class);
        PendingIntent turnOn = PendingIntent.getForegroundService(context, NOTIFICATION_REQUEST, start, PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(StatusIcon.resource(context))
            .setContentTitle("Camera test")
            .setContentText("Tap the button to turn the camera on")
            .addAction(new Notification.Action.Builder(null, "Turn on camera", turnOn).build())
            .setAutoCancel(true)
            .build();
        manager.notify(NOTIFICATION_ID, notification);
        report(route + ": notification posted, tap Turn on camera in it, then run pcphone photo");
    }

    private void askForCameraPermission() {
        Intent intent = new Intent(context, CameraModeActivity.class);
        intent.putExtra(CameraModeActivity.EXTRA_CAMERA, true);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private void report(String text) {
        lastResult = text;
        lastResultAtMs = SystemClock.elapsedRealtime();
        Log.i(TAG, text);
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(context, text, Toast.LENGTH_LONG).show());
    }
}
