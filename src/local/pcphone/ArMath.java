package local.pcphone;

import java.util.Arrays;

// The maths of AR anchoring, without ARCore types. Poses are ARCore's 4x4 column-major matrices (Pose.toMatrix): the
// camera looks down -z, x right and y up along the sensor's own readout. Picture points are shares (0..1) of the
// sensor image (y down) or of the upright picture, which is the sensor image turned clockwise by turn degrees.
final class ArMath {

    static final double IN_FRONT_M = 0.05;
    static final int MIN_DEPTH_SAMPLES = 5;
    static final int BOX_GRID = 15;

    private ArMath() {
    }

    static double[] uprightToSensor(double x, double y, int turn) {
        switch (((turn % 360) + 360) % 360) {
            case 90:
                return new double[] {y, 1 - x};
            case 180:
                return new double[] {1 - x, 1 - y};
            case 270:
                return new double[] {1 - y, x};
            default:
                return new double[] {x, y};
        }
    }

    static double[] sensorToUpright(double x, double y, int turn) {
        switch (((turn % 360) + 360) % 360) {
            case 90:
                return new double[] {1 - y, x};
            case 180:
                return new double[] {1 - x, 1 - y};
            case 270:
                return new double[] {y, 1 - x};
            default:
                return new double[] {x, y};
        }
    }

    // The point at depthM in front of the camera plane (ARCore depth is along the optical axis), in world space.
    static float[] unproject(double sx, double sy, double depthM, ArCameraModel model, float[] pose) {
        float[] camera = {
            (float) ((sx - model.cx) / model.fx * depthM),
            (float) (-(sy - model.cy) / model.fy * depthM),
            (float) -depthM
        };
        return transform(pose, camera);
    }

    // The optical-axis depth that puts the picture point distanceM away from the camera along its ray.
    static double depthAlongRay(double sx, double sy, double distanceM, ArCameraModel model) {
        double across = (sx - model.cx) / model.fx;
        double down = (sy - model.cy) / model.fy;
        return distanceM / Math.sqrt(1 + across * across + down * down);
    }

    // Sensor picture point of a world point, or null when it lies behind (or almost at) the camera.
    static double[] project(float[] world, ArCameraModel model, float[] pose) {
        float[] camera = inverseTransform(pose, world);
        if (camera[2] > -IN_FRONT_M) {
            return null;
        }
        double depth = -camera[2];
        return new double[] {model.cx + model.fx * camera[0] / depth, model.cy - model.fy * camera[1] / depth};
    }

    static float[] transform(float[] m, float[] p) {
        return new float[] {
            m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12],
            m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13],
            m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14]
        };
    }

    // Rigid inverse: the rotation transposed applied to the point minus the translation.
    static float[] inverseTransform(float[] m, float[] p) {
        float dx = p[0] - m[12];
        float dy = p[1] - m[13];
        float dz = p[2] - m[14];
        return new float[] {
            m[0] * dx + m[1] * dy + m[2] * dz,
            m[4] * dx + m[5] * dy + m[6] * dz,
            m[8] * dx + m[9] * dy + m[10] * dz
        };
    }

    static float[] translation(float[] m) {
        return new float[] {m[12], m[13], m[14]};
    }

    // Median depth in metres of the valid (non-zero) millimetre samples around a sensor point; 0 when too few.
    static float medianDepthM(short[] millimetres, int width, int height, double sx, double sy, int radius) {
        int column = clamp((int) Math.floor(sx * width), width);
        int row = clamp((int) Math.floor(sy * height), height);
        int[] found = new int[(2 * radius + 1) * (2 * radius + 1)];
        int count = 0;
        for (int y = Math.max(0, row - radius); y <= Math.min(height - 1, row + radius); y++) {
            for (int x = Math.max(0, column - radius); x <= Math.min(width - 1, column + radius); x++) {
                int value = millimetres[y * width + x] & 0xFFFF;
                if (value > 0) {
                    found[count++] = value;
                }
            }
        }
        return median(found, count);
    }

    // Median depth in metres over a grid inside a sensor rectangle; 0 when too few valid samples.
    static float medianDepthInBoxM(short[] millimetres, int width, int height, double left, double top, double right, double bottom) {
        int[] found = new int[BOX_GRID * BOX_GRID];
        int count = 0;
        for (int i = 0; i < BOX_GRID; i++) {
            double sy = top + (bottom - top) * (i + 0.5) / BOX_GRID;
            for (int j = 0; j < BOX_GRID; j++) {
                double sx = left + (right - left) * (j + 0.5) / BOX_GRID;
                int value = millimetres[clamp((int) Math.floor(sy * height), height) * width + clamp((int) Math.floor(sx * width), width)] & 0xFFFF;
                if (value > 0) {
                    found[count++] = value;
                }
            }
        }
        return median(found, count);
    }

    private static float median(int[] values, int count) {
        if (count < MIN_DEPTH_SAMPLES) {
            return 0f;
        }
        int[] sorted = Arrays.copyOf(values, count);
        Arrays.sort(sorted);
        return sorted[count / 2] / 1000f;
    }

    private static int clamp(int value, int size) {
        return Math.max(0, Math.min(size - 1, value));
    }
}
