package local.pcphone;

// How the camera was held for one picture (or is held now, for the overlay): the orientation matrix (device to
// world: two horizontal axes and up, see VisionOrientation), the quarter turn the upright picture got for how the
// phone was held (0, 90, 180, 270), the lens's view angle, the upright picture's size, the display rotation, and
// where the phone was (null until the app may read the location).
final class CapturePose {

    final double[] rotation;
    final int turn;
    final CameraFov fov;
    final int width;
    final int height;
    final int displayRotation;
    final GeoFix position;
    final long atMs;

    CapturePose(double[] rotation, int turn, CameraFov fov, int width, int height, int displayRotation, GeoFix position, long atMs) {
        if (rotation == null || rotation.length != 9) {
            throw new IllegalArgumentException("the rotation matrix needs 9 numbers");
        }
        this.rotation = rotation.clone();
        this.turn = ((turn % 360) + 360) % 360 / 90 * 90;
        this.fov = fov;
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.displayRotation = displayRotation;
        this.position = position;
        this.atMs = atMs;
    }

    double tanHalfWidth() {
        return fov.tanHalfWidth(width, height);
    }

    double tanHalfHeight() {
        return fov.tanHalfHeight(width, height);
    }

    static double[] fromFloats(float[] matrix) {
        double[] out = new double[9];
        for (int i = 0; i < 9; i++) {
            out[i] = matrix[i];
        }
        return out;
    }
}
