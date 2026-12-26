package local.pcphone;

import java.util.Locale;

// Hiding the parts of a figure behind real surfaces, from ARCore's depth image (millimetres along the optical axis, 0
// where unknown, the same view as the CPU image). A figure pixel shows fully while the real surface there lies no more
// than TOLERANCE_M in front of it, fades out over the next FADE_M and is hidden beyond; unknown depth hides nothing.
// The figure program runs the same formula per pixel on the GPU.
final class ArOcclusion {

    static final double TOLERANCE_M = 0.05;
    static final double FADE_M = 0.08;

    private ArOcclusion() {
    }

    // How much of a figure pixel at figureM shows over a real surface at realM (both optical-axis metres): 0..1.
    static double visibility(double realM, double figureM) {
        if (!(realM > 0)) {
            return 1;
        }
        return clamp((realM - figureM + TOLERANCE_M + FADE_M) / FADE_M);
    }

    // A depth sample's two bytes (low, high: the image's little-endian 16 bits) in metres; 0 when unknown.
    static double metres(int low, int high) {
        return ((high & 0xFF) * 256 + (low & 0xFF)) / 1000.0;
    }

    // A world point's depth along the camera's optical axis (ARCore cameras look down their -z), in metres.
    static double cameraDepthM(float[] world, float[] pose) {
        return -ArMath.inverseTransform(pose, world)[2];
    }

    // Surface pixels to the depth image's shares (the CPU image's sensor shares), pair by pair: through the pane's fit
    // back to the upright picture, then turned to the sensor. Fit and turn are affine, so values given at a sprite's
    // corners interpolate exactly across it.
    static float[] depthUv(float[] surfacePoints, PictureFit fit, int turn) {
        float[] uv = new float[surfacePoints.length];
        for (int at = 0; at + 1 < surfacePoints.length; at += 2) {
            double[] sensor = ArMath.uprightToSensor(fit.across(surfacePoints[at]), fit.down(surfacePoints[at + 1]), turn);
            uv[at] = (float) sensor[0];
            uv[at + 1] = (float) sensor[1];
        }
        return uv;
    }

    // The fragment shader lines that fade color by visibility; the depth texture holds the low byte in luminance and
    // the high byte in alpha (GL_LUMINANCE_ALPHA, unsigned bytes: core OpenGL ES 2, sampled GL_NEAREST).
    static String shaderLines() {
        return String.format(Locale.ROOT,
            "  if (u_occlude > 0.5) {\n"
            + "    vec4 depthTexel = texture2D(u_depth, v_depthUv);\n"
            + "    float real = (depthTexel.r * 255.0 + depthTexel.a * 65280.0) / 1000.0;\n"
            + "    if (real > 0.0) {\n"
            + "      color *= clamp((real - v_depth + %.4f) / %.4f, 0.0, 1.0);\n"
            + "    }\n"
            + "  }\n", TOLERANCE_M + FADE_M, FADE_M);
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
