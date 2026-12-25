package local.pcphone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.function.Consumer;

public class CameraService extends Service {

    static volatile CameraService current;
    static volatile String lastStartError = "";
    static final java.util.Set<Consumer<PreviewFrame>> previewSinks = new java.util.concurrent.CopyOnWriteArraySet<>();
    static volatile CameraLens lens = CameraLens.WIDE;
    // One camera, two places to show it: the floating pane (the panel's eye) and the conversation page's pane. Each
    // place opens and closes only its own view; the camera runs while either view is wanted.
    static volatile boolean floatingView;
    static volatile boolean pageView;

    private static final String CHANNEL_ID = "pcphone_camera";
    private static final int NOTIFICATION_ID = 2;
    private static final String ACTION_TURN_OFF = "local.pcphone.CAMERA_OFF";
    static final String ACTION_ARPROBE = "local.pcphone.ARPROBE";
    private static final String ACTION_ARPROBE_STOP = "local.pcphone.ARPROBE_STOP";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean capturing;
    private volatile boolean ready;
    private volatile LiveCamera live;
    private boolean switching;
    private static final int NO_ROTATION_YET = -1;
    private volatile int shownRotation = NO_ROTATION_YET;
    private volatile int shownWidth;
    private volatile int shownHeight;
    private static final long SWITCH_CLOSE_WAIT_MS = 1500;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_TURN_OFF.equals(intent.getAction())) {
            AppLog.info("camera service is about to stop: turned off");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_ARPROBE_STOP.equals(intent.getAction())) {
            ArProbe.stopAndWait("turned off in the notification");
            return START_NOT_STICKY;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "PC Phone camera", NotificationManager.IMPORTANCE_LOW));
        if (intent != null && ACTION_ARPROBE.equals(intent.getAction())) {
            return startArProbe();
        }
        if (ArProbe.running()) {
            ArProbe.stopAndWait("the camera view was turned on");
        }
        lens = CameraLens.WIDE;
        try {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        } catch (SecurityException | IllegalStateException refused) {
            lastStartError = refused.getClass().getSimpleName() + ": " + refused.getMessage();
            AppLog.info("camera service refused: " + lastStartError);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (live != null) {
            live.close();
            ready = false;
        }
        lastStartError = "";
        current = this;
        AppLog.info("camera service started, camera is opening");
        live = new LiveCamera(this, lens, this::showPreview, this::cameraLost);
        live.open(this::cameraIsReady, this::cameraFailedToOpen);
        announceChange();
        return START_NOT_STICKY;
    }

    // The probe opens the camera through ARCore instead of LiveCamera, so it runs only while the camera view is off.
    private int startArProbe() {
        boolean cameraViewOn = current == this || live != null;
        try {
            startForeground(NOTIFICATION_ID, cameraViewOn ? buildNotification() : buildArProbeNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        } catch (SecurityException | IllegalStateException refused) {
            ArProbe.refused("camera service refused: " + refused.getClass().getSimpleName() + ": " + refused.getMessage());
            stopSelf();
            return START_NOT_STICKY;
        }
        if (cameraViewOn) {
            ArProbe.refused(ArProbeCommand.CAMERA_BUSY);
            return START_NOT_STICKY;
        }
        if (!ArProbe.start(this, this::afterArProbe)) {
            AppLog.info("arprobe is already running");
        }
        return START_NOT_STICKY;
    }

    private void afterArProbe() {
        mainHandler.post(() -> {
            if (live == null && current != this) {
                AppLog.info("camera service is about to stop: AR probe ended");
                stopSelf();
            }
        });
    }

    @Override
    public void onDestroy() {
        AppLog.info("camera service is stopping");
        ArProbe.stopAndWait("the camera service is stopping");
        current = null;
        ready = false;
        floatingView = false;
        pageView = false;
        if (live != null) {
            live.close();
        }
        HeldPhoto.discard();
        announceChange();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    void takeNewPhoto(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        takePicture(CameraSource.PHOTO, onPhoto, onFailure);
    }

    void takePicture(CameraSource source, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        mainHandler.post(() -> {
            if (capturing) {
                onFailure.accept("a photo is already being taken");
                return;
            }
            if (!ready) {
                onFailure.accept("the camera is still starting");
                return;
            }
            capturing = true;
            AppLog.info("delegate to camera: take a " + (source == CameraSource.PREVIEW ? "preview frame" : "photo"));
            if (source == CameraSource.PREVIEW) {
                live.takePreviewFrame(photo -> afterCapture(photo, onPhoto), reason -> afterFailure(reason, onFailure));
            } else {
                live.takePhoto(photo -> afterCapture(photo, onPhoto), reason -> afterFailure(reason, onFailure));
            }
        });
    }

    static String frameSize() {
        CameraService service = current;
        LiveCamera camera = service == null ? null : service.live;
        return camera == null ? "" : camera.frameSizeText();
    }

    // How the camera looks now, for the vision overlay: null while it is not running or no picture was shown yet.
    static CameraView view() {
        CameraService service = current;
        LiveCamera camera = service == null ? null : service.live;
        if (camera == null || !service.ready || service.shownWidth == 0) {
            return null;
        }
        CameraFov fov = camera.fov();
        return new CameraView(fov == null ? CameraFov.assumed(lens) : fov, camera.deviceTurn(), service.shownWidth, service.shownHeight);
    }

    static CameraFov currentFov() {
        CameraService service = current;
        LiveCamera camera = service == null ? null : service.live;
        CameraFov fov = camera == null ? null : camera.fov();
        return fov == null ? CameraFov.assumed(lens) : fov;
    }

    static final class CameraView {
        final CameraFov fov;
        final int turn;
        final int width;
        final int height;

        CameraView(CameraFov fov, int turn, int width, int height) {
            this.fov = fov;
            this.turn = turn;
            this.width = width;
            this.height = height;
        }
    }

    boolean focusOn(FocusSpot spot) {
        return ready && live.focusOn(spot);
    }

    private void afterCapture(CapturedPhoto photo, Consumer<CapturedPhoto> onPhoto) {
        mainHandler.post(() -> {
            capturing = false;
            HeldPhoto.keep(photo);
            AppLog.info("back from camera: photo taken");
            onPhoto.accept(photo);
        });
    }

    // Every camera start opens the main lens; a switch lasts until the camera closes and is not remembered.
    void switchLens() {
        switchLens(null);
    }

    // target null: the next lens, as the button does; otherwise that lens, as "pcphone camera lens NAME" asks.
    void switchLens(CameraLens target) {
        mainHandler.post(() -> {
            if (current != this || live == null || capturing) {
                return;
            }
            CameraLens wanted = target == null ? nextLens() : target;
            if (wanted == lens) {
                return;
            }
            if (target != null && !lensAvailable(target)) {
                AppLog.info("camera lens " + target.label + " is not available on this phone");
                return;
            }
            lens = wanted;
            DrawingBoard.shared.cameraChanged("lens");
            AppLog.info("camera lens switched to " + lens.label);
            ready = false;
            LiveCamera old = live;
            live = null;
            switching = true;
            Runnable openNext = () -> {
                if (current != this || live != null) {
                    return;
                }
                live = new LiveCamera(this, lens, this::showPreview, this::cameraLost);
                live.open(() -> {
                    switching = false;
                    cameraIsReady();
                }, this::lensFailedToOpen);
                announceChange();
            };
            mainHandler.postDelayed(openNext, SWITCH_CLOSE_WAIT_MS);
            old.close(() -> {
                mainHandler.removeCallbacks(openNext);
                openNext.run();
            });
            announceChange();
        });
    }

    private boolean lensAvailable(CameraLens wanted) {
        try {
            android.hardware.camera2.CameraManager manager = getSystemService(android.hardware.camera2.CameraManager.class);
            java.util.List<CameraLens.BackCamera> backCameras = LiveCamera.backCameras(manager);
            return wanted.available(backCameras, LiveCamera.maxZoom(manager, CameraLens.WIDE.cameraId(backCameras)));
        } catch (android.hardware.camera2.CameraAccessException | RuntimeException e) {
            return false;
        }
    }

    private CameraLens nextLens() {
        try {
            android.hardware.camera2.CameraManager manager = getSystemService(android.hardware.camera2.CameraManager.class);
            java.util.List<CameraLens.BackCamera> backCameras = LiveCamera.backCameras(manager);
            return lens.next(backCameras, LiveCamera.maxZoom(manager, CameraLens.WIDE.cameraId(backCameras)));
        } catch (android.hardware.camera2.CameraAccessException | RuntimeException e) {
            AppLog.info("camera lens switch failed: " + e.getClass().getSimpleName());
            return lens;
        }
    }

    static void showIn(Context context, boolean page, boolean on) {
        if (page) {
            pageView = on;
        } else {
            floatingView = on;
        }
        AppLog.info("camera view " + (page ? "page" : "floating") + (on ? " on" : " off"));
        if (floatingView || pageView) {
            if (current == null && on) {
                context.startForegroundService(new Intent(context, CameraService.class));
            }
        } else if (current != null) {
            context.stopService(new Intent(context, CameraService.class));
        }
        context.sendBroadcast(new Intent(VoiceService.ACTION_MODE_CHANGED).setPackage(context.getPackageName()));
    }

    static boolean floatingShown() {
        return current != null && floatingView;
    }

    static boolean pageShown() {
        return current != null && pageView;
    }

    static boolean modeOn() {
        return current != null;
    }

    private void cameraIsReady() {
        AppLog.info("camera is ready");
        ready = true;
    }

    private void showPreview(PreviewFrame frame) {
        int previous = shownRotation;
        shownRotation = frame.rotation;
        shownWidth = frame.picture.getWidth();
        shownHeight = frame.picture.getHeight();
        if (previous != NO_ROTATION_YET && previous != frame.rotation) {
            mainHandler.post(() -> DrawingBoard.shared.cameraChanged("rotation"));
        }
        for (Consumer<PreviewFrame> sink : previewSinks) {
            sink.accept(frame);
        }
    }

    // A lens that fails to open falls back to the main lens once, so a switch never closes the camera view.
    private void lensFailedToOpen(String reason) {
        mainHandler.post(() -> {
            if (current != this) {
                return;
            }
            if (lens == CameraLens.WIDE) {
                switching = false;
                cameraFailedToOpen(reason);
                return;
            }
            AppLog.info("camera lens " + lens.label + " did not open (" + reason + "), back to the main lens");
            lens = CameraLens.WIDE;
            DrawingBoard.shared.cameraChanged("lens");
            LiveCamera failed = live;
            live = null;
            failed.close(() -> {
                live = new LiveCamera(this, lens, this::showPreview, this::cameraLost);
                live.open(() -> {
                    switching = false;
                    cameraIsReady();
                }, this::cameraFailedToOpen);
                announceChange();
            });
        });
    }

    private void cameraFailedToOpen(String reason) {
        lastStartError = "camera did not open: " + reason;
        AppLog.info(lastStartError);
        mainHandler.post(this::stopSelf);
    }

    private void cameraLost(String reason) {
        lastStartError = "camera lost: " + reason;
        AppLog.info(lastStartError);
        mainHandler.post(this::stopSelf);
    }

    private void afterFailure(String reason, Consumer<String> onFailure) {
        AppLog.info("back from camera: photo failed: " + reason);
        mainHandler.post(() -> {
            capturing = false;
            onFailure.accept(reason);
        });
    }

    private void announceChange() {
        sendBroadcast(new Intent(VoiceService.ACTION_MODE_CHANGED).setPackage(getPackageName()));
    }

    private Notification.Builder withCameraIcon() {
        return new Notification.Builder(this, CHANNEL_ID).setSmallIcon(StatusIcon.camera(this));
    }

    private Notification buildArProbeNotification() {
        Intent stop = new Intent(this, CameraService.class).setAction(ACTION_ARPROBE_STOP);
        PendingIntent stopIntent = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_IMMUTABLE);
        return withCameraIcon()
                .setContentTitle("AR probe is running")
                .setContentText("Debug test of ARCore tracking with the camera. It stops by itself after 10 minutes.")
                .addAction(new Notification.Action.Builder(null, "Stop", stopIntent).build())
                .setOngoing(true)
                .build();
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, CameraModeActivity.class);
        PendingIntent openIntent = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Intent turnOff = new Intent(this, CameraService.class).setAction(ACTION_TURN_OFF);
        PendingIntent turnOffIntent = PendingIntent.getService(this, 1, turnOff, PendingIntent.FLAG_IMMUTABLE);
        return withCameraIcon()
                .setContentTitle("Camera view is on")
                .setContentText("The AI can see through the camera while the view is on. Tap the eye to stop.")
                .setContentIntent(openIntent)
                .addAction(new Notification.Action.Builder(null, "Turn off", turnOffIntent).build())
                .setOngoing(true)
                .build();
    }
}
