package local.pcphone;

// A two-finger twist on a placed figure that is not being moved turns it around its vertical axis (yaw), as in
// Scene Viewer: the yaw follows the change of the angle of the line between the two fingers. Twisting clockwise on the
// screen turns the figure clockwise seen from above (its near side moves to the left), one degree per degree. The twist
// waits in a dead zone of DEAD_ZONE_DEGREES first, so a plain pinch (zoom) never turns a figure; once past it the yaw
// follows the fingers from there, without a jump. The angle is followed step by step, so a twist may go past +-180 and
// keep turning. The yaw is the figure's own turn (0..360) on top of the direction it faced when placed (toward the
// camera), so views mode picks its view at the camera's angle minus that turn, and a live mesh or splat turns with it.
// The yellow turn handle beside the placing dot does the same by a press and a sideways slide (yawForDrag). Only 3D
// figures turn (NpcFigure.threeD).
final class FigureYaw {

    static final double DEAD_ZONE_DEGREES = 5;
    // The turn button: a drag across the whole screen width turns the figure once around.
    static final double DRAG_DEGREES_PER_WIDTH = 360;

    private long id;
    private double startYaw;
    private double lastAngle;
    private double turned;
    private double yaw;
    private boolean active;
    private boolean committed;

    void start(long figureId, double yawDegrees, double fingerAngleDegrees) {
        id = figureId;
        startYaw = wrap360(yawDegrees);
        yaw = startYaw;
        lastAngle = fingerAngleDegrees;
        turned = 0;
        active = true;
        committed = false;
    }

    boolean active() {
        return active;
    }

    // True once the twist went past the dead zone: the figure turns.
    boolean committed() {
        return committed;
    }

    long id() {
        return id;
    }

    // The figure's yaw for the fingers' angle now (FigureTwist.fingerAngle, clockwise grows).
    double yawFor(double fingerAngleDegrees) {
        if (!active) {
            return yaw;
        }
        turned += FigureTwist.wrap(fingerAngleDegrees - lastAngle);
        lastAngle = fingerAngleDegrees;
        if (!committed) {
            if (Math.abs(turned) < DEAD_ZONE_DEGREES) {
                return yaw;
            }
            committed = true;
            turned = 0;
        }
        yaw = wrap360(startYaw - turned);
        return yaw;
    }

    // True when a twist turned the figure and ends here (log it).
    boolean end() {
        boolean was = active && committed;
        active = false;
        committed = false;
        return was;
    }

    // Any angle as 0 (inclusive) to 360 (exclusive) degrees.
    static double wrap360(double degrees) {
        if (Double.isNaN(degrees) || Double.isInfinite(degrees)) {
            return 0;
        }
        double wrapped = (degrees % 360 + 360) % 360;
        return wrapped >= 360 ? 0 : wrapped;
    }

    // Views mode: the angle of the camera around the figure, from its placed front, less the figure's yaw.
    static double viewAzimuth(double cameraFromFront, double yawDegrees) {
        return wrap360(cameraFromFront - yawDegrees);
    }

    // Live mesh and splat: the direction the figure's front faces, from where it faced when placed plus its yaw.
    static double facing(double frontAzimuth, double yawDegrees) {
        return frontAzimuth + yawDegrees;
    }

    // A turned figure that is moved keeps facing the same way in the world: its new placed front (toward the camera
    // at the move) gets the yaw that keeps front plus yaw where it was.
    static double yawAfterMove(double oldFront, double oldYaw, double newFront) {
        return wrap360(oldFront + oldYaw - newFront);
    }

    // The turn button: the yaw after a sideways drag of dragPx (right positive) on a screen widthPx wide, from the yaw
    // at the press. A drag to the right turns the figure clockwise seen from above, as a clockwise twist does.
    static double yawForDrag(double startYaw, double dragPx, double widthPx) {
        if (!(widthPx > 0)) {
            return wrap360(startYaw);
        }
        return wrap360(startYaw - dragPx / widthPx * DRAG_DEGREES_PER_WIDTH);
    }

    // The pane's label while turning: "turn 45°".
    static String label(double yawDegrees) {
        return String.format(java.util.Locale.ROOT, "turn %d\u00b0", Math.round(wrap360(yawDegrees)) % 360);
    }
}
