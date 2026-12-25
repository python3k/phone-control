package local.pcphone;

// 3DoF placement: the phone only turns, from one spot. A picture point becomes a direction through the pinhole model
// (view angle from CameraFov), the quarter turn of the upright picture and the rotation-vector matrix; a direction
// goes back the same way for another orientation. Accurate while the user stays put; walking or moving sideways makes
// placements drift, since distance is unknown.
final class StationaryPlacement implements ObjectPlacement {

    static final String NAME = "stationary-3dof";
    private static final double IN_FRONT = 1e-3;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Sighting sight(VisionBox box, CapturePose pose) {
        double cx = box.centreX();
        double cy = box.centreY();
        return new Sighting(direction(cx, cy, pose), direction(cx + box.w / 2, cy, pose), direction(cx, cy + box.h / 2, pose));
    }

    @Override
    public VisionBox place(Sighting sighting, CapturePose view) {
        double[] centre = point(sighting.centre, view);
        double[] right = point(sighting.right, view);
        double[] down = point(sighting.down, view);
        if (centre == null || right == null || down == null) {
            return null;
        }
        if (centre[0] < 0 || centre[0] > 1 || centre[1] < 0 || centre[1] > 1) {
            return null;
        }
        double halfWidth = Math.abs(right[0] - centre[0]) + Math.abs(down[0] - centre[0]);
        double halfHeight = Math.abs(right[1] - centre[1]) + Math.abs(down[1] - centre[1]);
        return new VisionBox(centre[0] - halfWidth, centre[1] - halfHeight, 2 * halfWidth, 2 * halfHeight);
    }

    // Picture point (0..1 of the upright picture) to a world direction.
    static double[] direction(double x, double y, CapturePose pose) {
        double across = (2 * x - 1) * pose.tanHalfWidth();
        double downward = (2 * y - 1) * pose.tanHalfHeight();
        double[] portrait = uprightToPortrait(across, downward, pose.turn);
        double[] device = {portrait[0], -portrait[1], -1};
        return Vectors.unit(Vectors.times(pose.rotation, device));
    }

    // World direction to a picture point, or null when it lies behind the camera.
    static double[] point(double[] world, CapturePose pose) {
        double[] device = Vectors.transposedTimes(pose.rotation, world);
        if (device[2] > -IN_FRONT) {
            return null;
        }
        double across = device[0] / -device[2];
        double downward = device[1] / device[2];
        double[] upright = portraitToUpright(across, downward, pose.turn);
        return new double[] {(upright[0] / pose.tanHalfWidth() + 1) / 2, (upright[1] / pose.tanHalfHeight() + 1) / 2};
    }

    // The upright picture is the portrait picture turned clockwise by turn degrees; undo that with quarter turns
    // counter-clockwise, (x, y) -> (y, -x) in picture axes (y down).
    private static double[] uprightToPortrait(double x, double y, int turn) {
        double px = x;
        double py = y;
        for (int quarter = 0; quarter < turn / 90; quarter++) {
            double keep = px;
            px = py;
            py = -keep;
        }
        return new double[] {px, py};
    }

    private static double[] portraitToUpright(double x, double y, int turn) {
        double ux = x;
        double uy = y;
        for (int quarter = 0; quarter < turn / 90; quarter++) {
            double keep = ux;
            ux = -uy;
            uy = keep;
        }
        return new double[] {ux, uy};
    }
}
