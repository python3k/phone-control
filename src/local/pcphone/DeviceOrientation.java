package local.pcphone;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

final class DeviceOrientation {

    private static final long GIVE_UP_MS = 400;
    private static final int UNKNOWN_FLAT = 0;

    private DeviceOrientation() {
    }

    static void readOnce(Context context, Handler handler, IntConsumer onDegrees) {
        SensorManager sensors = context.getSystemService(SensorManager.class);
        Sensor accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        AtomicBoolean answered = new AtomicBoolean();
        if (accelerometer == null) {
            onDegrees.accept(UNKNOWN_FLAT);
            return;
        }
        SensorEventListener listener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (answered.compareAndSet(false, true)) {
                    sensors.unregisterListener(this);
                    onDegrees.accept(degreesFromGravity(event.values[0], event.values[1], event.values[2]));
                }
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {
            }
        };
        sensors.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI, handler);
        handler.postDelayed(() -> {
            if (answered.compareAndSet(false, true)) {
                sensors.unregisterListener(listener);
                onDegrees.accept(UNKNOWN_FLAT);
            }
        }, GIVE_UP_MS);
    }

    static int degreesFromGravity(float x, float y, float z) {
        float flippedX = -x;
        float flippedY = -y;
        float flippedZ = -z;
        float sideways = flippedX * flippedX + flippedY * flippedY;
        if (sideways * 4 < flippedZ * flippedZ) {
            return UNKNOWN_FLAT;
        }
        double angle = Math.toDegrees(Math.atan2(-flippedY, flippedX));
        int degrees = 90 - (int) Math.round(angle);
        return nearestRightAngle(degrees);
    }

    static int nearestRightAngle(int degrees) {
        int normalized = ((degrees % 360) + 360) % 360;
        return ((normalized + 45) / 90 * 90) % 360;
    }
}
