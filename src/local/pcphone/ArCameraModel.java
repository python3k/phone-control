package local.pcphone;

// A pinhole camera in shares of the picture (0..1), so it fits any picture of the same view: the focal lengths and
// principal point of ARCore's CameraIntrinsics divided by the image width and height. Sensor orientation, y down.
final class ArCameraModel {

    final double fx;
    final double fy;
    final double cx;
    final double cy;
    final int width;
    final int height;

    ArCameraModel(double fx, double fy, double cx, double cy, int width, int height) {
        this.fx = fx;
        this.fy = fy;
        this.cx = cx;
        this.cy = cy;
        this.width = width;
        this.height = height;
    }

    static ArCameraModel fromPixels(float fxPixels, float fyPixels, float cxPixels, float cyPixels, int width, int height) {
        return new ArCameraModel(fxPixels / width, fyPixels / height, cxPixels / width, cyPixels / height, width, height);
    }

    double tanHalfLong() {
        return width >= height ? 0.5 / fx : 0.5 / fy;
    }
}
