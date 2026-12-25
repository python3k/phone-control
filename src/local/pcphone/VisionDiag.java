package local.pcphone;

import java.util.Locale;

// Compact "vision diag" log lines to check the overlay against what the phone did: where the camera looked (forward =
// minus device z in the world, as yaw/pitch), which way the phone's top pointed (device y in the world), the quarter
// turn and the display rotation, and where the first known object lands in the current view.
final class VisionDiag {

    static final String PREFIX = "vision diag ";
    static final long VIEW_EVERY_MS = 1000;

    private VisionDiag() {
    }

    static String picture(long id, VisionKind kind, double[] rotation, int turn, int displayRotation, String sensor) {
        return PREFIX + "picture id=" + id + " kind=" + kind.code + " "
            + (rotation == null ? "pose=none (sensor not settled) turn=" + turn + " disp=" + displayRotation + " sensor=" + sensor
                : pose(rotation, turn, displayRotation, sensor));
    }

    static String view(double[] rotation, int turn, int displayRotation, String sensor, int placed, int stored, VisionObject first,
                       CapturePose view) {
        if (rotation == null) {
            return PREFIX + "view pose=none sensor=" + sensor + " placed=" + placed + "/" + stored;
        }
        return PREFIX + "view " + pose(rotation, turn, displayRotation, sensor) + " placed=" + placed + "/" + stored
            + " first=" + first(first, view);
    }

    // "vision diag ar placed=a/b first=(x,y) pose=x,y,z": anchored objects in view, the first one's box centre and
    // where the camera is in the AR world.
    static String ar(int placed, int stored, VisionBox first, float[] position) {
        return PREFIX + "ar placed=" + placed + "/" + stored
            + " first=" + (first == null ? "none" : "(" + f2(first.centreX()) + "," + f2(first.centreY()) + ")")
            + " pose=" + f2(position[0]) + "," + f2(position[1]) + "," + f2(position[2]);
    }

    static String pose(double[] r, int turn, int displayRotation, String sensor) {
        return "turn=" + turn + " disp=" + displayRotation + " fwd=" + direction(new double[] {-r[2], -r[5], -r[8]})
            + " up=(" + f2(r[1]) + "," + f2(r[4]) + "," + f2(r[7]) + ") sensor=" + sensor;
    }

    // yaw/pitch in degrees, yaw 0 along world y, 90 along world x
    static String direction(double[] world) {
        double[] unit = Vectors.unit(world);
        double yaw = Math.toDegrees(Math.atan2(unit[0], unit[1]));
        double pitch = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, unit[2]))));
        return f1(yaw < 0 ? yaw + 360 : yaw) + "/" + f1(pitch);
    }

    static String first(VisionObject object, CapturePose view) {
        if (object == null || object.sighting == null) {
            return "none";
        }
        String seen = " dir=" + direction(object.sighting.centre);
        double[] point = StationaryPlacement.point(object.sighting.centre, view);
        if (point == null) {
            return "behind" + seen;
        }
        boolean inside = point[0] >= 0 && point[0] <= 1 && point[1] >= 0 && point[1] <= 1;
        return (inside ? "" : "outside") + "(" + f2(point[0]) + "," + f2(point[1]) + ")" + seen;
    }

    private static String f1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String f2(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
