package local.pcphone;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

// The display's rotation (Display.getRotation, in degrees), kept current by a DisplayListener so a 180 degree flip,
// which changes no screen size and so reaches no onConfigurationChanged, is seen too. The camera pictures are turned
// with it, so they stand upright on the screen the way the page is shown.
final class DisplayTurn {

    private static DisplayManager displays;
    private static DisplayManager.DisplayListener listener;
    private static volatile int degrees;

    private DisplayTurn() {
    }

    // Main thread.
    static void watch(Context context) {
        if (displays != null) {
            return;
        }
        displays = context.getApplicationContext().getSystemService(DisplayManager.class);
        if (displays == null) {
            return;
        }
        listener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
            }

            @Override
            public void onDisplayChanged(int displayId) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    read();
                }
            }
        };
        displays.registerDisplayListener(listener, new Handler(Looper.getMainLooper()));
        read();
    }

    // Main thread.
    static void unwatch() {
        if (displays != null) {
            displays.unregisterDisplayListener(listener);
            displays = null;
            listener = null;
        }
    }

    // 0, 90, 180 or 270: how far the shown page is turned counter-clockwise from the phone's natural portrait.
    static int degrees() {
        return degrees;
    }

    private static void read() {
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        int now = display == null ? 0 : display.getRotation() * 90;
        if (now != degrees) {
            AppLog.info("display rotation " + now);
        }
        degrees = now;
    }

    // The clockwise turn that makes a back camera's sensor image upright on a display turned this far (the Camera2
    // formula): sensor orientation minus display rotation.
    static int pictureTurn(int sensorOrientation, int displayDegrees) {
        return ((sensorOrientation - displayDegrees) % 360 + 360) % 360;
    }

    // The same display rotation as the quarter turn the upright picture gets beyond the natural portrait picture.
    static int shownTurn(int displayDegrees) {
        return ((360 - displayDegrees) % 360 + 360) % 360;
    }

    // A view of the portrait size turned with the display: width and height swap at 90 and 270 degrees.
    static int[] viewSize(int displayDegrees, int portraitWidth, int portraitHeight) {
        boolean sideways = displayDegrees % 180 != 0;
        return sideways ? new int[] {portraitHeight, portraitWidth} : new int[] {portraitWidth, portraitHeight};
    }
}
