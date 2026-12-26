package local.pcphone;

// The maths of drawing AR with OpenGL, without Android types. Matrices are 4x4 column-major, as OpenGL and ARCore keep
// them. The picture is the upright camera picture (the sensor image turned clockwise by turn degrees); its NDC run
// -1..1 across it, y up. A surface holds the picture at its fit (PictureFit, zoom included), so the camera, the
// figures and the Canvas overlays all land on the same pixels.
final class GlGeometry {

    static final float NEAR_M = 0.05f;
    static final float FAR_M = 100f;

    private GlGeometry() {
    }

    // The display rotation (0, 90, 180, 270 degrees) that makes ARCore turn the picture by turn: ARCore turns the
    // back camera's image by the sensor orientation minus the display rotation.
    static int turnForDisplay(int sensorOrientation, int displayRotationDegrees) {
        return ((sensorOrientation - displayRotationDegrees) % 360 + 360) % 360;
    }

    // The upright picture's width and height for an image of this size turned by turn.
    static int[] uprightSize(int imageWidth, int imageHeight, int turn) {
        boolean sideways = turn % 180 != 0;
        return sideways ? new int[] {imageHeight, imageWidth} : new int[] {imageWidth, imageHeight};
    }

    // Takes picture NDC to surface NDC for a picture drawn at fit inside a surface of this size.
    static float[] pictureToSurface(PictureFit fit, int surfaceWidth, int surfaceHeight) {
        float[] m = identity();
        m[0] = fit.width / surfaceWidth;
        m[5] = fit.height / surfaceHeight;
        m[12] = (2 * fit.left + fit.width) / surfaceWidth - 1;
        m[13] = 1 - (2 * fit.top + fit.height) / surfaceHeight;
        return m;
    }

    // A pinhole projection of the camera model (sensor orientation, camera looking down -z) onto sensor-image NDC.
    static float[] sensorProjection(ArCameraModel model, float near, float far) {
        float[] m = new float[16];
        m[0] = (float) (2 * model.fx);
        m[5] = (float) (2 * model.fy);
        m[8] = (float) (1 - 2 * model.cx);
        m[9] = (float) (2 * model.cy - 1);
        m[10] = -(far + near) / (far - near);
        m[11] = -1;
        m[14] = -2 * far * near / (far - near);
        return m;
    }

    // Turns sensor-image NDC into upright-picture NDC (clockwise by turn degrees).
    static float[] turnNdc(int turn) {
        float[] m = identity();
        switch (((turn % 360) + 360) % 360) {
            case 90:
                m[0] = 0;
                m[1] = -1;
                m[4] = 1;
                m[5] = 0;
                break;
            case 180:
                m[0] = -1;
                m[5] = -1;
                break;
            case 270:
                m[0] = 0;
                m[1] = 1;
                m[4] = -1;
                m[5] = 0;
                break;
            default:
                break;
        }
        return m;
    }

    // World to upright-picture clip space from the camera's own pose (Pose.toMatrix) and model: the same projection the
    // Canvas overlay uses (ArMath.project, then the upright turn).
    static float[] modelViewProjection(float[] pose, ArCameraModel model, int turn) {
        return multiply(multiply(turnNdc(turn), sensorProjection(model, NEAR_M, FAR_M)), rigidInverse(pose));
    }

    // Upright picture shares (0..1, y down) of a world point through a world-to-clip matrix; null behind the camera.
    static double[] shares(float[] clipFromWorld, float[] world) {
        float[] clip = apply(clipFromWorld, world[0], world[1], world[2], 1);
        if (clip[3] <= ArMath.IN_FRONT_M) {
            return null;
        }
        return new double[] {(clip[0] / clip[3] + 1) / 2, (1 - clip[1] / clip[3]) / 2};
    }

    // The four corners of an upright billboard standing on feet, facing the camera across the ground (world y up):
    // bottom left, bottom right, top left, top right, 3 floats each, written into out.
    static void billboardCorners(float[] feet, float[] camera, float heightM, float widthM, float[] out) {
        float towardX = camera[0] - feet[0];
        float towardZ = camera[2] - feet[2];
        float length = (float) Math.sqrt(towardX * towardX + towardZ * towardZ);
        float rightX = length < 1e-4f ? 1 : towardZ / length;
        float rightZ = length < 1e-4f ? 0 : -towardX / length;
        float halfX = rightX * widthM / 2;
        float halfZ = rightZ * widthM / 2;
        corner(out, 0, feet[0] - halfX, feet[1], feet[2] - halfZ);
        corner(out, 3, feet[0] + halfX, feet[1], feet[2] + halfZ);
        corner(out, 6, feet[0] - halfX, feet[1] + heightM, feet[2] - halfZ);
        corner(out, 9, feet[0] + halfX, feet[1] + heightM, feet[2] + halfZ);
    }

    // The largest gap between two point lists of the same length.
    static float largestGap(float[] a, float[] b) {
        float gap = 0;
        for (int i = 0; i < a.length; i++) {
            gap = Math.max(gap, Math.abs(a[i] - b[i]));
        }
        return gap;
    }

    static float[] identity() {
        float[] m = new float[16];
        m[0] = 1;
        m[5] = 1;
        m[10] = 1;
        m[15] = 1;
        return m;
    }

    static float[] multiply(float[] a, float[] b) {
        float[] out = new float[16];
        multiplyInto(out, a, b);
        return out;
    }

    // out = a * b; out must not be a or b.
    static void multiplyInto(float[] out, float[] a, float[] b) {
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[column * 4 + k];
                }
                out[column * 4 + row] = sum;
            }
        }
    }

    static float[] apply(float[] m, float x, float y, float z, float w) {
        return new float[] {
            m[0] * x + m[4] * y + m[8] * z + m[12] * w,
            m[1] * x + m[5] * y + m[9] * z + m[13] * w,
            m[2] * x + m[6] * y + m[10] * z + m[14] * w,
            m[3] * x + m[7] * y + m[11] * z + m[15] * w
        };
    }

    // The inverse of a rotation plus translation: the view matrix of a camera pose.
    static float[] rigidInverse(float[] pose) {
        float[] m = identity();
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                m[column * 4 + row] = pose[row * 4 + column];
            }
        }
        for (int row = 0; row < 3; row++) {
            m[12 + row] = -(m[row] * pose[12] + m[4 + row] * pose[13] + m[8 + row] * pose[14]);
        }
        return m;
    }

    private static void corner(float[] out, int at, float x, float y, float z) {
        out[at] = x;
        out[at + 1] = y;
        out[at + 2] = z;
    }
}
