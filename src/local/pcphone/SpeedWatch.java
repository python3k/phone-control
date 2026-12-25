package local.pcphone;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;

import java.util.function.DoubleConsumer;

// GPS speed for AR vision's auto-pause. The app asks for no location permission, so this runs only if one is ever
// granted; without it the AR pose speed alone decides.
final class SpeedWatch {

    private static final long EVERY_MS = 1000;
    private static boolean missingLogged;

    private final Context context;
    private final DoubleConsumer onSpeed;
    private LocationListener listener;

    SpeedWatch(Context context, DoubleConsumer onSpeed) {
        this.context = context;
        this.onSpeed = onSpeed;
    }

    void start() {
        if (listener != null) {
            return;
        }
        boolean allowed = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!allowed) {
            if (!missingLogged) {
                missingLogged = true;
                AppLog.info("ar speed watch: no location permission, GPS speed skipped (AR pose speed still checked)");
            }
            return;
        }
        LocationListener wanted = location -> {
            if (location.hasSpeed()) {
                onSpeed.accept(location.getSpeed());
            }
        };
        try {
            context.getSystemService(LocationManager.class).requestLocationUpdates(LocationManager.GPS_PROVIDER, EVERY_MS, 0f, wanted, Looper.getMainLooper());
            listener = wanted;
            AppLog.info("ar speed watch: GPS speed on");
        } catch (SecurityException | IllegalArgumentException problem) {
            AppLog.info("ar speed watch: GPS speed unavailable: " + problem.getClass().getSimpleName());
        }
    }

    void stop() {
        if (listener == null) {
            return;
        }
        context.getSystemService(LocationManager.class).removeUpdates(listener);
        listener = null;
    }
}
