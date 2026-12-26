package local.pcphone;

import java.util.List;

import java.util.ArrayList;

import android.util.Range;

import android.os.Build;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

final class LiveCamera {

    private static final String TAG = "PCCAM";
    // provisional: preview rate and quality are guesses until judged on the phone
    private static final long PREVIEW_EVERY_MS = 66;
    private static final int PREVIEW_JPEG_QUALITY = 60;
    private static final long ORIENTATION_EVERY_MS = 3000;
    private static final long OPEN_GIVE_UP_MS = 12_000;
    private static final long STILL_GIVE_UP_MS = 8000;
    private static final long STILL_WAITS_FOR_SCAN_MS = 2000;
    // provisional: long enough to ask for a photo after the tap, until judged on the phone
    private static final long TAPPED_FOCUS_HOLD_MS = 20_000;
    private static final long MAX_PIXELS = 12_700_000L;
    private static final int PREVIEW_MIN_WIDTH = 640;
    private static final byte CAPTURE_JPEG_QUALITY = 95;
    private static final int FRAME_JPEG_QUALITY = 95;
    private static final long FRAME_GIVE_UP_MS = 2000;

    private final Context context;
    private final Consumer<PreviewFrame> onPreview;
    private final Consumer<String> onLost;
    private final CameraLens lens;
    private final HandlerThread thread = new HandlerThread("pcphone-camera");
    private final Runnable refreshOrientation = this::readOrientationAgain;
    private final Runnable resumeContinuousFocus = this::returnToContinuousFocus;
    private final Runnable stopWaitingForScan = this::takeWaitingStill;
    private final Runnable frameTimeout = () -> failFrame("the preview gave no frame in time");

    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader previewReader;
    private ImageReader jpegReader;
    private ImageReader frameReader;
    private volatile Size frameSize;
    private Size jpegSize;
    private Bitmap latestUpright;
    private int latestShownTurn;
    private Consumer<CapturedPhoto> pendingFrame;
    private Consumer<String> pendingFrameFailure;
    private int sensorOrientation;
    private volatile int deviceOrientation;
    private volatile CameraFov fov;
    private long lastPreviewAtMs;
    private boolean closed;
    private Consumer<CapturedPhoto> pendingPhoto;
    private Consumer<String> pendingFailure;
    private Runnable stillTimeout;
    private boolean stillWaitsForScan;
    private volatile TapFocus tapFocus;
    private CameraSteady steady = CameraSteady.none();
    private FocusScan scan;
    private volatile Runnable whenClosed;
    private float maxZoom = 1f;
    private Rect activeArray;

    LiveCamera(Context context, CameraLens lens, Consumer<PreviewFrame> onPreview, Consumer<String> onLost) {
        this.context = context;
        this.lens = lens;
        this.onPreview = onPreview;
        this.onLost = onLost;
    }

    static List<CameraLens.BackCamera> backCameras(CameraManager manager) throws CameraAccessException {
        List<CameraLens.BackCamera> cameras = new ArrayList<>();
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
            Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                continue;
            }
            float[] focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            cameras.add(new CameraLens.BackCamera(id, focal == null || focal.length == 0 ? 0f : focal[0]));
        }
        return cameras;
    }

    static float maxZoom(CameraManager manager, String cameraId) throws CameraAccessException {
        if (cameraId == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return 1f;
        }
        Range<Float> range = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        return range == null ? 1f : range.getUpper();
    }

    void open(Runnable onReady, Consumer<String> onFailure) {
        thread.start();
        handler = new Handler(thread.getLooper());
        Runnable giveUp = () -> failOpen("camera did not answer in time", onFailure);
        handler.postDelayed(giveUp, OPEN_GIVE_UP_MS);
        DeviceOrientation.readOnce(context, handler, degrees -> {
            deviceOrientation = degrees;
            openBackCamera(() -> {
                handler.removeCallbacks(giveUp);
                handler.postDelayed(refreshOrientation, ORIENTATION_EVERY_MS);
                onReady.run();
            }, onFailure);
        });
    }

    void takePhoto(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        handler.post(() -> {
            if (closed || session == null) {
                onFailure.accept("the camera is not open");
                return;
            }
            if (pendingPhoto != null) {
                onFailure.accept("a photo is already being taken");
                return;
            }
            pendingPhoto = onPhoto;
            pendingFailure = onFailure;
            stillTimeout = () -> failStill("the camera gave no photo in time");
            handler.postDelayed(stillTimeout, STILL_GIVE_UP_MS);
            if (scan != null && !scan.settled()) {
                stillWaitsForScan = true;
                handler.postDelayed(stopWaitingForScan, STILL_WAITS_FOR_SCAN_MS);
            } else {
                requestStill();
            }
        });
    }

    // the panes' own request (focus, zoom) plus the frame stream, so the field of view matches and no focus wait applies
    void takePreviewFrame(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        handler.post(() -> {
            if (closed || session == null) {
                onFailure.accept("the camera is not open");
                return;
            }
            if (pendingFrame != null) {
                onFailure.accept("a preview frame is already being taken");
                return;
            }
            if (frameReader == null) {
                deliverPaneFrame(onPhoto, onFailure);
                return;
            }
            pendingFrame = onPhoto;
            pendingFrameFailure = onFailure;
            handler.postDelayed(frameTimeout, FRAME_GIVE_UP_MS);
            try {
                CaptureRequest.Builder request = previewRequest();
                request.addTarget(frameReader.getSurface());
                session.capture(request.build(), null, handler);
            } catch (CameraAccessException | IllegalStateException e) {
                failFrame(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }

    String frameSizeText() {
        Size size = frameSize;
        return size == null ? "" : size.getWidth() + "x" + size.getHeight();
    }

    boolean focusOn(FocusSpot spot) {
        TapFocus focus = tapFocus;
        return focus != null && focus.supported() && handler.post(() -> scanAt(spot));
    }

    void close() {
        close(null);
    }

    // afterClosed runs on the main thread once Android has really let go of the camera (onClosed), so another
    // camera can be opened without "camera in use"; without an open device it runs at once.
    void close(Runnable afterClosed) {
        whenClosed = afterClosed;
        if (handler == null) {
            runWhenClosed();
            return;
        }
        handler.post(this::release);
    }

    private void runWhenClosed() {
        Runnable next = whenClosed;
        whenClosed = null;
        if (next != null) {
            new Handler(android.os.Looper.getMainLooper()).post(next);
        }
    }

    private void openBackCamera(Runnable onReady, Consumer<String> onFailure) {
        CameraManager manager = context.getSystemService(CameraManager.class);
        try {
            String cameraId = lens.cameraId(backCameras(manager));
            if (cameraId == null) {
                failOpen("no back camera found", onFailure);
                return;
            }
            CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            fov = fovOf(characteristics);
            tapFocus = new TapFocus(characteristics);
            maxZoom = maxZoomOf(characteristics);
            activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            steady = CameraSteady.of(characteristics, CameraSteady.on(context));
            CameraSteady.applied = steady.describe();
            AppLog.info("camera stabilization " + steady.describe() + " (video modes " + Arrays.toString(characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES))
                + ", optical " + Arrays.toString(characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)) + ", switch " + (CameraSteady.on(context) ? "on" : "off") + ")");
            StreamConfigurationMap map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            jpegSize = largestFourByThree(map.getOutputSizes(ImageFormat.JPEG));
            Size[] yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888);
            Size previewSize = smallestFourByThreeFrom(yuvSizes, PREVIEW_MIN_WIDTH);
            previewReader = ImageReader.newInstance(previewSize.getWidth(), previewSize.getHeight(), ImageFormat.YUV_420_888, 2);
            previewReader.setOnImageAvailableListener(this::deliverPreview, handler);
            openFrameReader(yuvSizes, previewSize);
            jpegReader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 1);
            jpegReader.setOnImageAvailableListener(this::deliverJpeg, handler);
            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice opened) {
                    device = opened;
                    createSession(onReady, onFailure);
                }

                @Override
                public void onClosed(CameraDevice camera) {
                    runWhenClosed();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    lost("camera was taken away", onFailure);
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    lost("camera error " + error, onFailure);
                }
            }, handler);
        } catch (CameraAccessException | SecurityException | IllegalStateException | NullPointerException e) {
            failOpen(e.getClass().getSimpleName() + ": " + e.getMessage(), onFailure);
        }
    }

    private void createSession(Runnable onReady, Consumer<String> onFailure) {
        try {
            List<android.view.Surface> outputs = new ArrayList<>(Arrays.asList(previewReader.getSurface(), jpegReader.getSurface()));
            if (frameReader != null) {
                outputs.add(frameReader.getSurface());
            }
            device.createCaptureSession(outputs, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession configured) {
                    session = configured;
                    startPreview(onReady, onFailure);
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession failed) {
                    if (frameReader != null) {
                        AppLog.info("camera session refused the preview frame stream, interval pictures use the pane frames");
                        closeFrameReader();
                        createSession(onReady, onFailure);
                        return;
                    }
                    failOpen("camera session could not be configured", onFailure);
                }
            }, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            failOpen(e.getClass().getSimpleName() + ": " + e.getMessage(), onFailure);
        }
    }

    private void startPreview(Runnable onReady, Consumer<String> onFailure) {
        try {
            session.setRepeatingRequest(previewRequest().build(), null, handler);
            onReady.run();
        } catch (CameraAccessException | IllegalStateException e) {
            failOpen(e.getClass().getSimpleName() + ": " + e.getMessage(), onFailure);
        }
    }

    private CaptureRequest.Builder previewRequest() throws CameraAccessException {
        CaptureRequest.Builder preview = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        preview.addTarget(previewReader.getSurface());
        applyZoom(preview);
        tapFocus.applyTo(preview);
        steady.applyTo(preview);
        return preview;
    }

    private void scanAt(FocusSpot spot) {
        if (closed || session == null) {
            return;
        }
        handler.removeCallbacks(resumeContinuousFocus);
        handler.postDelayed(resumeContinuousFocus, TAPPED_FOCUS_HOLD_MS);
        tapFocus.aimAt(spot);
        AppLog.info("camera focus: state tapped spot");
        scan = new FocusScan(this::takeStillIfScanSettled);
        try {
            CaptureRequest.Builder request = previewRequest();
            // the repeating request must hold AF mode AUTO before the trigger, or a continuous frame in between undoes the scan
            session.setRepeatingRequest(request.build(), scan, handler);
            request.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            session.capture(request.build(), null, handler);
            request.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            session.capture(request.build(), scan, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            returnToContinuousFocus();
        }
    }

    private void returnToContinuousFocus() {
        handler.removeCallbacks(resumeContinuousFocus);
        if (closed) {
            return;
        }
        tapFocus.returnToContinuous();
        AppLog.info("camera focus: state continuous");
        scan = null;
        try {
            session.setRepeatingRequest(previewRequest().build(), null, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.w(TAG, "continuous focus not restored: " + e.getMessage());
        }
    }

    private void takeStillIfScanSettled() {
        if (scan != null && scan.settled()) {
            takeWaitingStill();
        }
    }

    private void takeWaitingStill() {
        handler.removeCallbacks(stopWaitingForScan);
        if (stillWaitsForScan && !closed) {
            stillWaitsForScan = false;
            requestStill();
        }
    }

    private void requestStill() {
        try {
            CaptureRequest.Builder still = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            still.addTarget(jpegReader.getSurface());
            applyZoom(still);
            tapFocus.applyTo(still);
            steady.applyTo(still);
            still.set(CaptureRequest.JPEG_QUALITY, CAPTURE_JPEG_QUALITY);
            session.capture(still.build(), null, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            failStill(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void deliverJpeg(ImageReader reader) {
        Image image = reader.acquireLatestImage();
        if (image == null) {
            return;
        }
        ByteBuffer buffer = image.getPlanes()[0].getBuffer();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        image.close();
        if (pendingPhoto == null) {
            return;
        }
        handler.removeCallbacks(stillTimeout);
        Consumer<CapturedPhoto> deliver = pendingPhoto;
        pendingPhoto = null;
        pendingFailure = null;
        deliver.accept(new CapturedPhoto(bytes, jpegSize.getWidth(), jpegSize.getHeight(), uprightRotation(), SystemClock.elapsedRealtime(), CameraSource.PHOTO, deviceOrientation));
    }

    private void openFrameReader(Size[] yuvSizes, Size previewSize) {
        int[][] sizes = new int[yuvSizes.length][];
        for (int i = 0; i < yuvSizes.length; i++) {
            sizes[i] = new int[] {yuvSizes[i].getWidth(), yuvSizes[i].getHeight()};
        }
        int[] chosen = PreviewFrameSize.choose(sizes);
        if (chosen == null || chosen[0] <= previewSize.getWidth()) {
            frameSize = previewSize;
            return;
        }
        frameSize = new Size(chosen[0], chosen[1]);
        frameReader = ImageReader.newInstance(chosen[0], chosen[1], ImageFormat.YUV_420_888, 2);
        frameReader.setOnImageAvailableListener(this::deliverFrame, handler);
    }

    private void closeFrameReader() {
        if (frameReader != null) {
            frameReader.close();
            frameReader = null;
        }
        Size pane = previewReader == null ? null : new Size(previewReader.getWidth(), previewReader.getHeight());
        frameSize = pane;
    }

    private void deliverFrame(ImageReader reader) {
        Image image = reader.acquireLatestImage();
        if (image == null) {
            return;
        }
        if (pendingFrame == null) {
            image.close();
            return;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] nv21 = nv21(image);
        image.close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new YuvImage(nv21, ImageFormat.NV21, width, height, null).compressToJpeg(new Rect(0, 0, width, height), FRAME_JPEG_QUALITY, out);
        finishFrame(new CapturedPhoto(out.toByteArray(), width, height, uprightRotation(), SystemClock.elapsedRealtime(), CameraSource.PREVIEW, deviceOrientation));
    }

    private void deliverPaneFrame(Consumer<CapturedPhoto> onPhoto, Consumer<String> onFailure) {
        Bitmap upright = latestUpright;
        int shownTurn = latestShownTurn;
        if (upright == null) {
            onFailure.accept("no preview frame yet");
            return;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        upright.compress(Bitmap.CompressFormat.JPEG, FRAME_JPEG_QUALITY, out);
        onPhoto.accept(new CapturedPhoto(out.toByteArray(), upright.getWidth(), upright.getHeight(), 0, SystemClock.elapsedRealtime(), CameraSource.PREVIEW, shownTurn));
    }

    private void finishFrame(CapturedPhoto frame) {
        handler.removeCallbacks(frameTimeout);
        Consumer<CapturedPhoto> deliver = pendingFrame;
        pendingFrame = null;
        pendingFrameFailure = null;
        deliver.accept(frame);
    }

    private void failFrame(String reason) {
        handler.removeCallbacks(frameTimeout);
        Consumer<String> fail = pendingFrameFailure;
        pendingFrame = null;
        pendingFrameFailure = null;
        if (fail != null) {
            fail.accept(reason);
        }
    }

    private void deliverPreview(ImageReader reader) {
        Image image = reader.acquireLatestImage();
        if (image == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastPreviewAtMs < PREVIEW_EVERY_MS) {
            image.close();
            return;
        }
        lastPreviewAtMs = now;
        int rotation = shownRotation();
        Bitmap upright = uprightBitmap(image, rotation);
        image.close();
        latestUpright = upright;
        latestShownTurn = DisplayTurn.shownTurn(DisplayTurn.degrees());
        onPreview.accept(PreviewFrame.ofPicture(upright, rotation, false));
    }

    private Bitmap uprightBitmap(Image image, int rotation) {
        int width = image.getWidth();
        int height = image.getHeight();
        YuvImage yuv = new YuvImage(nv21(image), ImageFormat.NV21, width, height, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuv.compressToJpeg(new Rect(0, 0, width, height), PREVIEW_JPEG_QUALITY, out);
        byte[] jpeg = out.toByteArray();
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (rotation == 0) {
            return decoded;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        return Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
    }

    static byte[] nv21(Image image) {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] out = new byte[width * height * 3 / 2];
        Image.Plane yPlane = image.getPlanes()[0];
        ByteBuffer y = yPlane.getBuffer();
        int position = 0;
        for (int row = 0; row < height; row++) {
            y.position(row * yPlane.getRowStride());
            y.get(out, position, width);
            position += width;
        }
        Image.Plane uPlane = image.getPlanes()[1];
        Image.Plane vPlane = image.getPlanes()[2];
        ByteBuffer u = uPlane.getBuffer();
        ByteBuffer v = vPlane.getBuffer();
        for (int row = 0; row < height / 2; row++) {
            for (int column = 0; column < width / 2; column++) {
                out[position++] = v.get(row * vPlane.getRowStride() + column * vPlane.getPixelStride());
                out[position++] = u.get(row * uPlane.getRowStride() + column * uPlane.getPixelStride());
            }
        }
        return out;
    }

    private CameraFov fovOf(CameraCharacteristics characteristics) {
        float[] focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        android.util.SizeF sensor = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (focal == null || focal.length == 0 || sensor == null) {
            return CameraFov.assumed(lens);
        }
        return CameraFov.fromCamera(focal[0], sensor.getWidth(), sensor.getHeight(), lens.zoom(), lens);
    }

    // null until the camera has opened
    CameraFov fov() {
        return fov;
    }

    // The quarter turn of the shown preview beyond the natural portrait picture: it follows the display.
    int deviceTurn() {
        return DisplayTurn.shownTurn(DisplayTurn.degrees());
    }

    // The preview stands upright on the display as the page is shown; photos for the AI stay upright to gravity.
    private int shownRotation() {
        return DisplayTurn.pictureTurn(sensorOrientation, DisplayTurn.degrees());
    }

    private int uprightRotation() {
        return (sensorOrientation + deviceOrientation + 360) % 360;
    }

    private void readOrientationAgain() {
        if (closed) {
            return;
        }
        DeviceOrientation.readOnce(context, handler, degrees -> {
            deviceOrientation = degrees;
            handler.postDelayed(refreshOrientation, ORIENTATION_EVERY_MS);
        });
    }

    private void failStill(String reason) {
        if (pendingFailure == null) {
            return;
        }
        handler.removeCallbacks(stillTimeout);
        stillWaitsForScan = false;
        Consumer<String> fail = pendingFailure;
        pendingPhoto = null;
        pendingFailure = null;
        fail.accept(reason);
    }

    private void failOpen(String reason, Consumer<String> onFailure) {
        if (closed) {
            return;
        }
        release();
        onFailure.accept(reason);
    }

    private void lost(String reason, Consumer<String> onFailure) {
        boolean wasRunning = session != null;
        failStill(reason);
        failFrame(reason);
        if (wasRunning) {
            release();
            onLost.accept(reason);
        } else {
            failOpen(reason, onFailure);
        }
    }

    private void release() {
        if (closed) {
            return;
        }
        closed = true;
        AppLog.info("camera closed");
        handler.removeCallbacks(refreshOrientation);
        handler.removeCallbacks(resumeContinuousFocus);
        handler.removeCallbacks(stopWaitingForScan);
        failFrame("the camera closed");
        if (session != null) {
            session.close();
        }
        if (device != null) {
            device.close();
        } else {
            runWhenClosed();
        }
        if (previewReader != null) {
            previewReader.close();
        }
        if (jpegReader != null) {
            jpegReader.close();
        }
        if (frameReader != null) {
            frameReader.close();
        }
        thread.quitSafely();
    }

    // The pane's pinch zoom changed: the preview follows at once.
    void zoomChanged() {
        Handler running = handler;
        if (running == null) {
            return;
        }
        running.post(() -> {
            if (closed || session == null) {
                return;
            }
            try {
                session.setRepeatingRequest(previewRequest().build(), scan, handler);
            } catch (CameraAccessException | IllegalStateException e) {
                Log.w(TAG, "zoom not applied: " + e.getMessage());
            }
        });
    }

    // Set before the focus area, which is placed inside the crop region.
    private void applyZoom(CaptureRequest.Builder request) {
        float ratio = PaneZoom.cameraRatio(lens.zoom(), CameraService.pinchZoom, maxZoom);
        if (ratio == 1f) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            request.set(CaptureRequest.CONTROL_ZOOM_RATIO, ratio);
        } else if (activeArray != null) {
            int[] crop = PaneZoom.cropRegion(activeArray.width(), activeArray.height(), ratio);
            request.set(CaptureRequest.SCALER_CROP_REGION, new Rect(crop[0], crop[1], crop[0] + crop[2], crop[1] + crop[3]));
        }
    }

    private static float maxZoomOf(CameraCharacteristics characteristics) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Range<Float> range = characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (range != null) {
                return range.getUpper();
            }
        }
        Float digital = characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        return digital == null ? 1f : digital;
    }

    private static Size largestFourByThree(Size[] sizes) {
        Size best = null;
        for (Size size : sizes) {
            boolean fourByThree = size.getWidth() * 3 == size.getHeight() * 4;
            boolean small = (long) size.getWidth() * size.getHeight() <= MAX_PIXELS;
            boolean larger = best == null || size.getWidth() * size.getHeight() > best.getWidth() * best.getHeight();
            if (fourByThree && small && larger) {
                best = size;
            }
        }
        return best == null ? sizes[0] : best;
    }

    private static Size smallestFourByThreeFrom(Size[] sizes, int minWidth) {
        Size best = null;
        for (Size size : sizes) {
            boolean fourByThree = size.getWidth() * 3 == size.getHeight() * 4;
            boolean wideEnough = size.getWidth() >= minWidth;
            boolean smaller = best == null || size.getWidth() < best.getWidth();
            if (fourByThree && wideEnough && smaller) {
                best = size;
            }
        }
        return best == null ? sizes[0] : best;
    }
}
