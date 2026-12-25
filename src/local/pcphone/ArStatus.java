package local.pcphone;

// AR's state (for AR vision or a figure) for status, the overlay chip and the panes. The state itself is written by CameraService and the
// AR thread, read anywhere.
final class ArStatus {

    enum Mode {
        OFF("off"), STARTING("starting"), TRACKING("tracking"), LOST("lost"), PAUSED("paused"), MOVING("moving"), UNAVAILABLE("unavailable");

        final String code;

        Mode(String code) {
            this.code = code;
        }
    }

    static final int AMBER = 0xFFFFAA00;
    static final int GREEN = 0xFF33CC33;
    static final int RED = 0xFFEE3333;
    static final String STARTING_TEXT = "AR starting \u2014 move the phone slowly";
    static final String TRACKING_TEXT = "AR tracking";
    static final String PHOTO_TEXT = "Full photo \u2014 AR paused";
    static final String MOVING_TEXT = "AR paused \u2014 moving fast";

    private static volatile Mode mode = Mode.OFF;
    private static volatile String reason = "";
    private static volatile int anchors;

    private ArStatus() {
    }

    static void set(Mode wanted, String why) {
        mode = wanted;
        reason = why == null ? "" : why;
    }

    static void anchors(int count) {
        anchors = count;
    }

    static Mode mode() {
        return mode;
    }

    static String reason() {
        return reason;
    }

    static int anchors() {
        return anchors;
    }

    // The chip while AR has a say; null when the P1 chip applies (AR off or unavailable).
    static String chip(Mode mode, String reason, int known) {
        switch (mode) {
            case STARTING:
                return STARTING_TEXT;
            case TRACKING:
                return "AR tracking \u00b7 " + known + " known";
            case LOST:
                return "AR lost \u2014 " + (reason == null || reason.isEmpty() ? "move the phone slowly" : reason);
            case PAUSED:
                return PHOTO_TEXT;
            case MOVING:
                return MOVING_TEXT;
            default:
                return null;
        }
    }

    // The chip while AR runs for a figure alone (Scan frame off): no count of known objects.
    static String figureChip(Mode mode, String reason) {
        return mode == Mode.TRACKING ? TRACKING_TEXT : chip(mode, reason, 0);
    }

    static int dot(Mode mode) {
        switch (mode) {
            case TRACKING:
                return GREEN;
            case LOST:
                return RED;
            case STARTING:
            case PAUSED:
            case MOVING:
                return AMBER;
            default:
                return 0;
        }
    }

    // ARCore's TrackingFailureReason, by name, in the user's words.
    static String lostReason(String failure) {
        if ("INSUFFICIENT_LIGHT".equals(failure)) {
            return "too dark";
        }
        if ("EXCESSIVE_MOTION".equals(failure)) {
            return "move slower";
        }
        if ("INSUFFICIENT_FEATURES".equals(failure)) {
            return "not enough detail";
        }
        if ("CAMERA_UNAVAILABLE".equals(failure)) {
            return "camera busy";
        }
        return "move the phone slowly";
    }
}
