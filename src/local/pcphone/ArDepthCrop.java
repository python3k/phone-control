package local.pcphone;

import java.util.Locale;

// Where a point of the CPU image (sensor shares) lies in ARCore's depth image (shares). The depth image matches the GPU
// texture, not the CPU image: when their shapes differ (a 4:3 image, a 16:9 texture) it covers only a crop of the CPU
// image. ARCore gives the CPU image's corners in the texture (IMAGE_NORMALIZED to TEXTURE_NORMALIZED); the mapping is
// affine, so three corners fix it and values given at a sprite's corners still interpolate exactly.
final class ArDepthCrop {

    static final ArDepthCrop WHOLE = new ArDepthCrop(0, 0, 1, 0, 0, 1);

    private final double originX;
    private final double originY;
    private final double acrossX;
    private final double acrossY;
    private final double downX;
    private final double downY;

    private ArDepthCrop(double originX, double originY, double acrossX, double acrossY, double downX, double downY) {
        this.originX = originX;
        this.originY = originY;
        this.acrossX = acrossX;
        this.acrossY = acrossY;
        this.downX = downX;
        this.downY = downY;
    }

    // From the CPU image's corners (0,0), (1,0), (0,1), (1,1) in texture shares, x and y each; WHOLE when they are
    // missing or degenerate.
    static ArDepthCrop fromImageCornersInTexture(float[] corners) {
        if (corners == null || corners.length < 6) {
            return WHOLE;
        }
        double acrossX = corners[2] - corners[0];
        double acrossY = corners[3] - corners[1];
        double downX = corners[4] - corners[0];
        double downY = corners[5] - corners[1];
        if (!(Math.abs(acrossX * downY - downX * acrossY) > 1e-9)) {
            return WHOLE;
        }
        return new ArDepthCrop(corners[0], corners[1], acrossX, acrossY, downX, downY);
    }

    double[] of(double sensorX, double sensorY) {
        return new double[] {originX + sensorX * acrossX + sensorY * downX, originY + sensorX * acrossY + sensorY * downY};
    }

    static boolean inside(double[] depthShare) {
        return depthShare[0] >= 0 && depthShare[0] <= 1 && depthShare[1] >= 0 && depthShare[1] <= 1;
    }

    // ArMath.medianDepthM at a sensor point; 0 when the point lies outside the depth image.
    float medianM(short[] millimetres, int width, int height, double sensorX, double sensorY, int radius) {
        double[] at = of(sensorX, sensorY);
        return inside(at) ? ArMath.medianDepthM(millimetres, width, height, at[0], at[1], radius) : 0f;
    }

    // ArMath.medianDepthInBoxM over a sensor rectangle, cut to the depth image; 0 when nothing of it lies inside.
    float medianInBoxM(short[] millimetres, int width, int height, double left, double top, double right, double bottom) {
        double[] a = of(left, top);
        double[] b = of(right, bottom);
        double boxLeft = Math.max(0, Math.min(a[0], b[0]));
        double boxTop = Math.max(0, Math.min(a[1], b[1]));
        double boxRight = Math.min(1, Math.max(a[0], b[0]));
        double boxBottom = Math.min(1, Math.max(a[1], b[1]));
        if (!(boxRight > boxLeft && boxBottom > boxTop)) {
            return 0f;
        }
        return ArMath.medianDepthInBoxM(millimetres, width, height, boxLeft, boxTop, boxRight, boxBottom);
    }

    // The sensor rectangle the depth image covers, for the log.
    String describe() {
        double[] sensorAtOrigin = toSensor(0, 0);
        double[] sensorAtEnd = toSensor(1, 1);
        return String.format(Locale.ROOT, "sensor %.3f,%.3f-%.3f,%.3f",
            Math.min(sensorAtOrigin[0], sensorAtEnd[0]), Math.min(sensorAtOrigin[1], sensorAtEnd[1]),
            Math.max(sensorAtOrigin[0], sensorAtEnd[0]), Math.max(sensorAtOrigin[1], sensorAtEnd[1]));
    }

    private double[] toSensor(double depthX, double depthY) {
        double determinant = acrossX * downY - downX * acrossY;
        double dx = depthX - originX;
        double dy = depthY - originY;
        return new double[] {(dx * downY - downX * dy) / determinant, (acrossX * dy - dx * acrossY) / determinant};
    }
}
