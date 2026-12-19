package local.pcphone;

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
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

final class LiveCamera {

    // provisional: preview rate and quality are guesses until judged on the phone
    private static final long PREVIEW_EVERY_MS = 66;
    private static final int PREVIEW_JPEG_QUALITY = 60;
    private static final long ORIENTATION_EVERY_MS = 3000;
    private static final long OPEN_GIVE_UP_MS = 12_000;
    private static final long STILL_GIVE_UP_MS = 8000;
    private static final long MAX_PIXELS = 12_700_000L;
    private static final int PREVIEW_MIN_WIDTH = 640;
    private static final byte CAPTURE_JPEG_QUALITY = 95;

    private final Context context;
    private final Consumer<Bitmap> onPreview;
    private final Consumer<String> onLost;
    private final HandlerThread thread = new HandlerThread("pcphone-camera");
    private final Runnable refreshOrientation = this::readOrientationAgain;

    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader previewReader;
    private ImageReader jpegReader;
    private Size jpegSize;
    private int sensorOrientation;
    private volatile int deviceOrientation;
    private long lastPreviewAtMs;
    private boolean closed;
    private Consumer<CapturedPhoto> pendingPhoto;
    private Consumer<String> pendingFailure;
    private Runnable stillTimeout;

    LiveCamera(Context context, Consumer<Bitmap> onPreview, Consumer<String> onLost) {
        this.context = context;
        this.onPreview = onPreview;
        this.onLost = onLost;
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
            requestStill();
        });
    }

    void close() {
        if (handler == null) {
            return;
        }
        handler.post(this::release);
    }

    private void openBackCamera(Runnable onReady, Consumer<String> onFailure) {
        CameraManager manager = context.getSystemService(CameraManager.class);
        try {
            String cameraId = backCameraId(manager);
            if (cameraId == null) {
                failOpen("no back camera found", onFailure);
                return;
            }
            CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            StreamConfigurationMap map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            jpegSize = largestFourByThree(map.getOutputSizes(ImageFormat.JPEG));
            Size previewSize = smallestFourByThreeFrom(map.getOutputSizes(ImageFormat.YUV_420_888), PREVIEW_MIN_WIDTH);
            previewReader = ImageReader.newInstance(previewSize.getWidth(), previewSize.getHeight(), ImageFormat.YUV_420_888, 2);
            previewReader.setOnImageAvailableListener(this::deliverPreview, handler);
            jpegReader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 1);
            jpegReader.setOnImageAvailableListener(this::deliverJpeg, handler);
            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice opened) {
                    device = opened;
                    createSession(onReady, onFailure);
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
            device.createCaptureSession(Arrays.asList(previewReader.getSurface(), jpegReader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession configured) {
                    session = configured;
                    startPreview(onReady, onFailure);
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession failed) {
                    failOpen("camera session could not be configured", onFailure);
                }
            }, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            failOpen(e.getClass().getSimpleName() + ": " + e.getMessage(), onFailure);
        }
    }

    private void startPreview(Runnable onReady, Consumer<String> onFailure) {
        try {
            CaptureRequest.Builder preview = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            preview.addTarget(previewReader.getSurface());
            preview.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            session.setRepeatingRequest(preview.build(), null, handler);
            onReady.run();
        } catch (CameraAccessException | IllegalStateException e) {
            failOpen(e.getClass().getSimpleName() + ": " + e.getMessage(), onFailure);
        }
    }

    private void requestStill() {
        try {
            CaptureRequest.Builder still = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            still.addTarget(jpegReader.getSurface());
            still.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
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
        deliver.accept(new CapturedPhoto(bytes, jpegSize.getWidth(), jpegSize.getHeight(), uprightRotation(), SystemClock.elapsedRealtime()));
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
        Bitmap upright = uprightBitmap(image);
        image.close();
        onPreview.accept(upright);
    }

    private Bitmap uprightBitmap(Image image) {
        int width = image.getWidth();
        int height = image.getHeight();
        YuvImage yuv = new YuvImage(nv21(image), ImageFormat.NV21, width, height, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        yuv.compressToJpeg(new Rect(0, 0, width, height), PREVIEW_JPEG_QUALITY, out);
        byte[] jpeg = out.toByteArray();
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        int rotation = uprightRotation();
        if (rotation == 0) {
            return decoded;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        return Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
    }

    private static byte[] nv21(Image image) {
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
        handler.removeCallbacks(refreshOrientation);
        if (session != null) {
            session.close();
        }
        if (device != null) {
            device.close();
        }
        if (previewReader != null) {
            previewReader.close();
        }
        if (jpegReader != null) {
            jpegReader.close();
        }
        thread.quitSafely();
    }

    private static String backCameraId(CameraManager manager) throws CameraAccessException {
        for (String id : manager.getCameraIdList()) {
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id;
            }
        }
        return null;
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
