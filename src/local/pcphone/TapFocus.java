package local.pcphone;

import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.MeteringRectangle;

final class TapFocus {

    private final Rect sensorArray;
    private final boolean supported;
    private final boolean brightnessSupported;
    private FocusSpot spot;

    TapFocus(CameraCharacteristics characteristics) {
        sensorArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        supported = sensorArray != null
            && atLeastOne(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF))
            && canScanOnce(characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES));
        brightnessSupported = atLeastOne(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE));
    }

    boolean supported() {
        return supported;
    }

    void aimAt(FocusSpot chosen) {
        spot = chosen;
    }

    void returnToContinuous() {
        spot = null;
    }

    void applyTo(CaptureRequest.Builder request) {
        if (spot == null) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            return;
        }
        MeteringRectangle[] area = {areaWithin(request.get(CaptureRequest.SCALER_CROP_REGION))};
        request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
        request.set(CaptureRequest.CONTROL_AF_REGIONS, area);
        if (brightnessSupported) {
            request.set(CaptureRequest.CONTROL_AE_REGIONS, area);
        }
    }

    private MeteringRectangle areaWithin(Rect crop) {
        // metering coordinates start at 0,0 on the active array, whatever its own offset on the sensor
        FocusSpot.SensorSquare square = crop == null || crop.isEmpty()
            ? spot.onSensor(0, 0, sensorArray.width(), sensorArray.height())
            : spot.onSensor(crop.left, crop.top, crop.width(), crop.height());
        return new MeteringRectangle(square.left, square.top, square.side, square.side, MeteringRectangle.METERING_WEIGHT_MAX);
    }

    private static boolean atLeastOne(Integer count) {
        return count != null && count > 0;
    }

    private static boolean canScanOnce(int[] modes) {
        if (modes == null) {
            return false;
        }
        for (int mode : modes) {
            if (mode == CameraCharacteristics.CONTROL_AF_MODE_AUTO) {
                return true;
            }
        }
        return false;
    }
}
