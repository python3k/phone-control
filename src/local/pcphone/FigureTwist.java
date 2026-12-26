package local.pcphone;

// A two-finger twist while a figure is being placed leans it in the picture around its feet: the lean follows the
// change of the angle of the line between the two fingers since the second finger came down, kept within -180..180
// and pulled to 0 and +-90 degrees when within SNAP_DEGREES of them. It runs together with the pinch (FigurePinch).
final class FigureTwist {

    static final double SNAP_DEGREES = 5;
    private static final double[] SNAPS = {-90, 0, 90};

    private double startLean;
    private double startAngle;
    private boolean active;

    void start(double leanDegrees, double fingerAngleDegrees) {
        startLean = leanDegrees;
        startAngle = fingerAngleDegrees;
        active = true;
    }

    boolean active() {
        return active;
    }

    double leanFor(double fingerAngleDegrees) {
        return snap(wrap(startLean + wrap(fingerAngleDegrees - startAngle)));
    }

    // true when a twist of the figure ended
    boolean end() {
        boolean was = active;
        active = false;
        return was;
    }

    // The angle of the line from the first finger to the second, in screen degrees (y down, so clockwise grows).
    static double fingerAngle(double x0, double y0, double x1, double y1) {
        return Math.toDegrees(Math.atan2(y1 - y0, x1 - x0));
    }

    // Any angle as -180 (exclusive) to 180 degrees.
    static double wrap(double degrees) {
        if (Double.isNaN(degrees)) {
            return 0;
        }
        double wrapped = ((degrees + 180) % 360 + 360) % 360 - 180;
        return wrapped == -180 ? 180 : wrapped;
    }

    static double snap(double degrees) {
        for (double target : SNAPS) {
            if (Math.abs(degrees - target) <= SNAP_DEGREES) {
                return target;
            }
        }
        return degrees;
    }

    // The pinch label with the lean: "1.7 m · 35°".
    static String label(double metres, double leanDegrees) {
        return FigurePinch.label(metres) + String.format(java.util.Locale.ROOT, " \u00b7 %d\u00b0", Math.round(leanDegrees));
    }
}
