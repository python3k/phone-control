package local.pcphone;

// 6DoF placement with ARCore. A box from the AI becomes three world points (centre, right edge, bottom edge) through
// the pose, camera model and depth stored with its picture; they go back into any later view through that view's pose.
// The objects must stay put: a moving object keeps its anchor where it was seen.
final class ArPlacement {

    static final String NAME = "arcore-6dof";
    static final double FALLBACK_DISTANCE_M = 2.0;
    static final int DEPTH_WINDOW = 2;

    static final class Request {
        final float[] points;
        final double depthM;
        final boolean approx;

        Request(float[] points, double depthM, boolean approx) {
            this.points = points;
            this.depthM = depthM;
            this.approx = approx;
        }
    }

    private ArPlacement() {
    }

    static Request anchorRequest(VisionBox box, ArCapture capture) {
        double[] centre = ArMath.uprightToSensor(box.centreX(), box.centreY(), capture.turn);
        double[] right = ArMath.uprightToSensor(box.centreX() + box.w / 2, box.centreY(), capture.turn);
        double[] down = ArMath.uprightToSensor(box.centreX(), box.centreY() + box.h / 2, capture.turn);
        double depth = depthAt(box, centre, capture);
        boolean approx = depth <= 0;
        if (approx) {
            depth = ArMath.depthAlongRay(centre[0], centre[1], FALLBACK_DISTANCE_M, capture.model);
        }
        float[] points = new float[9];
        put(points, 0, ArMath.unproject(centre[0], centre[1], depth, capture.model, capture.pose));
        put(points, 3, ArMath.unproject(right[0], right[1], depth, capture.model, capture.pose));
        put(points, 6, ArMath.unproject(down[0], down[1], depth, capture.model, capture.pose));
        return new Request(points, depth, approx);
    }

    // The box of an anchored object in an upright picture with this pose, model and turn; null when its centre is
    // behind the camera or outside the picture.
    static VisionBox place(float[] points, float[] pose, ArCameraModel model, int turn) {
        double[] centre = uprightPoint(points, 0, pose, model, turn);
        double[] right = uprightPoint(points, 3, pose, model, turn);
        double[] down = uprightPoint(points, 6, pose, model, turn);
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

    static VisionBox place(float[] points, ArView view) {
        return place(points, view.pose, view.model, view.turn);
    }

    static VisionBox place(float[] points, ArCapture capture) {
        return place(points, capture.pose, capture.model, capture.turn);
    }

    private static double depthAt(VisionBox box, double[] centre, ArCapture capture) {
        if (capture.depth == null) {
            return 0;
        }
        double near = capture.depthCrop.medianM(capture.depth, capture.depthWidth, capture.depthHeight, centre[0], centre[1], DEPTH_WINDOW);
        if (near > 0) {
            return near;
        }
        double[] a = ArMath.uprightToSensor(box.x, box.y, capture.turn);
        double[] b = ArMath.uprightToSensor(box.x + box.w, box.y + box.h, capture.turn);
        return capture.depthCrop.medianInBoxM(capture.depth, capture.depthWidth, capture.depthHeight,
            Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1]));
    }

    private static double[] uprightPoint(float[] points, int at, float[] pose, ArCameraModel model, int turn) {
        double[] sensor = ArMath.project(new float[] {points[at], points[at + 1], points[at + 2]}, model, pose);
        return sensor == null ? null : ArMath.sensorToUpright(sensor[0], sensor[1], turn);
    }

    private static void put(float[] into, int at, float[] point) {
        into[at] = point[0];
        into[at + 1] = point[1];
        into[at + 2] = point[2];
    }
}
