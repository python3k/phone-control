package local.pcphone;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

// The phone's orientation from the rotation-vector sensor (gyroscope, accelerometer and compass fused by Android), as
// a device-to-world matrix (east, north, up). Listens only while vision is on and the camera runs.
final class VisionOrientation implements SensorEventListener {

    private final SensorManager sensors;
    private final Sensor rotationVector;
    private final Runnable onChange;
    private volatile double[] latest;
    private boolean listening;

    VisionOrientation(Context context, Runnable onChange) {
        sensors = context.getSystemService(SensorManager.class);
        rotationVector = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        this.onChange = onChange;
    }

    boolean available() {
        return rotationVector != null;
    }

    void listen(boolean wanted) {
        if (wanted == listening || rotationVector == null) {
            return;
        }
        listening = wanted;
        if (wanted) {
            sensors.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME);
        } else {
            sensors.unregisterListener(this);
            latest = null;
        }
    }

    // null until the sensor has answered
    double[] latest() {
        double[] now = latest;
        return now == null ? null : now.clone();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float[] matrix = new float[9];
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        latest = CapturePose.fromFloats(matrix);
        onChange.run();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
