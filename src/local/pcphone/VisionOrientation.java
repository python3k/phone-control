package local.pcphone;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

// The phone's orientation as a device-to-world matrix (x, y horizontal, z up), lightly smoothed. Prefers the game
// rotation vector (gyroscope and accelerometer, no compass: steady, but its heading reference restarts at every
// registration); falls back to the rotation vector. Listens while the camera runs.
final class VisionOrientation implements SensorEventListener {

    static final String GAME = "game";
    static final String ROTATION = "rotation";
    static final long SETTLE_MS = 300;

    private final SensorManager sensors;
    private final Sensor sensor;
    private final String sensorName;
    private final Runnable onChange;
    private final Runnable onRestart;
    private volatile double[] latest;
    private long lastEventNs;
    private volatile long firstEventAtMs;
    private boolean listening;

    VisionOrientation(Context context, Runnable onChange, Runnable onRestart) {
        sensors = context.getSystemService(SensorManager.class);
        Sensor game = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        Sensor fallback = sensors == null || game != null ? null : sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        sensor = game != null ? game : fallback;
        sensorName = game != null ? GAME : fallback != null ? ROTATION : "none";
        this.onChange = onChange;
        this.onRestart = onRestart;
        AppLog.info("vision orientation sensor: " + sensorName);
    }

    boolean available() {
        return sensor != null;
    }

    String sensorName() {
        return sensorName;
    }

    void listen(boolean wanted) {
        if (wanted == listening || sensor == null) {
            return;
        }
        listening = wanted;
        latest = null;
        lastEventNs = 0;
        firstEventAtMs = 0;
        if (wanted) {
            sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
            onRestart.run();
        } else {
            sensors.unregisterListener(this);
        }
    }

    // null until the sensor has answered
    double[] latest() {
        double[] now = latest;
        return now == null ? null : now.clone();
    }

    // null until the sensor has delivered for SETTLE_MS: the first readings after registering still move
    double[] settled() {
        double[] now = latest;
        long first = firstEventAtMs;
        return now == null || first == 0 || SystemClock.uptimeMillis() - first < SETTLE_MS ? null : now.clone();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!listening) {
            return;
        }
        float[] matrix = new float[9];
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        double elapsedMs = lastEventNs == 0 ? 0 : (event.timestamp - lastEventNs) / 1e6;
        lastEventNs = event.timestamp;
        if (firstEventAtMs == 0) {
            firstEventAtMs = SystemClock.uptimeMillis();
        }
        latest = OrientationSmoothing.step(latest, CapturePose.fromFloats(matrix), elapsedMs, OrientationSmoothing.TIME_CONSTANT_MS);
        onChange.run();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
