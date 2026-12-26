package local.pcphone;

import java.util.Arrays;
import java.util.Locale;

// Hiding the parts of a figure behind real surfaces, from ARCore's depth image (millimetres along the optical axis, 0
// where unknown, the view of the GPU texture: ArDepthCrop maps CPU image points into it). A figure pixel shows fully
// while the real surface there lies no more than the tolerance (TOLERANCE_M, or TOLERANCE_SHARE of the figure's depth
// when that is more) in front of it, fades out over the next FADE_M and is hidden beyond; unknown depth hides nothing.
// The figure program runs the same formula on the GPU, averaged over the 3x3 depth samples around the pixel (weights
// 1 2 1) so edges are soft.
final class ArOcclusion {

    static final double TOLERANCE_M = 0.05;
    static final double TOLERANCE_SHARE = 0.01;
    static final double FADE_M = 0.08;
    static final int PROBE_GRID = 5;

    private ArOcclusion() {
    }

    // How much of a figure pixel at figureM shows over a real surface at realM (both optical-axis metres): 0..1.
    static double visibility(double realM, double figureM) {
        if (!(realM > 0)) {
            return 1;
        }
        return clamp((realM - figureM + toleranceM(figureM) + FADE_M) / FADE_M);
    }

    static double toleranceM(double figureM) {
        return Math.max(TOLERANCE_M, TOLERANCE_SHARE * figureM);
    }

    // A depth sample's two bytes (low, high: the image's little-endian 16 bits) in metres; 0 when unknown.
    static double metres(int low, int high) {
        return ((high & 0xFF) * 256 + (low & 0xFF)) / 1000.0;
    }

    // A world point's depth along the camera's optical axis (ARCore cameras look down their -z), in metres.
    static double cameraDepthM(float[] world, float[] pose) {
        return -ArMath.inverseTransform(pose, world)[2];
    }

    // Surface pixels to the depth image's shares, pair by pair: through the pane's fit back to the upright picture,
    // turned to the sensor, then into the depth image's crop. All three are affine, so values given at a sprite's
    // corners interpolate exactly across it.
    static float[] depthUv(float[] surfacePoints, PictureFit fit, int turn, ArDepthCrop crop) {
        float[] uv = new float[surfacePoints.length];
        for (int at = 0; at + 1 < surfacePoints.length; at += 2) {
            double[] sensor = ArMath.uprightToSensor(fit.across(surfacePoints[at]), fit.down(surfacePoints[at + 1]), turn);
            double[] depth = crop.of(sensor[0], sensor[1]);
            uv[at] = (float) depth[0];
            uv[at + 1] = (float) depth[1];
        }
        return uv;
    }

    // A grid of grid x grid points inside a sprite (corners bottom left, bottom right, top left, top right), at the
    // middles of its cells, x and y each.
    static float[] pointsOver(float[] corners, int grid) {
        float[] points = new float[grid * grid * 2];
        int at = 0;
        for (int row = 0; row < grid; row++) {
            double up = (row + 0.5) / grid;
            for (int column = 0; column < grid; column++) {
                double across = (column + 0.5) / grid;
                for (int axis = 0; axis < 2; axis++) {
                    double bottom = corners[axis] + (corners[2 + axis] - corners[axis]) * across;
                    double top = corners[4 + axis] + (corners[6 + axis] - corners[4 + axis]) * across;
                    points[at++] = (float) (bottom + (top - bottom) * up);
                }
            }
        }
        return points;
    }

    // The probe line: the real depth under a figure (median and nearest of the valid samples at the depth shares
    // depthPoints), its centre's depth share and how many samples are valid; null without samples.
    static String probeLine(short[] millimetres, int width, int height, float[] depthPoints, float[] centre, double figureM) {
        int total = depthPoints.length / 2;
        if (total == 0 || width <= 0 || height <= 0 || millimetres == null) {
            return null;
        }
        int[] valid = new int[total];
        int count = 0;
        for (int at = 0; at + 1 < depthPoints.length; at += 2) {
            if (!ArDepthCrop.inside(new double[] {depthPoints[at], depthPoints[at + 1]})) {
                continue;
            }
            int column = Math.min(width - 1, (int) Math.floor(depthPoints[at] * width));
            int row = Math.min(height - 1, (int) Math.floor(depthPoints[at + 1] * height));
            int value = millimetres[row * width + column] & 0xFFFF;
            if (value > 0) {
                valid[count++] = value;
            }
        }
        String real = "none";
        String nearest = "none";
        if (count > 0) {
            int[] sorted = Arrays.copyOf(valid, count);
            Arrays.sort(sorted);
            real = String.format(Locale.ROOT, "%.2f m", sorted[count / 2] / 1000.0);
            nearest = String.format(Locale.ROOT, "%.2f m", sorted[0] / 1000.0);
        }
        return String.format(Locale.ROOT, "ar occlusion probe figure=%.2f m real=%s (min %s) under figure at uv %.3f,%.3f valid=%d%%",
            figureM, real, nearest, centre[0], centre[1], Math.round(100.0 * count / total));
    }

    // The fragment shader lines that fade color by visibility, averaged over the 3x3 depth texels around the pixel
    // (u_depthTexel: one texel's size in shares); the depth texture holds the low byte in luminance and the high byte
    // in alpha (GL_LUMINANCE_ALPHA, unsigned bytes: core OpenGL ES 2, sampled GL_NEAREST).
    static String shaderLines() {
        return String.format(Locale.ROOT,
            "  if (u_occlude > 0.5) {\n"
            + "    float tolerance = max(%.4f, %.4f * v_depth);\n"
            + "    float seen = 0.0;\n"
            + "    for (int dy = -1; dy <= 1; dy++) {\n"
            + "      for (int dx = -1; dx <= 1; dx++) {\n"
            + "        vec2 offset = vec2(float(dx), float(dy));\n"
            + "        vec4 depthTexel = texture2D(u_depth, v_depthUv + offset * u_depthTexel);\n"
            + "        float real = (depthTexel.r * 255.0 + depthTexel.a * 65280.0) / 1000.0;\n"
            + "        float weight = (2.0 - abs(offset.x)) * (2.0 - abs(offset.y));\n"
            + "        float shows = 1.0;\n"
            + "        if (real > 0.0) {\n"
            + "          shows = clamp((real - v_depth + tolerance + %.4f) / %.4f, 0.0, 1.0);\n"
            + "        }\n"
            + "        seen += weight * shows;\n"
            + "      }\n"
            + "    }\n"
            + "    color *= seen / 16.0;\n"
            + "  }\n", TOLERANCE_M, TOLERANCE_SHARE, FADE_M, FADE_M);
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
