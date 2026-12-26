package local.pcphone;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.os.Build;

// Android's own stabilization for the normal camera (Camera2, not AR): preview stabilization where the camera lists
// it (API 33+; every processed stream, preview, frames and stills, then keeps the same field of view), else video
// stabilization, else optical. Optical is not added to a digital mode: Android advises against both at once. Chosen
// when the camera opens, set on the preview and the still requests alike.
final class CameraSteady {

    static final String KEY = "camera_steady";
    static final boolean DEFAULT = true;
    static final int OFF = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF;
    static final int VIDEO = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON;
    static final int PREVIEW = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION;
    static final int OPTICAL_OFF = CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF;
    static final int OPTICAL_ON = CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON;
    private static final int PREVIEW_STABILIZATION_SDK = 33;

    static volatile String applied = "off";

    final int video;
    final int optical;

    private CameraSteady(int video, int optical) {
        this.video = video;
        this.optical = optical;
    }

    static boolean on(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).getBoolean(KEY, DEFAULT);
    }

    static CameraSteady none() {
        return new CameraSteady(OFF, OPTICAL_OFF);
    }

    static CameraSteady of(CameraCharacteristics characteristics, boolean wanted) {
        if (!wanted) {
            return none();
        }
        int video = videoMode(Build.VERSION.SDK_INT, characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES));
        int optical = opticalMode(video, characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION));
        return new CameraSteady(video, optical);
    }

    static int videoMode(int sdk, int[] available) {
        if (sdk >= PREVIEW_STABILIZATION_SDK && contains(available, PREVIEW)) {
            return PREVIEW;
        }
        return contains(available, VIDEO) ? VIDEO : OFF;
    }

    static int opticalMode(int video, int[] available) {
        return video == OFF && contains(available, OPTICAL_ON) ? OPTICAL_ON : OPTICAL_OFF;
    }

    static String describe(int video, int optical) {
        String digital = video == PREVIEW ? "preview" : video == VIDEO ? "video" : "";
        String lens = optical == OPTICAL_ON ? "optical" : "";
        return digital.isEmpty() && lens.isEmpty() ? "off" : digital.isEmpty() ? lens : digital;
    }

    String describe() {
        return describe(video, optical);
    }

    // Leaves the camera's own defaults alone when nothing is chosen.
    void applyTo(CaptureRequest.Builder request) {
        if (video != OFF) {
            request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, video);
        }
        if (optical == OPTICAL_ON) {
            request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, optical);
        }
    }

    private static boolean contains(int[] values, int wanted) {
        if (values == null) {
            return false;
        }
        for (int value : values) {
            if (value == wanted) {
                return true;
            }
        }
        return false;
    }
}
