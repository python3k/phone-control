package local.pcphone;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;

final class FocusScan extends CameraCaptureSession.CaptureCallback {

    private final Runnable onSettled;
    private boolean started;
    private boolean settled;

    FocusScan(Runnable onSettled) {
        this.onSettled = onSettled;
    }

    boolean settled() {
        return settled;
    }

    @Override
    public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request, TotalCaptureResult result) {
        if (settled) {
            return;
        }
        Integer trigger = request.get(CaptureRequest.CONTROL_AF_TRIGGER);
        if (trigger != null && trigger == CaptureRequest.CONTROL_AF_TRIGGER_START) {
            started = true;
            return;
        }
        if (started && lensIsLocked(result.get(CaptureResult.CONTROL_AF_STATE))) {
            settled = true;
            onSettled.run();
        }
    }

    private static boolean lensIsLocked(Integer state) {
        return state != null
            && (state == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || state == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED);
    }
}
