package local.pcphone;

// How far the camera pane's button icons turn to stay upright as the phone turns, like a camera app: the phone's turn
// (OrientationEventListener degrees, clockwise from its natural position) snapped to a quarter, kept until the phone
// is HYSTERESIS_DEG past the halfway mark, so it does not flicker near 45 degrees. The page itself does not re-layout.
final class IconTurn {

    static final int HYSTERESIS_DEG = 30;
    static final int UNKNOWN = -1;

    private IconTurn() {
    }

    // The quarter the phone is turned to (0, 90, 180 or 270), given the quarter it was at; unknown keeps it.
    static int snapped(int current, int degrees) {
        if (degrees == UNKNOWN) {
            return current;
        }
        int sensed = ((degrees % 360) + 360) % 360;
        if (Math.abs(shortest(current, sensed)) <= 45 + HYSTERESIS_DEG) {
            return current;
        }
        return ((sensed + 45) / 90 * 90) % 360;
    }

    // The icons' rotation (clockwise, as View.setRotation) that undoes the phone's turn left over after the display's
    // own rotation (0 with the page held in portrait).
    static int iconDegrees(int phoneQuarter, int displayDegrees) {
        return (720 - phoneQuarter - displayDegrees) % 360;
    }

    // The signed step from one angle to another the short way round, -180 (exclusive) to 180.
    static int shortest(int from, int to) {
        int step = (((to - from) % 360) + 540) % 360 - 180;
        return step == -180 ? 180 : step;
    }
}
