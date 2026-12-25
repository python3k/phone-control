package local.pcphone;

import android.content.Context;

import com.google.ar.core.ArCoreApk;

final class ArSupport {

    private ArSupport() {
    }

    // null when ARCore can run (or is still being checked); otherwise why AR vision cannot be switched on.
    static String unavailableReason(Context context) {
        try {
            ArCoreApk.Availability availability = ArCoreApk.getInstance().checkAvailability(context);
            if (availability == ArCoreApk.Availability.SUPPORTED_INSTALLED || availability.isTransient()) {
                return null;
            }
            if (availability == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED || availability == ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD) {
                return "Google Play Services for AR is missing or too old";
            }
            return "This phone does not support ARCore";
        } catch (Throwable problem) {
            return "ARCore could not be checked: " + problem.getClass().getSimpleName();
        }
    }
}
