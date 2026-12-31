package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.Image;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;

import com.google.ar.core.Anchor;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Camera;
import com.google.ar.core.CameraConfig;
import com.google.ar.core.CameraConfigFilter;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Config;
import com.google.ar.core.LightEstimate;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.DepthPoint;
import com.google.ar.core.Frame;
import com.google.ar.core.HitResult;
import com.google.ar.core.Plane;
import com.google.ar.core.Point;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.Trackable;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

// AR vision: an ARCore session on its own GL thread inside CameraService, in place of LiveCamera while Scan frame
// runs with the AR switch on or a figure wants AR. Its GL context draws ARCore's camera texture and the figures into
// the panes' ArScreens (ArGlRenderer); without GL it feeds the panes from ARCore's CPU image instead. It hands out
// interval pictures with their pose, camera model and depth, holds the anchors of known objects and figures and
// publishes where they are. Every ARCore call happens on its thread; other threads only queue tasks and read the
// published view.
final class ArVision implements Runnable {

    interface Listener {
        void preview(PreviewFrame frame);

        void viewChanged();

        void speed(double metresPerSecond);

        void stateChanged();

        void ended(String reason, boolean failed);
    }

    private interface Task {
        void run(Session session, Frame frame) throws Exception;
    }

    // Runs on the AR thread: where the figure's feet went in the world, where the camera was, and how it was found.
    interface NpcPlaced {
        void placed(float[] feet, float[] camera, String source);
    }

    static final long PREVIEW_EVERY_MS = 66;
    static final long HEAP_LOG_EVERY_MS = 10_000;
    static final long SPEED_EVERY_MS = 1000;
    static final long FRAME_GIVE_UP_MS = 2000;
    static final long FRAME_AFTER_PHOTO_GIVE_UP_MS = 4000;
    private static final long ORIENTATION_EVERY_MS = 3000;
    private static final int RESUME_ATTEMPTS = 10;
    private static final long RESUME_RETRY_MS = 300;
    private static final long AVAILABILITY_WAIT_MS = 3000;
    private static final long AVAILABILITY_POLL_MS = 200;
    private static final long PAUSED_SLEEP_MS = 20;
    private static final int DISPLAY_WIDTH = 480;
    private static final int DISPLAY_HEIGHT = 640;
    private static final int PREVIEW_JPEG_QUALITY = 60;
    private static final int FRAME_JPEG_QUALITY = 95;
    private static final int DEFAULT_SENSOR_ORIENTATION = 90;
    private static final int NO_GEOMETRY = -1;
    private static final float BYTES_PER_MB = 1024f * 1024f;
    private static final int MAX_TEXTURE_WIDTH = 1920;
    private static final float[] IMAGE_CORNERS = {0, 0, 1, 0, 0, 1, 1, 1};
    private static final long OCCLUSION_PROBE_EVERY_MS = 1000;

    private static final class Held {
        final Anchor anchor;
        final float[] local;

        Held(Anchor anchor, float[] local) {
            this.anchor = anchor;
            this.local = local;
        }
    }

    private static final class FrameRequest {
        final Consumer<CapturedPhoto> onPhoto;
        final Consumer<String> onFailure;
        final long giveUpAtMs;

        FrameRequest(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure, long giveUpAtMs) {
            this.onPhoto = onPhoto;
            this.onFailure = onFailure;
            this.giveUpAtMs = giveUpAtMs;
        }
    }

    private static volatile ArVision running;

    private final Context context;
    private final Listener listener;
    private final Thread thread;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ConcurrentLinkedQueue<Task> tasks = new ConcurrentLinkedQueue<>();
    private final Map<Long, Held> anchors = new HashMap<>();
    private final Map<Long, Anchor> npcAnchors = new HashMap<>();
    private final ExecutorService pictures = Executors.newSingleThreadExecutor();
    private final AtomicBoolean previewBusy = new AtomicBoolean();
    private final Runnable readOrientation = this::readOrientation;
    private volatile boolean wanted = true;
    private volatile String stopReason = "stopped";
    private volatile boolean failed;
    private volatile boolean cameraPaused;
    private volatile ArView latestView;
    private volatile int deviceTurn;
    private volatile FrameRequest pendingFrame;
    private int sensorOrientation = DEFAULT_SENSOR_ORIENTATION;
    private int geometryDegrees = NO_GEOMETRY;
    private boolean everTracked;
    private ArStatus.Mode shownMode;
    private String shownReason = "";
    private long lastPreviewAtMs;
    private long nextHeapLogAtMs;
    private long speedFromMs;
    private float[] speedFrom;
    private ArGlRenderer renderer;
    // Steps the placed animated figures once per frame (AR thread).
    private final ArNpcMotion npcMotion = new ArNpcMotion();
    private volatile boolean gpu;
    private int imageWidth = DISPLAY_HEIGHT;
    private int imageHeight = DISPLAY_WIDTH;
    private int textureWidth = DISPLAY_HEIGHT;
    private int textureHeight = DISPLAY_WIDTH;
    private boolean geometryNew;
    private int shownTurn = -1;
    private float[] window;
    private long outlinedShown = -1;
    private volatile boolean occlusionWanted;
    private volatile boolean steadyWanted;
    private final ArSteady steadyFilter = new ArSteady();
    private float[] steadyNow;
    private double[] steadyRoom = {0, 0};
    private volatile boolean steadying;
    private volatile boolean occluding;
    private boolean depthLogged;
    private boolean depthFailureLogged;
    private ArDepthCrop depthCrop = ArDepthCrop.WHOLE;
    private long nextProbeAtMs;

    private ArVision(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.thread = new Thread(this, "ar-vision");
        this.occlusionWanted = ArDrawSettings.occlusionOn(context);
        this.steadyWanted = ArDrawSettings.steadyOn(context);
    }

    static ArVision start(Context context, Listener listener) {
        ArVision vision = new ArVision(context, listener);
        running = vision;
        ArStatus.set(ArStatus.Mode.STARTING, "");
        ArStatus.anchors(0);
        AppLog.info("ar vision starting");
        vision.mainHandler.post(vision.readOrientation);
        vision.thread.start();
        return vision;
    }

    static boolean active() {
        ArVision vision = running;
        return vision != null && vision.thread.isAlive();
    }

    // Asks the thread to end; never waits. Listener.ended runs once the session, anchors and GL are released.
    void stop(String reason) {
        if (wanted) {
            stopReason = reason;
            wanted = false;
        }
    }

    boolean alive() {
        return thread.isAlive();
    }

    ArView latestView() {
        return latestView;
    }

    boolean drawsWithGl() {
        return gpu;
    }

    int deviceTurn() {
        return deviceTurn;
    }

    void takeFrame(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure, long giveUpMs) {
        if (pendingFrame != null) {
            onFailure.accept("an AR frame is already being taken");
            return;
        }
        FrameRequest request = new FrameRequest(onPhoto, onFailure, SystemClock.elapsedRealtime() + giveUpMs);
        pendingFrame = request;
        if (!wanted && pendingFrame == request) {
            pendingFrame = null;
            onFailure.accept("AR ended");
        }
    }

    // The latest frame's capture, then ARCore lets go of the camera; whenPaused gets the capture (null when not
    // tracking) on the main thread.
    void pauseCamera(Consumer<ArCapture> whenPaused, Consumer<String> onFailure) {
        tasks.add((session, frame) -> {
            ArCapture capture = frame == null || frame.getCamera().getTrackingState() != TrackingState.TRACKING ? null : capture(frame, frame.getCamera());
            try {
                session.pause();
            } catch (RuntimeException problem) {
                mainHandler.post(() -> onFailure.accept("AR did not pause: " + problem.getClass().getSimpleName()));
                return;
            }
            cameraPaused = true;
            showState(ArStatus.Mode.PAUSED, "full photo");
            AppLog.info("ar vision paused for a full photo");
            mainHandler.post(() -> whenPaused.accept(capture));
        });
    }

    void resumeCamera() {
        resumeCamera(1);
    }

    // Camera2 may still hold the camera for a moment after the photo: try again a few times, then end AR so the
    // normal camera comes back instead of a frozen pane.
    private void resumeCamera(int attempt) {
        tasks.add((session, frame) -> {
            if (!cameraPaused) {
                return;
            }
            try {
                session.resume();
            } catch (Exception problem) {
                if (attempt >= RESUME_ATTEMPTS) {
                    fail("AR did not resume after the photo: " + problem.getClass().getSimpleName());
                    wanted = false;
                } else {
                    mainHandler.postDelayed(() -> resumeCamera(attempt + 1), RESUME_RETRY_MS);
                }
                return;
            }
            cameraPaused = false;
            showState(everTracked ? ArStatus.Mode.LOST : ArStatus.Mode.STARTING, "");
            AppLog.info("ar vision resumed after the full photo (attempt " + attempt + ")");
        });
    }

    // The object's anchor at the centre of the three world points; a new anchor for the same object replaces the old.
    void anchor(long objectId, float[] points) {
        tasks.add((session, frame) -> {
            Held old = anchors.remove(objectId);
            if (old != null) {
                old.anchor.detach();
            }
            Anchor anchor = session.createAnchor(Pose.makeTranslation(points[0], points[1], points[2]));
            float[] local = new float[9];
            for (int i = 0; i < 9; i++) {
                local[i] = points[i] - points[i % 3];
            }
            anchors.put(objectId, new Held(anchor, local));
            ArStatus.anchors(anchors.size());
        });
    }

    void keepOnly(Set<Long> objectIds) {
        tasks.add((session, frame) -> {
            Iterator<Map.Entry<Long, Held>> each = anchors.entrySet().iterator();
            while (each.hasNext()) {
                Map.Entry<Long, Held> entry = each.next();
                if (!objectIds.contains(entry.getKey())) {
                    entry.getValue().anchor.detach();
                    each.remove();
                }
            }
            ArStatus.anchors(anchors.size());
        });
    }

    void detachAll(String reason) {
        tasks.add((session, frame) -> detachAnchors(reason));
    }

    // An NPC's feet at a point of the CPU image (sensor shares): ARCore's hit test there first (a depth point, feature
    // point or plane), else the depth image around that pixel, else 2 m along the ray. A new place for the same NPC
    // replaces its anchor.
    void placeNpc(long npcId, double sensorX, double sensorY, NpcPlaced onPlaced, Consumer<String> onFailure) {
        tasks.add((session, frame) -> {
            if (frame == null) {
                onFailure.accept("AR is paused");
                return;
            }
            Camera camera = frame.getCamera();
            if (camera.getTrackingState() != TrackingState.TRACKING) {
                onFailure.accept("AR is not tracking yet, move the phone slowly");
                return;
            }
            float[] pose = new float[16];
            camera.getPose().toMatrix(pose, 0);
            ArCameraModel model = model(camera);
            String source = "hit";
            float[] feet = hitTest(frame, sensorX, sensorY);
            if (feet == null) {
                source = "depth";
                double depth = depthAt(frame, sensorX, sensorY);
                if (depth <= 0) {
                    source = "approx";
                    depth = ArMath.depthAlongRay(sensorX, sensorY, ArPlacement.FALLBACK_DISTANCE_M, model);
                }
                feet = ArMath.unproject(sensorX, sensorY, depth, model, pose);
            }
            Anchor anchor = session.createAnchor(Pose.makeTranslation(feet[0], feet[1], feet[2]));
            Anchor old = npcAnchors.put(npcId, anchor);
            if (old != null) {
                old.detach();
            }
            onPlaced.placed(feet, ArMath.translation(pose), source);
        });
    }

    // A figure's anchor made again at the same world point (a dropped move); fails when AR no longer tracks.
    void restoreNpc(long npcId, float[] feet, Runnable onRestored, Consumer<String> onFailure) {
        tasks.add((session, frame) -> {
            if (frame == null || frame.getCamera().getTrackingState() != TrackingState.TRACKING) {
                onFailure.accept("AR is not tracking");
                return;
            }
            Anchor anchor = session.createAnchor(Pose.makeTranslation(feet[0], feet[1], feet[2]));
            Anchor old = npcAnchors.put(npcId, anchor);
            if (old != null) {
                old.detach();
            }
            onRestored.run();
        });
    }

    void removeNpc(long npcId) {
        tasks.add((session, frame) -> {
            Anchor anchor = npcAnchors.remove(npcId);
            if (anchor != null) {
                anchor.detach();
            }
        });
    }

    void removeAllNpcs(String reason) {
        tasks.add((session, frame) -> detachNpcs(reason));
    }

    private static float[] hitTest(Frame frame, double sensorX, double sensorY) {
        float[] viewPoint = new float[2];
        try {
            frame.transformCoordinates2d(Coordinates2d.IMAGE_NORMALIZED, new float[] {(float) sensorX, (float) sensorY}, Coordinates2d.VIEW, viewPoint);
            for (HitResult hit : frame.hitTest(viewPoint[0], viewPoint[1])) {
                Trackable trackable = hit.getTrackable();
                boolean onPlane = trackable instanceof Plane && ((Plane) trackable).isPoseInPolygon(hit.getHitPose());
                if (trackable instanceof DepthPoint || trackable instanceof Point || onPlane) {
                    return hit.getHitPose().getTranslation();
                }
            }
        } catch (RuntimeException problem) {
            AppLog.info("npc hit test failed: " + problem.getClass().getSimpleName());
        }
        return null;
    }

    private static double depthAt(Frame frame, double sensorX, double sensorY) {
        try (Image image = frame.acquireDepthImage16Bits()) {
            return depthCropOf(frame).medianM(depthCopy(image), image.getWidth(), image.getHeight(), sensorX, sensorY, ArPlacement.DEPTH_WINDOW);
        } catch (NotYetAvailableException | RuntimeException e) {
            return 0;
        }
    }

    @Override
    public void run() {
        OffscreenGl gl = null;
        Session session = null;
        try {
            ArCoreApk.Availability availability = availability();
            if (availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
                fail("ARCore is not ready (" + availability + ")");
                return;
            }
            gl = OffscreenGl.create(ArDrawSettings.gpuOn(context) && NpcMeshSettings.live);
            int texture = gl.externalTexture();
            renderer = ArDrawSettings.gpuOn(context) ? startRenderer(gl, texture) : null;
            if (renderer == null && !ArDrawSettings.gpuOn(context)) {
                AppLog.info("ar drawing by the processor (Settings), CPU picture path");
            }
            session = new Session(context);
            logCameraConfigs(session);
            chooseCameraConfig(session, renderer != null);
            Config config = new Config(session);
            config.setFocusMode(Config.FocusMode.AUTO);
            config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
            config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
            String depth = "off";
            if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
                depth = "AUTOMATIC";
            }
            config.setLightEstimationMode(Config.LightEstimationMode.AMBIENT_INTENSITY);
            session.configure(config);
            session.setCameraTextureName(texture);
            sensorOrientation = sensorOrientationOf(session);
            Size image = session.getCameraConfig().getImageSize();
            imageWidth = image.getWidth();
            imageHeight = image.getHeight();
            Size textureSize = session.getCameraConfig().getTextureSize();
            textureWidth = textureSize.getWidth();
            textureHeight = textureSize.getHeight();
            gpu = renderer != null;
            followDisplay(session);
            AppLog.info("ar vision session configured: GLES " + gl.version() + ", depth " + depth + ", planes DISABLED, sensor " + sensorOrientation
                + ", image " + image + ", texture " + session.getCameraConfig().getTextureSize() + ", preview " + (gpu ? "GL" : "CPU"));
            AppLog.debug("ar camera config " + describe(session.getCameraConfig()));
            session.resume();
            showState(ArStatus.Mode.STARTING, "");
            loop(session);
        } catch (Throwable problem) {
            fail(problem.getClass().getSimpleName() + ": " + problem.getMessage());
        } finally {
            close(session, gl);
        }
    }

    private void loop(Session session) throws Exception {
        ArPace pace = new ArPace();
        nextHeapLogAtMs = SystemClock.elapsedRealtime() + HEAP_LOG_EVERY_MS;
        ArMeter.start();
        while (wanted) {
            long now = SystemClock.elapsedRealtime();
            if (now >= nextHeapLogAtMs) {
                logHeap();
                nextHeapLogAtMs = now + HEAP_LOG_EVERY_MS;
            }
            if (cameraPaused) {
                runTasks(session, null);
                giveUpFrameIfLate(now);
                Thread.sleep(PAUSED_SLEEP_MS);
                continue;
            }
            followDisplay(session);
            long updateFrom = System.nanoTime();
            Frame frame = session.update();
            ArMeter.update.add(System.nanoTime() - updateFrom);
            boolean fresh = pace.fresh(frame.getTimestamp(), System.nanoTime());
            if (fresh) {
                ArMeter.frameNew();
                Camera camera = frame.getCamera();
                boolean tracking = camera.getTrackingState() == TrackingState.TRACKING;
                trackingChanged(camera, tracking);
                if (tracking) {
                    measureSpeed(camera, now);
                }
                serveFrame(frame, camera, tracking);
                readLight(frame);
                if (gpu) {
                    drawGpu(frame, camera, tracking);
                }
                if (now - lastPreviewAtMs >= PREVIEW_EVERY_MS && previewBusy.compareAndSet(false, true)) {
                    lastPreviewAtMs = now;
                    if (gpu) {
                        publishGpu(camera, tracking);
                    } else {
                        publish(frame, camera, tracking);
                    }
                }
            } else if (renderer != null) {
                renderer.sweep();
            }
            runTasks(session, frame);
            giveUpFrameIfLate(now);
            Thread.sleep(pace.sleepMs(System.nanoTime()));
        }
    }

    // The room's light for the figures, while the light switch is on: ARCore's ambient estimate as a brightness and
    // tint (NpcGround.lightFactors); the last valid one stays while ARCore has none.
    private void readLight(Frame frame) {
        if (!NpcGroundSettings.light) {
            return;
        }
        LightEstimate estimate = frame.getLightEstimate();
        if (estimate.getState() != LightEstimate.State.VALID) {
            return;
        }
        float[] correction = new float[4];
        estimate.getColorCorrection(correction, 0);
        float intensity = estimate.getPixelIntensity();
        if (Float.isNaN(NpcGroundSettings.lightIntensity)) {
            AppLog.info(String.format(java.util.Locale.ROOT, "npc ground light=on intensity=%.2f (first estimate)", intensity));
        }
        NpcGroundSettings.lightIntensity = intensity;
        NpcGroundSettings.lightFactors = NpcGround.lightFactors(intensity, correction);
    }

    private void runTasks(Session session, Frame frame) {
        for (Task task = tasks.poll(); task != null; task = tasks.poll()) {
            try {
                task.run(session, frame);
            } catch (Exception problem) {
                AppLog.info("ar vision task failed: " + problem.getClass().getSimpleName() + ": " + problem.getMessage());
            }
        }
    }

    private void trackingChanged(Camera camera, boolean tracking) {
        if (tracking) {
            if (!everTracked) {
                AppLog.info("ar vision first TRACKING");
            }
            everTracked = true;
            showState(ArStatus.Mode.TRACKING, "");
        } else if (everTracked) {
            showState(ArStatus.Mode.LOST, ArStatus.lostReason(camera.getTrackingFailureReason().name()));
        } else {
            showState(ArStatus.Mode.STARTING, "");
        }
    }

    private void showState(ArStatus.Mode mode, String reason) {
        if (mode == shownMode && reason.equals(shownReason)) {
            return;
        }
        shownMode = mode;
        shownReason = reason;
        ArStatus.set(mode, reason);
        AppLog.info("ar vision state " + mode.code + (reason.isEmpty() ? "" : " (" + reason + ")"));
        listener.stateChanged();
    }

    private void measureSpeed(Camera camera, long now) {
        float[] position = camera.getPose().getTranslation();
        if (speedFrom == null) {
            speedFrom = position;
            speedFromMs = now;
            return;
        }
        long elapsed = now - speedFromMs;
        if (elapsed < SPEED_EVERY_MS) {
            return;
        }
        double dx = position[0] - speedFrom[0];
        double dy = position[1] - speedFrom[1];
        double dz = position[2] - speedFrom[2];
        speedFrom = position;
        speedFromMs = now;
        listener.speed(Math.sqrt(dx * dx + dy * dy + dz * dz) * 1000.0 / elapsed);
    }

    // An interval picture from the CPU image, with what is needed to anchor its boxes later.
    private void serveFrame(Frame frame, Camera camera, boolean tracking) {
        FrameRequest request = pendingFrame;
        if (request == null) {
            return;
        }
        byte[] nv21;
        int width;
        int height;
        try (Image image = frame.acquireCameraImage()) {
            width = image.getWidth();
            height = image.getHeight();
            nv21 = LiveCamera.nv21(image);
        } catch (NotYetAvailableException e) {
            return;
        }
        pendingFrame = null;
        int turn = uprightTurn();
        int device = deviceTurn;
        ArCapture capture = tracking ? capture(frame, camera) : null;
        long takenAt = SystemClock.elapsedRealtime();
        pictures.execute(() -> {
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                new YuvImage(nv21, ImageFormat.NV21, width, height, null).compressToJpeg(new Rect(0, 0, width, height), FRAME_JPEG_QUALITY, out);
                CapturedPhoto photo = new CapturedPhoto(out.toByteArray(), width, height, turn, takenAt, CameraSource.PREVIEW, device);
                photo.attachAr(capture);
                request.onPhoto.accept(photo);
            } catch (RuntimeException | OutOfMemoryError problem) {
                request.onFailure.accept("the AR frame could not be encoded: " + problem.getClass().getSimpleName());
            }
        });
    }

    private void giveUpFrameIfLate(long now) {
        FrameRequest request = pendingFrame;
        if (request != null && now >= request.giveUpAtMs) {
            pendingFrame = null;
            request.onFailure.accept(cameraPaused ? "AR is paused" : "AR gave no frame in time");
        }
    }

    // The preview picture and, with it, the view the overlay projects into, so boxes and picture match.
    private void publish(Frame frame, Camera camera, boolean tracking) {
        long pictureFrom = System.nanoTime();
        byte[] nv21;
        int width;
        int height;
        try (Image image = frame.acquireCameraImage()) {
            width = image.getWidth();
            height = image.getHeight();
            nv21 = LiveCamera.nv21(image);
        } catch (NotYetAvailableException | RuntimeException e) {
            previewBusy.set(false);
            return;
        }
        float[] pose = new float[16];
        camera.getPose().toMatrix(pose, 0);
        ArView view = new ArView(pose, model(camera), DisplayTurn.pictureTurn(sensorOrientation, geometryDegrees),
            DisplayTurn.shownTurn(geometryDegrees), tracking, anchorPoints(), npcPoints(), false);
        long onArThreadNs = System.nanoTime() - pictureFrom;
        pictures.execute(() -> {
            long convertFrom = System.nanoTime();
            try {
                Bitmap upright = uprightBitmap(nv21, width, height, view.turn);
                latestView = view;
                listener.preview(PreviewFrame.ofPicture(upright, view.turn, true));
                listener.viewChanged();
            } catch (RuntimeException | OutOfMemoryError problem) {
                AppLog.info("ar vision preview failed: " + problem.getClass().getSimpleName());
            } finally {
                ArMeter.picture.add(onArThreadNs + System.nanoTime() - convertFrom);
                previewBusy.set(false);
            }
        });
    }

    // The GL path: no CPU image; the panes get the picture's upright size and turn, and the view the overlay uses. Its
    // device turn is the one that gives the shown turn, so the stationary vision placement matches the picture too.
    private void publishGpu(Camera camera, boolean tracking) {
        try {
            if (shownTurn < 0 || window == null) {
                return;
            }
            float[] pose = new float[16];
            camera.getPose().toMatrix(pose, 0);
            ArView view = new ArView(pose, model(camera), shownTurn, DisplayTurn.shownTurn(geometryDegrees), tracking, anchorPoints(), npcPoints(), true);
            int[] size = GlGeometry.uprightSize(imageWidth, imageHeight, shownTurn);
            latestView = view;
            listener.preview(PreviewFrame.drawnByGpu(size[0], size[1], shownTurn, window, steadyNow));
            listener.viewChanged();
        } finally {
            previewBusy.set(false);
        }
    }

    void occlusion(boolean on) {
        occlusionWanted = on;
    }

    boolean occluding() {
        return occluding;
    }

    void steady(boolean on) {
        steadyWanted = on;
    }

    boolean steadying() {
        return steadying;
    }

    // Settings switched the graphics chip off while AR runs: the CPU picture path takes over, as after a GL failure.
    void gpuOffBySetting() {
        tasks.add((session, frame) -> {
            if (gpu) {
                gpuOff("switched off in Settings");
            }
        });
    }

    private ArGlRenderer startRenderer(OffscreenGl gl, int texture) {
        try {
            return ArGlRenderer.create(gl, texture, context.getResources().getDisplayMetrics().density);
        } catch (RuntimeException problem) {
            AppLog.info("ar gpu off, CPU picture path: " + problem.getMessage());
            return null;
        }
    }

    private static boolean cameraConfigsLogged;

    private static void logCameraConfigs(Session session) {
        if (cameraConfigsLogged) {
            return;
        }
        cameraConfigsLogged = true;
        try {
            for (CameraConfig each : session.getSupportedCameraConfigs(new CameraConfigFilter(session))) {
                AppLog.debug("ar camera supported: camera " + each.getCameraId() + " " + describe(each));
            }
        } catch (RuntimeException problem) {
            AppLog.info("ar camera configs not listed: " + problem.getClass().getSimpleName());
        }
    }

    private static String describe(CameraConfig config) {
        Size image = config.getImageSize();
        Size texture = config.getTextureSize();
        return ArCameraChoice.describe(image.getWidth(), image.getHeight(), texture.getWidth(), texture.getHeight(),
            config.getFpsRange().getLower(), config.getFpsRange().getUpper(), config.getDepthSensorUsage().name());
    }

    // Keeps the camera, its depth use and the CPU image size, and takes the config with the best frame rate
    // (ArCameraChoice). For the GL picture the texture must also have the CPU image's shape, since the picture is
    // ARCore's texture and the overlay works on the CPU image. The processor path switches only for a better frame rate.
    private static void chooseCameraConfig(Session session, boolean glPicture) {
        try {
            CameraConfig current = session.getCameraConfig();
            Size image = current.getImageSize();
            CameraConfig best = null;
            for (CameraConfig each : session.getSupportedCameraConfigs(new CameraConfigFilter(session))) {
                Size texture = each.getTextureSize();
                boolean sameShape = (long) texture.getWidth() * image.getHeight() == (long) texture.getHeight() * image.getWidth();
                boolean sameCamera = each.getCameraId().equals(current.getCameraId()) && each.getDepthSensorUsage() == current.getDepthSensorUsage();
                boolean textureFits = !glPicture || (sameShape && texture.getWidth() <= MAX_TEXTURE_WIDTH);
                if (!sameCamera || !each.getImageSize().equals(image) || !textureFits || each.getFpsRange().getUpper() > ArCameraChoice.MAX_FPS) {
                    continue;
                }
                if (best == null || betterConfig(each, best, glPicture)) {
                    best = each;
                }
            }
            if (best == null) {
                AppLog.debug("ar camera: no config fits image " + image + ", keeping " + describe(current));
            } else if (glPicture ? !describe(best).equals(describe(current)) : betterConfig(best, current, false)) {
                session.setCameraConfig(best);
                AppLog.debug("ar camera: chose " + describe(best) + " over " + describe(current));
            }
        } catch (RuntimeException problem) {
            AppLog.info("ar camera: config left as it is: " + problem.getClass().getSimpleName());
        }
    }

    private static boolean betterConfig(CameraConfig candidate, CameraConfig best, boolean widerTexture) {
        return ArCameraChoice.better(candidate.getFpsRange().getLower(), candidate.getFpsRange().getUpper(), candidate.getTextureSize().getWidth(),
            best.getFpsRange().getLower(), best.getFpsRange().getUpper(), best.getTextureSize().getWidth(), widerTexture);
    }

    private void drawGpu(Frame frame, Camera camera, boolean tracking) {
        long from = System.nanoTime();
        try {
            if (geometryNew || frame.hasDisplayGeometryChanged() || window == null) {
                geometryNew = false;
                shownTurn = DisplayTurn.pictureTurn(sensorOrientation, geometryDegrees);
                matchTexture(frame);
            }
            float[] pose = new float[16];
            Pose cameraPose = camera.getPose();
            cameraPose.toMatrix(pose, 0);
            ArCameraModel model = model(camera);
            int[] size = GlGeometry.uprightSize(imageWidth, imageHeight, shownTurn);
            List<ArGlRenderer.Figure> figures = figures(pose, model);
            occlude(frame, figures, size);
            steadyNow = steadyFor(cameraPose, model, tracking, frame.getTimestamp());
            renderer.draw(figures, tracking, size[0], size[1], window, shownTurn, steadyNow, pose, model);
            measureShake(cameraPose, model, tracking, frame.getTimestamp());
            ArMeter.gl.add(System.nanoTime() - from);
            meshesShown();
        } catch (RuntimeException problem) {
            gpuOff(problem.getClass().getSimpleName() + ": " + problem.getMessage());
        }
    }

    // The steady picture for this frame: the crop always while it is on (so the zoom never jumps), the shift from the
    // smoothed orientation only while tracking, within the room every shown pane leaves; null while it is off.
    private float[] steadyFor(Pose pose, ArCameraModel model, boolean tracking, long timestampNs) {
        boolean on = ArDrawSettings.steadies(gpu, steadyWanted);
        if (on != steadying) {
            steadying = on;
            AppLog.info("ar steady " + (on ? "on" : "off"));
        }
        steadyRoom = shownRoom();
        if (!on) {
            steadyFilter.reset();
            return null;
        }
        if (!tracking) {
            steadyFilter.reset();
            return ArSteady.steadyWithin(new double[] {0, 0}, steadyRoom);
        }
        double[] real = {pose.qx(), pose.qy(), pose.qz(), pose.qw()};
        double[] tanRoom = ArSteady.tanRoom(steadyRoom, model, shownTurn);
        double[] smooth = steadyFilter.update(real, timestampNs, tanRoom[0], tanRoom[1]);
        return ArSteady.steadyWithin(ArSteady.shift(real, smooth, model, shownTurn), steadyRoom);
    }

    // The room for the steady shift: the tightest of the panes the GL draws into, as they are sized and zoomed now;
    // MARGIN of the window while none is shown.
    private double[] shownRoom() {
        int[] size = GlGeometry.uprightSize(imageWidth, imageHeight, shownTurn);
        double[] room = null;
        for (ArScreen screen : ArScreen.live) {
            if (screen.drawable()) {
                room = ArSteady.tighter(room, ArSteady.room(screen.width, screen.height, size[0], size[1], window, screen.zoom));
            }
        }
        return room == null ? ArSteady.defaultRoom(window) : room;
    }

    // The shake of this GL frame with and without the steady shift, whether the steady picture is on or off (off: no
    // shift, so both are the same); a frame without tracking starts the measure over.
    private void measureShake(Pose pose, ArCameraModel model, boolean tracking, long timestampNs) {
        if (!tracking) {
            ArMeter.shake.forget();
            return;
        }
        float across = steadyNow == null ? 0 : steadyNow[0];
        float down = steadyNow == null ? 0 : steadyNow[1];
        ArMeter.shake.add(pose.qx(), pose.qy(), pose.qz(), pose.qw(), across, down, steadyRoom[0], steadyRoom[1], model, shownTurn, timestampNs);
    }

    // ARCore's depth image of this frame as the renderer's depth texture, while occlusion is on and a figure shows;
    // without one (switch off, no figure, no depth yet) figures draw whole.
    private void occlude(Frame frame, List<ArGlRenderer.Figure> figures, int[] pictureSize) {
        boolean wanted = ArDrawSettings.occludes(gpu, occlusionWanted) && !figures.isEmpty();
        boolean used = false;
        if (wanted) {
            long from = System.nanoTime();
            try (Image image = frame.acquireDepthImage16Bits()) {
                Image.Plane plane = image.getPlanes()[0];
                if (!depthLogged) {
                    depthLogged = true;
                    AppLog.debug("ar occlusion depth " + image.getWidth() + "x" + image.getHeight() + " row " + plane.getRowStride() + " pixel " + plane.getPixelStride());
                }
                if (plane.getPixelStride() == 2) {
                    renderer.depth(plane.getBuffer(), image.getWidth(), image.getHeight(), plane.getRowStride());
                    used = true;
                    probe(image, figures.get(0), pictureSize);
                }
            } catch (NotYetAvailableException e) {
                used = false;
            } catch (RuntimeException problem) {
                if (!depthFailureLogged) {
                    depthFailureLogged = true;
                    AppLog.info("ar occlusion depth failed: " + problem.getClass().getSimpleName() + ": " + problem.getMessage());
                }
            }
            ArMeter.occl.add(System.nanoTime() - from);
        }
        if (!used) {
            renderer.noDepth();
        }
        if (used != occluding) {
            occluding = used;
            AppLog.info("ar occlusion " + (used ? "on" : "off") + (wanted ? "" : " (" + (occlusionWanted ? "no figure" : "switched off") + ")"));
        }
    }

    // About once a second, the real depth under the first figure against the figure's own depth (debug log): whether a
    // hand or an object in front shows up in ARCore's depth at all.
    private void probe(Image image, ArGlRenderer.Figure figure, int[] pictureSize) {
        long nowMs = System.nanoTime() / 1_000_000;
        if (nowMs < nextProbeAtMs || figure.picture.isRecycled()) {
            return;
        }
        nextProbeAtMs = nowMs + OCCLUSION_PROBE_EVERY_MS;
        PictureFit picture = PictureFit.whole(pictureSize[0], pictureSize[1]);
        float[] sprite = ArGlRenderer.spriteOnSurface(figure.billboard, figure.widthPerHeight(),
            figure.leanDegrees, figure.footShift, picture);
        if (sprite == null) {
            return;
        }
        float[] points = ArOcclusion.depthUv(ArOcclusion.pointsOver(sprite, ArOcclusion.PROBE_GRID), picture, shownTurn, depthCrop);
        float[] centre = ArOcclusion.depthUv(ArOcclusion.pointsOver(sprite, 1), picture, shownTurn, depthCrop);
        String line = ArOcclusion.probeLine(depthCopy(image), image.getWidth(), image.getHeight(), points, centre,
            (figure.feetDepthM + figure.headDepthM) / 2);
        if (line != null) {
            AppLog.debug(line);
        }
    }

    private static ArDepthCrop depthCropOf(Frame frame) {
        float[] imageInTexture = new float[8];
        frame.transformCoordinates2d(Coordinates2d.IMAGE_NORMALIZED, IMAGE_CORNERS, Coordinates2d.TEXTURE_NORMALIZED, imageInTexture);
        return ArDepthCrop.fromImageCornersInTexture(imageInTexture);
    }

    // The overlay, the taps and the figures use the CPU image's picture and camera model; the GPU texture can show a
    // different part of the scene (another shape or field of view). ARCore says where the image's corners lie in the
    // texture; the texture's corners in the image follow from that, and the part both show is the window, drawn from
    // the texture at the texture coordinates ARCore gives for its corners, cut to 0..1. Logged on every change.
    private void matchTexture(Frame frame) {
        float[] imageInTexture = new float[8];
        frame.transformCoordinates2d(Coordinates2d.IMAGE_NORMALIZED, IMAGE_CORNERS, Coordinates2d.TEXTURE_NORMALIZED, imageInTexture);
        float[] textureInImage = GlGeometry.textureCornersInImage(imageInTexture);
        float[] shared = textureInImage == null ? new float[] {0, 0, 1, 1} : GlGeometry.sharedWindow(textureInImage, shownTurn);
        float[] uv = new float[8];
        frame.transformCoordinates2d(Coordinates2d.IMAGE_NORMALIZED, GlGeometry.toSensor(GlGeometry.windowCorners(shared), shownTurn), Coordinates2d.TEXTURE_NORMALIZED, uv);
        float outside = GlGeometry.outsideUnit(uv);
        renderer.cameraUv(uv);
        window = shared;
        depthCrop = ArDepthCrop.fromImageCornersInTexture(imageInTexture);
        renderer.depthCrop(depthCrop);
        AppLog.debug("ar occlusion depth crop " + depthCrop.describe());
        AppLog.debug(String.format(java.util.Locale.ROOT, "ar gpu window turn=%d rotation=%d image %dx%d texture %dx%d window %.3f,%.3f-%.3f,%.3f uv_outside=%.3f",
            shownTurn, geometryDegrees, imageWidth, imageHeight, textureWidth, textureHeight, shared[0], shared[1], shared[2], shared[3], outside));
    }

    // Each placed figure's feet and head in the picture through the CPU image's camera model, as the overlay and the
    // long press see them, farthest first; the movable one, and only that one, outlined. A figure with a live mesh the
    // renderer can draw goes as its mesh (MeshLive.modelMatrix) with its front picture for the outline, shadow and feet
    // trim; an animated one (a rigged GLB's NpcActor) is stepped here (ArNpcMotion) and goes skinned in the same place;
    // any other figure goes with the views nearest the camera's direction.
    private List<ArGlRenderer.Figure> figures(float[] pose, ArCameraModel model) {
        List<ArGlRenderer.Figure> figures = new ArrayList<>(npcAnchors.size());
        float[] cameraAt = ArMath.translation(pose);
        long outlinedId = -1;
        Map<Long, float[]> points = npcPoints();
        Set<FigureMesh> kept = new HashSet<>();
        Set<NpcActor> actors = new HashSet<>();
        long stepNanos = 0;
        for (Long id : NpcMath.farthestFirst(points, cameraAt)) {
            float[] feet = points.get(id);
            FigureMesh mesh = NpcStage.shared.liveMeshFor(id);
            if (mesh != null) {
                kept.add(mesh);
            }
            NpcActor actor = NpcStage.shared.actorFor(id);
            if (actor != null) {
                actors.add(actor);
            }
            // A hidden figure is not drawn nor counted for occlusion; its mesh stays loaded for when it shows again.
            if (NpcStage.shared.hiddenNow(id)) {
                continue;
            }
            boolean animated = actor != null && renderer.drawsSkinned(actor);
            boolean asMesh = !animated && mesh != null && renderer.drawsMesh(mesh);
            NpcFigure.Blend blend = (animated || asMesh) && mesh != null ? NpcFigure.still(mesh.ground) : NpcStage.shared.blendFor(id, feet, cameraAt);
            double heightM = NpcStage.shared.heightFor(id);
            NpcMath.Billboard billboard = heightM <= 0 ? null : NpcMath.billboard(feet, heightM, pose, model, shownTurn);
            if (blend == null || billboard == null) {
                continue;
            }
            boolean outlined = NpcStage.shared.outlined(id);
            if (outlined) {
                outlinedId = id;
            }
            float[] head = {feet[0], (float) (feet[1] + heightM), feet[2]};
            Bitmap picture = blend.first.picture;
            double lean = NpcStage.shared.leanFor(id);
            double feetDepthM = ArOcclusion.cameraDepthM(feet, pose);
            NpcGround.ProjectedShadow shadow = NpcShadow.under(id, picture, feet, heightM, pose, model, shownTurn);
            double[] footShift = NpcFeet.shift(id, picture);
            if (animated || asMesh) {
                double widthPerHeight = NpcStage.Sprite.aspect(picture);
                float[] place = MeshLive.modelMatrix(feet, heightM, MeshLive.yawDegrees(NpcStage.shared.frontAzimuthFor(id)), lean,
                    footShift, widthPerHeight, pose);
                if (animated) {
                    long from = System.nanoTime();
                    npcMotion.step(actor, place, pose, from);
                    float[] world = actor.worlds();
                    stepNanos += System.nanoTime() - from;
                    double reach = ArNpcMath.reach(mesh != null ? mesh.reach : actor.fit.reach);
                    figures.add(new ArGlRenderer.Figure(billboard, blend, outlined, lean, feetDepthM, ArOcclusion.cameraDepthM(head, pose),
                        shadow, footShift, id, actor, place, MeshLive.depthRange(feetDepthM, heightM, reach, footShift, widthPerHeight), world,
                        mesh == null ? null : mesh.textures));
                } else {
                    figures.add(new ArGlRenderer.Figure(billboard, blend, outlined, lean, feetDepthM, ArOcclusion.cameraDepthM(head, pose),
                        shadow, footShift, id, mesh, place, MeshLive.depthRange(feetDepthM, heightM, mesh.reach, footShift, widthPerHeight)));
                }
            } else {
                figures.add(new ArGlRenderer.Figure(billboard, blend, outlined, lean, feetDepthM, ArOcclusion.cameraDepthM(head, pose),
                    shadow, footShift));
            }
        }
        renderer.keepMeshes(kept);
        renderer.keepActors(actors);
        npcMotion.keepOnly(actors);
        if (stepNanos > 0) {
            ArMeter.npcStep.add(stepNanos);
        }
        if (outlinedId != outlinedShown) {
            outlinedShown = outlinedId;
            AppLog.debug("ar gpu outline " + (outlinedId < 0 ? "none" : "id=" + outlinedId));
        }
        return figures;
    }

    // After a GL frame: which figures showed as live meshes (status) and what their draw calls cost (ar mesh line).
    private void meshesShown() {
        Set<Long> drawn = renderer.meshesDrawn();
        Set<Long> skinned = renderer.skinnedDrawn();
        drawn.addAll(skinned);
        if (!skinned.isEmpty()) {
            ArMeter.npcDraw.add(renderer.skinnedNanos());
            ArMeter.npcCount = skinned.size();
        }
        NpcStage.shared.meshesDrawn(drawn);
        if (renderer.meshTriangles() > 0) {
            ArMeter.mesh.add(renderer.meshNanos());
            ArMeter.meshTriangles = renderer.meshTriangles();
        }
        if (renderer.splatCount() > 0) {
            ArMeter.splat.add(renderer.splatNanos());
            ArMeter.splatCount = renderer.splatCount();
        }
    }

    // GL failed while AR runs: the CPU picture path takes over for the rest of this session.
    private void gpuOff(String why) {
        AppLog.info("ar gpu off, CPU picture path: " + why);
        gpu = false;
        NpcStage.shared.meshesDrawn(new HashSet<>());
        occluding = false;
        steadying = false;
        steadyNow = null;
        geometryDegrees = NO_GEOMETRY;
        ArGlRenderer old = renderer;
        renderer = null;
        if (old != null) {
            try {
                old.release();
            } catch (RuntimeException problem) {
                AppLog.info("ar gpu release failed: " + problem.getClass().getSimpleName());
            }
        }
    }

    private Map<Long, float[]> anchorPoints() {
        Map<Long, float[]> points = new HashMap<>();
        for (Map.Entry<Long, Held> entry : anchors.entrySet()) {
            Anchor anchor = entry.getValue().anchor;
            if (anchor.getTrackingState() == TrackingState.STOPPED) {
                continue;
            }
            Pose pose = anchor.getPose();
            float[] local = entry.getValue().local;
            float[] world = new float[9];
            for (int at = 0; at < 9; at += 3) {
                float[] point = pose.transformPoint(new float[] {local[at], local[at + 1], local[at + 2]});
                world[at] = point[0];
                world[at + 1] = point[1];
                world[at + 2] = point[2];
            }
            points.put(entry.getKey(), world);
        }
        return points;
    }

    private Map<Long, float[]> npcPoints() {
        Map<Long, float[]> points = new HashMap<>();
        for (Map.Entry<Long, Anchor> entry : npcAnchors.entrySet()) {
            if (entry.getValue().getTrackingState() != TrackingState.STOPPED) {
                points.put(entry.getKey(), entry.getValue().getPose().getTranslation());
            }
        }
        return points;
    }

    private ArCapture capture(Frame frame, Camera camera) {
        float[] pose = new float[16];
        camera.getPose().toMatrix(pose, 0);
        short[] depth = null;
        int depthWidth = 0;
        int depthHeight = 0;
        try (Image image = frame.acquireDepthImage16Bits()) {
            depthWidth = image.getWidth();
            depthHeight = image.getHeight();
            depth = depthCopy(image);
        } catch (NotYetAvailableException | RuntimeException e) {
            depth = null;
        }
        return new ArCapture(pose, model(camera), uprightTurn(), depth, depthWidth, depthHeight, depthCropOf(frame));
    }

    private static ArCameraModel model(Camera camera) {
        CameraIntrinsics intrinsics = camera.getImageIntrinsics();
        float[] focal = intrinsics.getFocalLength();
        float[] principal = intrinsics.getPrincipalPoint();
        int[] size = intrinsics.getImageDimensions();
        return ArCameraModel.fromPixels(focal[0], focal[1], principal[0], principal[1], size[0], size[1]);
    }

    private static short[] depthCopy(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer().order(ByteOrder.nativeOrder());
        int width = image.getWidth();
        int height = image.getHeight();
        short[] copy = new short[width * height];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                copy[row * width + column] = buffer.getShort(row * plane.getRowStride() + column * plane.getPixelStride());
            }
        }
        return copy;
    }

    private static Bitmap uprightBitmap(byte[] nv21, int width, int height, int turn) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new YuvImage(nv21, ImageFormat.NV21, width, height, null).compressToJpeg(new Rect(0, 0, width, height), PREVIEW_JPEG_QUALITY, out);
        byte[] jpeg = out.toByteArray();
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (turn == 0) {
            return decoded;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(turn);
        return Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
    }

    // ARCore's view follows the display's rotation (DisplayTurn, the one turn for the picture, GL and the overlay). On
    // the CPU path it is sized like the camera image turned that way, so its view is the whole picture; with GL like
    // the GPU texture turned that way, so it holds the whole texture and every tap on the shown window maps inside it
    // for the hit test.
    private void followDisplay(Session session) {
        int degrees = DisplayTurn.degrees();
        if (degrees == geometryDegrees) {
            return;
        }
        int[] size = gpu
            ? GlGeometry.uprightSize(textureWidth, textureHeight, DisplayTurn.pictureTurn(sensorOrientation, degrees))
            : DisplayTurn.viewSize(degrees, DISPLAY_WIDTH, DISPLAY_HEIGHT);
        session.setDisplayGeometry(degrees / 90, size[0], size[1]);
        geometryDegrees = degrees;
        geometryNew = true;
        AppLog.debug("ar display geometry rotation " + degrees + " size " + size[0] + "x" + size[1]);
    }

    private int uprightTurn() {
        return (sensorOrientation + deviceTurn + 360) % 360;
    }

    private int sensorOrientationOf(Session session) {
        try {
            String id = session.getCameraConfig().getCameraId();
            Integer orientation = context.getSystemService(CameraManager.class).getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION);
            return orientation == null ? DEFAULT_SENSOR_ORIENTATION : orientation;
        } catch (Exception problem) {
            AppLog.info("ar vision sensor orientation unknown, assuming " + DEFAULT_SENSOR_ORIENTATION + ": " + problem.getClass().getSimpleName());
            return DEFAULT_SENSOR_ORIENTATION;
        }
    }

    private void readOrientation() {
        if (!wanted) {
            return;
        }
        DeviceOrientation.readOnce(context, mainHandler, degrees -> {
            deviceTurn = degrees;
            if (wanted) {
                mainHandler.postDelayed(readOrientation, ORIENTATION_EVERY_MS);
            }
        });
    }

    private ArCoreApk.Availability availability() throws InterruptedException {
        ArCoreApk.Availability availability = ArCoreApk.getInstance().checkAvailability(context);
        long giveUpAt = SystemClock.elapsedRealtime() + AVAILABILITY_WAIT_MS;
        while (availability.isTransient() && SystemClock.elapsedRealtime() < giveUpAt) {
            Thread.sleep(AVAILABILITY_POLL_MS);
            availability = ArCoreApk.getInstance().checkAvailability(context);
        }
        return availability;
    }

    private void logHeap() {
        AppLog.debug(String.format(java.util.Locale.ROOT, "ar heap MB native=%.1f java=%.1f anchors=%d state=%s",
            Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB,
            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / BYTES_PER_MB,
            anchors.size(), ArStatus.mode().code));
        AppLog.debug(ArMeter.line());
        String meshLine = ArMeter.meshLine();
        if (meshLine != null) {
            AppLog.debug(meshLine);
        }
        String splatLine = ArMeter.splatLine();
        if (splatLine != null) {
            AppLog.debug(splatLine);
        }
        String npcLine = ArMeter.npcLine();
        if (npcLine != null) {
            // Also without debug logging: the frame cost of an animated figure is what the phone budget is checked by.
            AppLog.info(npcLine);
        }
        String steadyLine = ArMeter.steadyLine();
        if (steadyLine != null) {
            AppLog.debug(steadyLine);
        }
    }

    private void detachAnchors(String reason) {
        int count = anchors.size();
        for (Held held : anchors.values()) {
            try {
                held.anchor.detach();
            } catch (RuntimeException problem) {
                AppLog.info("ar vision anchor detach failed: " + problem.getClass().getSimpleName());
            }
        }
        anchors.clear();
        ArStatus.anchors(0);
        if (count > 0) {
            AppLog.info("ar vision anchors detached: " + count + " (" + reason + ")");
        }
    }

    private void detachNpcs(String reason) {
        int count = npcAnchors.size();
        for (Anchor anchor : npcAnchors.values()) {
            try {
                anchor.detach();
            } catch (RuntimeException problem) {
                AppLog.info("npc anchor detach failed: " + problem.getClass().getSimpleName());
            }
        }
        npcAnchors.clear();
        if (count > 0) {
            AppLog.info("npc anchors detached: " + count + " (" + reason + ")");
        }
    }

    private void fail(String why) {
        AppLog.info("ar vision error: " + why);
        stopReason = why;
        failed = true;
    }

    private void close(Session session, OffscreenGl gl) {
        wanted = false;
        tasks.clear();
        detachAnchors("AR ended");
        detachNpcs("AR ended");
        FrameRequest request = pendingFrame;
        pendingFrame = null;
        if (request != null) {
            request.onFailure.accept("AR ended");
        }
        if (session != null) {
            try {
                session.pause();
            } catch (Throwable problem) {
                AppLog.info("ar vision session pause failed: " + problem);
            }
            try {
                session.close();
            } catch (Throwable problem) {
                AppLog.info("ar vision session close failed: " + problem);
            }
        }
        if (renderer != null) {
            try {
                renderer.release();
            } catch (Throwable problem) {
                AppLog.info("ar gpu release failed: " + problem);
            }
            renderer = null;
        }
        if (gl != null) {
            try {
                gl.release();
            } catch (Throwable problem) {
                AppLog.info("ar vision EGL release failed: " + problem);
            }
        }
        pictures.shutdown();
        latestView = null;
        mainHandler.removeCallbacks(readOrientation);
        if (running == this) {
            running = null;
        }
        AppLog.info("ar vision ended: " + stopReason);
        try {
            listener.ended(stopReason, failed);
        } catch (RuntimeException problem) {
            AppLog.info("ar vision end callback failed: " + problem);
        }
    }
}
