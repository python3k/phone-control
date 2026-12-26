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
import android.os.SystemClock;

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
    // The chat pane's pinch zoom; Camera2 applies it outside AR, the pane zooms AR frames itself.
    static volatile float pinchZoom = PaneZoom.MIN;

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
    // provisional: time for ARCore to let go of the camera before Camera2 opens it for a full photo
    private static final long CAMERA_HANDOVER_MS = 200;
    private static final long PHOTO_RESUME_GIVE_UP_MS = 15_000;
    private static final long SPEED_CHECK_MS = 1000;
    private static final long AR_CLOSING_POLL_MS = 100;
    private static final long AR_CLOSING_GIVE_UP_MS = 3000;
    private volatile ArVision ar;
    private boolean arSwitching;
    private boolean arRefused;
    private String arRefusedReason = "";
    private Consumer<String> photoWaitingForArPause;
    private LiveCamera stillDuringAr;
    private final SpeedGate speedGate = new SpeedGate();
    private SpeedWatch speedWatch;
    private final Runnable speedCheck = this::checkSpeed;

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
        lastStartError = "";
        current = this;
        DisplayTurn.watch(this);
        if (ar != null || arSwitching) {
            announceChange();
            return START_NOT_STICKY;
        }
        if (live != null) {
            live.close();
            ready = false;
            live = null;
        }
        AppLog.info("camera service started, camera is opening");
        updateArMode();
        if (ar == null && !arSwitching) {
            openLiveWhenArIsClosed(SystemClock.uptimeMillis() + AR_CLOSING_GIVE_UP_MS);
        }
        announceChange();
        return START_NOT_STICKY;
    }

    // An AR session of a previous service may still be letting go of the camera; LiveCamera waits for it, briefly.
    private void openLiveWhenArIsClosed(long giveUpAt) {
        if (current != this || live != null || ar != null || arSwitching) {
            return;
        }
        if ((ArVision.active() || stillDuringAr != null) && SystemClock.uptimeMillis() < giveUpAt) {
            mainHandler.postDelayed(() -> openLiveWhenArIsClosed(giveUpAt), AR_CLOSING_POLL_MS);
            return;
        }
        live = new LiveCamera(this, lens, this::showPreview, this::cameraLost);
        live.open(this::cameraIsReady, this::cameraFailedToOpen);
        announceChange();
    }

    static void visionChanged() {
        CameraService service = current;
        if (service != null) {
            service.mainHandler.post(service::updateArMode);
        }
    }

    static void arSettingChanged() {
        visionChanged();
    }

    // The AR drawing switches: the graphics chip off ends GL drawing at once (the CPU picture path takes over), on
    // applies at the next AR start; occlusion and the steady picture follow their switches at once.
    static void arDrawChanged() {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision == null) {
            return;
        }
        vision.occlusion(ArDrawSettings.occlusionOn(service));
        vision.steady(ArDrawSettings.steadyOn(service));
        if (!ArDrawSettings.gpuOn(service)) {
            vision.gpuOffBySetting();
        }
    }

    // Whether the GL picture is steadied right now.
    static boolean arSteadying() {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        return vision != null && vision.steadying();
    }

    // Whether figures are hidden behind real objects right now: GL drawing with occlusion on and a depth image in use.
    static boolean arOccluding() {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        return vision != null && vision.occluding();
    }

    static boolean arRunning() {
        CameraService service = current;
        return service != null && (service.ar != null || service.arSwitching);
    }

    // The AR frame the overlay projects into, or null while AR vision does not run.
    static ArView arView() {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        return vision == null ? null : vision.latestView();
    }

    // How AR's preview reaches the panes: gl, cpu, or off while AR does not run.
    static String arPreviewPath() {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        return vision == null ? "off" : vision.drawsWithGl() ? "gl" : "cpu";
    }

    static void arAnchor(long objectId, float[] points) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision != null) {
            vision.anchor(objectId, points);
        }
    }

    static void arKeepOnly(java.util.Set<Long> objectIds) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision != null) {
            vision.keepOnly(objectIds);
        }
    }

    static void arDetachAll(String reason) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision != null) {
            vision.detachAll(reason);
        }
    }

    // false when AR does not run, so nothing was asked
    static boolean npcPlace(long npcId, double sensorX, double sensorY, ArVision.NpcPlaced onPlaced, Consumer<String> onFailure) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision == null) {
            return false;
        }
        vision.placeNpc(npcId, sensorX, sensorY, onPlaced, onFailure);
        return true;
    }

    static boolean npcRestore(long npcId, float[] feet, Runnable onRestored, Consumer<String> onFailure) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision == null) {
            return false;
        }
        vision.restoreNpc(npcId, feet, onRestored, onFailure);
        return true;
    }

    static void npcRemove(long npcId) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision != null) {
            vision.removeNpc(npcId);
        }
    }

    static void npcRemoveAll(String reason) {
        CameraService service = current;
        ArVision vision = service == null ? null : service.ar;
        if (vision != null) {
            vision.removeAllNpcs(reason);
        }
    }

    static void npcChanged() {
        visionChanged();
    }

    static void setPinchZoom(float zoom) {
        float wanted = PaneZoom.clamp(zoom);
        if (wanted == pinchZoom) {
            return;
        }
        pinchZoom = wanted;
        CameraService service = current;
        LiveCamera camera = service == null ? null : service.live;
        if (camera != null) {
            camera.zoomChanged();
        }
    }

    // AR is asked for by Scan frame with the AR switch on (AR vision, parked) or by a figure waiting or placed (AR NPC).
    private boolean arAsked() {
        return visionArAsked() || NpcStage.shared.wantsAr();
    }

    private boolean visionArAsked() {
        return VisionMode.shared.on() && VoiceService.arAnchorOn(this);
    }

    // AR runs while it is asked for with the camera on, ARCore did not fail since it was asked for and the phone is not
    // moving faster than walking.
    private boolean arWanted() {
        return current == this && arAsked() && !arRefused && !speedGate.paused(SystemClock.uptimeMillis());
    }

    private void updateArMode() {
        if (current != this) {
            return;
        }
        boolean asked = arAsked();
        if (!asked) {
            arRefused = false;
            arRefusedReason = "";
            speedGate.reset();
        }
        watchSpeed(asked);
        boolean wanted = arWanted();
        if (wanted && ar == null && !arSwitching) {
            enterAr();
        } else if (!wanted && ar != null) {
            leaveAr(!asked ? "no figure and no AR Scan frame" : arRefused ? "AR failed" : "moving fast");
        }
        if (ar == null && !arSwitching) {
            showIdleArState(asked);
        }
    }

    private void showIdleArState(boolean asked) {
        ArStatus.Mode before = ArStatus.mode();
        if (!asked) {
            ArStatus.set(ArStatus.Mode.OFF, "");
        } else if (arRefused) {
            ArStatus.set(ArStatus.Mode.UNAVAILABLE, arRefusedReason);
        } else if (speedGate.paused(SystemClock.uptimeMillis())) {
            ArStatus.set(ArStatus.Mode.MOVING, "faster than " + Math.round(SpeedGate.LIMIT_MPS * 3.6) + " km/h");
        }
        if (before != ArStatus.mode()) {
            announceChange();
            VisionMode.shared.arChanged();
            NpcStage.shared.arChanged();
        }
    }

    private void watchSpeed(boolean wanted) {
        mainHandler.removeCallbacks(speedCheck);
        if (!wanted) {
            if (speedWatch != null) {
                speedWatch.stop();
            }
            return;
        }
        if (speedWatch == null) {
            speedWatch = new SpeedWatch(this, this::speedSample);
        }
        speedWatch.start();
        mainHandler.postDelayed(speedCheck, SPEED_CHECK_MS);
    }

    private void checkSpeed() {
        if (current == this) {
            updateArMode();
        }
    }

    private void speedSample(double metresPerSecond) {
        boolean before = speedGate.paused(SystemClock.uptimeMillis());
        speedGate.feed(metresPerSecond, SystemClock.uptimeMillis());
        if (!before && speedGate.paused(SystemClock.uptimeMillis())) {
            AppLog.info(String.format(java.util.Locale.ROOT, "ar vision pauses: moving at %.1f km/h", metresPerSecond * 3.6));
            updateArMode();
        }
    }

    private void enterAr() {
        if (capturing) {
            mainHandler.postDelayed(this::updateArMode, SPEED_CHECK_MS);
            return;
        }
        arSwitching = true;
        ready = false;
        ArStatus.set(ArStatus.Mode.STARTING, "");
        DrawingBoard.shared.cameraChanged("ar");
        LiveCamera old = live;
        live = null;
        Runnable startAr = () -> {
            if (!arSwitching) {
                return;
            }
            arSwitching = false;
            if (current != this) {
                return;
            }
            if (!arWanted()) {
                openLiveWhenArIsClosed(SystemClock.uptimeMillis() + AR_CLOSING_GIVE_UP_MS);
                return;
            }
            AppLog.info("camera hands over to AR vision");
            ar = startArVision();
            ready = true;
            announceChange();
        };
        if (old == null) {
            startAr.run();
            return;
        }
        mainHandler.postDelayed(startAr, SWITCH_CLOSE_WAIT_MS);
        old.close(() -> {
            mainHandler.removeCallbacks(startAr);
            startAr.run();
        });
        announceChange();
    }

    private ArVision startArVision() {
        ArVision[] self = new ArVision[1];
        self[0] = ArVision.start(this, new ArVision.Listener() {
            @Override
            public void preview(PreviewFrame frame) {
                showPreview(frame);
            }

            @Override
            public void viewChanged() {
                mainHandler.post(() -> {
                    VisionMode.shared.arFrame();
                    NpcStage.shared.arChanged();
                });
            }

            @Override
            public void speed(double metresPerSecond) {
                mainHandler.post(() -> speedSample(metresPerSecond));
            }

            @Override
            public void stateChanged() {
                mainHandler.post(() -> {
                    announceChange();
                    VisionMode.shared.arChanged();
                    NpcStage.shared.arChanged();
                });
            }

            @Override
            public void ended(String reason, boolean failed) {
                mainHandler.post(() -> arEnded(self[0], reason, failed));
            }
        });
        return self[0];
    }

    private void leaveAr(String reason) {
        ArVision old = ar;
        ar = null;
        ready = false;
        arSwitching = true;
        AppLog.info("camera leaves AR vision: " + reason);
        old.stop(reason);
    }

    private void arEnded(ArVision ended, String reason, boolean failed) {
        NpcStage.shared.arEnded();
        Consumer<String> waiting = photoWaitingForArPause;
        if (waiting != null) {
            photoWaitingForArPause = null;
            afterFailure("AR ended before the full photo", waiting);
        }
        if (failed) {
            arRefused = true;
            arRefusedReason = reason;
        }
        if (ar == ended) {
            ar = null;
            ready = false;
        } else if (ar != null) {
            return;
        }
        arSwitching = false;
        if (current != this) {
            return;
        }
        DrawingBoard.shared.cameraChanged("ar");
        showIdleArState(arAsked());
        VisionMode.shared.arChanged();
        if (arWanted()) {
            enterAr();
        } else if (live == null) {
            openLiveWhenArIsClosed(SystemClock.uptimeMillis() + AR_CLOSING_GIVE_UP_MS);
        }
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
        DisplayTurn.unwatch();
        mainHandler.removeCallbacks(speedCheck);
        if (speedWatch != null) {
            speedWatch.stop();
        }
        ArVision closing = ar;
        ar = null;
        arSwitching = false;
        if (closing != null) {
            closing.stop("the camera service is stopping");
        }
        ArStatus.set(ArStatus.Mode.OFF, "");
        ready = false;
        floatingView = false;
        pageView = false;
        if (live != null) {
            live.close();
        }
        HeldPhoto.discard();
        pinchZoom = PaneZoom.MIN;
        NpcStage.shared.clear("the camera turned off");
        announceChange();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    void takeNewPhoto(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        capture(CameraSource.PHOTO, true, onPhoto, onFailure);
    }

    void takePicture(CameraSource source, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        capture(source, false, onPhoto, onFailure);
    }

    // While AR runs an interval picture is ARCore's own CPU image; the camera button pauses AR for a full photo.
    private void capture(CameraSource source, boolean fullPhoto, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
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
            ArVision vision = ar;
            if (vision != null) {
                if (fullPhoto) {
                    fullPhotoDuringAr(vision, onPhoto, onFailure);
                } else {
                    AppLog.info("delegate to AR vision: take an AR frame");
                    vision.takeFrame(photo -> afterCapture(photo, onPhoto), reason -> afterFailure(reason, onFailure), ArVision.FRAME_GIVE_UP_MS);
                }
                return;
            }
            AppLog.info("delegate to camera: take a " + (source == CameraSource.PREVIEW ? "preview frame" : "photo"));
            if (source == CameraSource.PREVIEW) {
                live.takePreviewFrame(photo -> afterCapture(photo, onPhoto), reason -> afterFailure(reason, onFailure));
            } else {
                live.takePhoto(photo -> afterCapture(photo, onPhoto), reason -> afterFailure(reason, onFailure));
            }
        });
    }

    private void fullPhotoDuringAr(ArVision vision, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        AppLog.info("delegate to camera: pause AR for a full photo");
        photoWaitingForArPause = onFailure;
        vision.pauseCamera(capture -> {
            if (photoWaitingForArPause != onFailure) {
                return;
            }
            photoWaitingForArPause = null;
            mainHandler.postDelayed(() -> photoWhileArPaused(vision, capture, onPhoto, onFailure), CAMERA_HANDOVER_MS);
        }, reason -> {
            photoWaitingForArPause = null;
            afterFailure(reason, onFailure);
        });
    }

    private void photoWhileArPaused(ArVision vision, ArCapture capture, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        boolean[] resumed = new boolean[1];
        Runnable resume = () -> {
            if (!resumed[0]) {
                resumed[0] = true;
                vision.resumeCamera();
            }
        };
        if (ar != vision || current != this) {
            resume.run();
            afterFailure("AR stopped during the photo", onFailure);
            return;
        }
        LiveCamera still = new LiveCamera(this, CameraLens.WIDE, this::showPreview, reason -> AppLog.info("full photo camera lost: " + reason));
        stillDuringAr = still;
        Runnable released = () -> {
            if (stillDuringAr == still) {
                stillDuringAr = null;
            }
            resume.run();
        };
        mainHandler.postDelayed(released, PHOTO_RESUME_GIVE_UP_MS);
        still.open(() -> still.takePhoto(photo -> {
            photo.attachAr(capture == null ? null : capture.withTurn(photo.rotationDegrees()));
            still.close(() -> mainHandler.post(released));
            afterCapture(photo, onPhoto);
        }, reason -> {
            still.close(() -> mainHandler.post(released));
            arFrameInstead(vision, reason, onPhoto, onFailure);
        }), reason -> {
            mainHandler.postDelayed(released, CAMERA_HANDOVER_MS);
            arFrameInstead(vision, reason, onPhoto, onFailure);
        });
    }

    // The full photo failed: the picture comes from AR's own CPU image once it runs again.
    private void arFrameInstead(ArVision vision, String reason, Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        AppLog.info("full photo during AR failed (" + reason + "), an AR frame is used instead");
        if (ar != vision) {
            afterFailure(reason + "; AR ended", onFailure);
            return;
        }
        vision.takeFrame(photo -> afterCapture(photo, onPhoto), why -> afterFailure(reason + "; " + why, onFailure), ArVision.FRAME_AFTER_PHOTO_GIVE_UP_MS);
    }

    static String frameSize() {
        CameraService service = current;
        ArView view = arView();
        if (view != null) {
            return view.model.width + "x" + view.model.height;
        }
        LiveCamera camera = service == null ? null : service.live;
        return camera == null ? "" : camera.frameSizeText();
    }

    // How the camera looks now, for the vision overlay: null while it is not running or no picture was shown yet.
    static CameraView view() {
        CameraService service = current;
        ArView ar = arView();
        if (ar != null && service.shownWidth != 0) {
            return new CameraView(arFov(ar), ar.deviceTurn, service.shownWidth, service.shownHeight);
        }
        LiveCamera camera = service == null ? null : service.live;
        if (camera == null || !service.ready || service.shownWidth == 0) {
            return null;
        }
        CameraFov fov = camera.fov();
        return new CameraView(fov == null ? CameraFov.assumed(lens) : fov, camera.deviceTurn(), service.shownWidth, service.shownHeight);
    }

    private static CameraFov arFov(ArView view) {
        return CameraFov.fromCamera(view.model.fx * view.model.width, view.model.width, view.model.height, 1, CameraLens.WIDE);
    }

    static CameraFov currentFov() {
        ArView ar = arView();
        if (ar != null) {
            return arFov(ar);
        }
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

    // Tap-focus belongs to Camera2: none while AR owns the camera.
    boolean focusOn(FocusSpot spot) {
        LiveCamera camera = live;
        return ar == null && !arSwitching && ready && camera != null && camera.focusOn(spot);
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
            if (ar != null || arSwitching) {
                AppLog.info("camera lens switch refused: AR vision runs on the main lens");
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
        if (page && !on && pageView) {
            NpcStage.shared.clear("the camera pane closed");
        }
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
        shownWidth = frame.width;
        shownHeight = frame.height;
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
