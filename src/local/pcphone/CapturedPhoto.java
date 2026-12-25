package local.pcphone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

final class CapturedPhoto {

    private static final int LIGHT_JPEG_QUALITY = 85;
    private static final int FULL_JPEG_QUALITY = 90;
    private static final long STAYS_FRESH_MS = 60_000;

    private final byte[] sensorJpeg;
    private final int sensorWidth;
    private final int sensorHeight;
    private final int rotationDegrees;
    private final long capturedAtMs;
    private final CameraSource source;
    private final int deviceTurn;
    private volatile ArCapture ar;

    CapturedPhoto(byte[] sensorJpeg, int sensorWidth, int sensorHeight, int rotationDegrees, long capturedAtMs, CameraSource source) {
        this(sensorJpeg, sensorWidth, sensorHeight, rotationDegrees, capturedAtMs, source, 0);
    }

    // deviceTurn: the quarter turn (0, 90, 180, 270) the upright picture got for how the phone was held
    CapturedPhoto(byte[] sensorJpeg, int sensorWidth, int sensorHeight, int rotationDegrees, long capturedAtMs, CameraSource source, int deviceTurn) {
        this.sensorJpeg = sensorJpeg;
        this.sensorWidth = sensorWidth;
        this.sensorHeight = sensorHeight;
        this.rotationDegrees = rotationDegrees;
        this.capturedAtMs = capturedAtMs;
        this.source = source;
        this.deviceTurn = deviceTurn;
    }

    int deviceTurn() {
        return deviceTurn;
    }

    int rotationDegrees() {
        return rotationDegrees;
    }

    // Set once, by AR vision, before the picture is handed on; null for every picture taken without AR.
    void attachAr(ArCapture capture) {
        ar = capture;
    }

    ArCapture ar() {
        return ar;
    }

    static CapturedPhoto fromFile(byte[] sensorJpeg, PictureName name) {
        return new CapturedPhoto(sensorJpeg, name.sensorWidth, name.sensorHeight, name.rotationDegrees, 0, CameraSource.PHOTO);
    }

    CameraSource source() {
        return source;
    }

    PictureName nameFor(int id, long takenAtMs) {
        return new PictureName(id, rotationDegrees, sensorWidth, sensorHeight, takenAtMs);
    }

    void writeTo(OutputStream out) throws IOException {
        out.write(sensorJpeg);
    }

    boolean isFresh(long nowMs) {
        return nowMs - capturedAtMs < STAYS_FRESH_MS;
    }

    long ageMs(long nowMs) {
        return nowMs - capturedAtMs;
    }

    PhotoLevel.Dimensions sizeAt(PhotoLevel level) {
        return level.scaledSize(uprightWidth(), uprightHeight());
    }

    byte[] jpegAt(PhotoLevel level) {
        if (level.isFull() && rotationDegrees == 0) {
            return sensorJpeg;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = level.sampleSize(sensorWidth, sensorHeight);
        Bitmap decoded = BitmapFactory.decodeByteArray(sensorJpeg, 0, sensorJpeg.length, options);
        Bitmap upright = rotated(decoded);
        PhotoLevel.Dimensions target = sizeAt(level);
        Bitmap scaled = upright.getWidth() == target.width && upright.getHeight() == target.height ? upright : Bitmap.createScaledBitmap(upright, target.width, target.height, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, level.isFull() ? FULL_JPEG_QUALITY : LIGHT_JPEG_QUALITY, out);
        return out.toByteArray();
    }

    private Bitmap rotated(Bitmap decoded) {
        if (rotationDegrees == 0) {
            return decoded;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotationDegrees);
        return Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
    }

    private int uprightWidth() {
        return rotationDegrees % 180 == 0 ? sensorWidth : sensorHeight;
    }

    private int uprightHeight() {
        return rotationDegrees % 180 == 0 ? sensorHeight : sensorWidth;
    }
}
