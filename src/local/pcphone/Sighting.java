package local.pcphone;

// Where an object was seen, as directions in the world frame (east, north, up unit vectors): its centre, the middle of
// its right edge and the middle of its bottom edge. Yaw (0 = north, 90 = east), pitch and the angular size follow
// from them. Stationary placement (3DoF) needs only these; distance and seenFrom are for a later placement that knows
// where the phone is.
final class Sighting {

    final double[] centre;
    final double[] right;
    final double[] down;

    Sighting(double[] centre, double[] right, double[] down) {
        this.centre = Vectors.unit(centre);
        this.right = Vectors.unit(right);
        this.down = Vectors.unit(down);
    }

    double yawDegrees() {
        double yaw = Math.toDegrees(Math.atan2(centre[0], centre[1]));
        return yaw < 0 ? yaw + 360 : yaw;
    }

    double pitchDegrees() {
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, centre[2]))));
    }

    double widthDegrees() {
        return 2 * Vectors.angleDegrees(centre, right);
    }

    double heightDegrees() {
        return 2 * Vectors.angleDegrees(centre, down);
    }

    double sizeDegrees() {
        return Math.max(widthDegrees(), heightDegrees());
    }

    // The running mean of this sighting (weight sightings already merged) and a new one.
    Sighting blend(Sighting next, int weight) {
        return new Sighting(Vectors.mean(centre, next.centre, weight), Vectors.mean(right, next.right, weight), Vectors.mean(down, next.down, weight));
    }
}
