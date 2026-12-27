package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

// The maths and shaders of drawing a splat figure (FigureMesh with splats) live on the graphics chip, without Android
// types; the model, view and projection matrices are MeshLive's, so a splat figure stands, turns and leans exactly as
// a mesh figure. Each splat is a screen-space quad (the EWA splatting of the 3D Gaussian splatting papers, written from
// the maths, as antimatter15/splat does in WebGL): its 3D covariance goes through the model view and the Jacobian of
// the projection at its centre to a 2D covariance in pixels, plus a small blur (BLUR_PX, or MIP_BLUR_PX with
// Mip-Splatting's opacity compensation); the quad spans SIGMAS standard deviations along the two axes of that ellipse
// (at most MAX_RADIUS_PX) and the fragment fades as the Gaussian. Splats are drawn back to front (sortBackToFront, on a
// worker: SplatSorter), premultiplied, blended over the camera picture, without depth writes; the real-world occlusion
// is ArOcclusion's rule, taken once per splat at its centre in the vertex shader. GLSL ES 3.00 (GLES 3): the splats sit
// in an integer texture read with texelFetch and are drawn instanced, one instance per splat in sorted order.
final class SplatLive {

    static final float BLUR_PX = 0.3f;
    static final float MIP_BLUR_PX = 0.1f;
    static final float SIGMAS = 3f;
    static final float MAX_RADIUS_PX = 1024f;
    static final float COVARIANCE_SCALE = 1e4f;
    static final int TEXTURE_WIDTH = 2048;
    static final int SPLATS_PER_ROW = TEXTURE_WIDTH / 2;
    static final int BYTES_PER_SPLAT = 32;
    static final int SORT_BUCKETS = 1 << 16;
    static final double RESORT_DEGREES = 0.5;

    static final String VERTEX_SHADER =
        "#version 300 es\n"
        + "precision highp float;\n"
        + "precision highp int;\n"
        + "precision highp usampler2D;\n"
        + "precision highp sampler2D;\n"
        + "in vec2 a_corner;\n"
        + "in uint a_index;\n"
        + "uniform usampler2D u_splats;\n"
        + "uniform mat4 u_modelView;\n"
        + "uniform mat4 u_projection;\n"
        + "uniform vec2 u_viewport;\n"
        + "uniform float u_near;\n"
        + "uniform float u_blur;\n"
        + "uniform float u_mip;\n"
        + "uniform float u_alpha;\n"
        + "uniform vec3 u_light;\n"
        + "uniform sampler2D u_depth;\n"
        + "uniform float u_occlude;\n"
        + "uniform vec2 u_depthTexel;\n"
        + "uniform vec3 u_depthAcross;\n"
        + "uniform vec3 u_depthDown;\n"
        + "out vec4 v_colour;\n"
        + "out vec2 v_offset;\n"
        + "void hide() {\n"
        + "  gl_Position = vec4(0.0, 0.0, 2.0, 1.0);\n"
        + "  v_colour = vec4(0.0);\n"
        + "  v_offset = vec2(0.0);\n"
        + "}\n"
        + "void main() {\n"
        + "  int index = int(a_index);\n"
        + "  ivec2 at = ivec2((index % " + SPLATS_PER_ROW + ") * 2, index / " + SPLATS_PER_ROW + ");\n"
        + "  uvec4 first = texelFetch(u_splats, at, 0);\n"
        + "  uvec4 second = texelFetch(u_splats, at + ivec2(1, 0), 0);\n"
        + "  vec4 inView = u_modelView * vec4(uintBitsToFloat(first.xyz), 1.0);\n"
        + "  float w = -inView.z;\n"
        + "  if (w < u_near) { hide(); return; }\n"
        + "  vec4 clip = u_projection * inView;\n"
        + "  vec2 ndc = clip.xy / clip.w;\n"
        + "  if (abs(ndc.x) > 1.3 || abs(ndc.y) > 1.3) { hide(); return; }\n"
        + "  vec2 c0 = unpackHalf2x16(second.x);\n"
        + "  vec2 c1 = unpackHalf2x16(second.y);\n"
        + "  vec2 c2 = unpackHalf2x16(second.z);\n"
        + "  mat3 sigma = mat3(c0.x, c0.y, c1.x, c0.y, c1.y, c2.x, c1.x, c2.x, c2.y) * " + glsl(1 / COVARIANCE_SCALE) + ";\n"
        + "  mat3 turn = mat3(u_modelView);\n"
        + "  mat3 inCamera = turn * sigma * transpose(turn);\n"
        + "  vec3 rowX = vec3(u_projection[0][0], u_projection[1][0], u_projection[2][0]);\n"
        + "  vec3 rowY = vec3(u_projection[0][1], u_projection[1][1], u_projection[2][1]);\n"
        + "  vec3 jx = (rowX + vec3(0.0, 0.0, ndc.x)) / w * (0.5 * u_viewport.x);\n"
        + "  vec3 jy = (rowY + vec3(0.0, 0.0, ndc.y)) / w * (0.5 * u_viewport.y);\n"
        + "  float a = dot(jx, inCamera * jx);\n"
        + "  float b = dot(jx, inCamera * jy);\n"
        + "  float c = dot(jy, inCamera * jy);\n"
        + "  float rawDet = max(a * c - b * b, 0.0);\n"
        + "  a += u_blur;\n"
        + "  c += u_blur;\n"
        + "  float det = a * c - b * b;\n"
        + "  if (det <= 0.0) { hide(); return; }\n"
        + "  float compensation = u_mip > 0.5 ? sqrt(rawDet / det) : 1.0;\n"
        + "  float mid = 0.5 * (a + c);\n"
        + "  float radius = length(vec2(0.5 * (a - c), b));\n"
        + "  float major = mid + radius;\n"
        + "  float minor = max(mid - radius, 0.0);\n"
        + "  vec2 along = vec2(b, major - a);\n"
        + "  vec2 axis = dot(along, along) < 1e-12 ? vec2(1.0, 0.0) : normalize(along);\n"
        + "  vec2 across = vec2(-axis.y, axis.x);\n"
        + "  float r1 = min(" + glsl(SIGMAS) + " * sqrt(major), " + glsl(MAX_RADIUS_PX) + ");\n"
        + "  float r2 = min(" + glsl(SIGMAS) + " * sqrt(minor), " + glsl(MAX_RADIUS_PX) + ");\n"
        + "  vec2 offsetPx = a_corner.x * r1 * axis + a_corner.y * r2 * across;\n"
        + "  vec4 colour = vec4(uvec4(first.w & 255u, (first.w >> 8) & 255u, (first.w >> 16) & 255u, first.w >> 24)) / 255.0;\n"
        + "  vec2 window = (ndc * 0.5 + 0.5) * u_viewport;\n"
        + "  vec3 onSurface = vec3(window, 1.0);\n"
        + "  vec2 v_depthUv = vec2(dot(u_depthAcross, onSurface), dot(u_depthDown, onSurface));\n"
        + "  float v_depth = w;\n"
        + "  vec4 color = vec4(1.0);\n"
        + occlusionLines()
        + "  v_colour = vec4(min(colour.rgb * u_light, vec3(1.0)), colour.a * compensation * u_alpha * color.a);\n"
        + "  v_offset = a_corner * " + glsl(SIGMAS) + ";\n"
        + "  gl_Position = vec4(ndc + offsetPx * 2.0 / u_viewport, clamp(clip.z / clip.w, -0.999, 0.999), 1.0);\n"
        + "}\n";

    static final String FRAGMENT_SHADER =
        "#version 300 es\n"
        + "precision mediump float;\n"
        + "in vec4 v_colour;\n"
        + "in vec2 v_offset;\n"
        + "out vec4 fragColour;\n"
        + "void main() {\n"
        + "  float power = -0.5 * dot(v_offset, v_offset);\n"
        + "  if (power < " + glsl(-0.5f * SIGMAS * SIGMAS) + ") discard;\n"
        + "  float alpha = min(0.99, v_colour.a * exp(power));\n"
        + "  if (alpha < " + glsl(1 / 255f) + ") discard;\n"
        + "  fragColour = vec4(v_colour.rgb * alpha, alpha);\n"
        + "}\n";

    private SplatLive() {
    }

    // ArOcclusion's per-pixel rule in GLSL ES 3.00, for the vertex shader (texture with an explicit level 0).
    static String occlusionLines() {
        return ArOcclusion.shaderLines().replace("texture2D(u_depth, v_depthUv + offset * u_depthTexel)",
            "textureLod(u_depth, v_depthUv + offset * u_depthTexel, 0.0)");
    }

    // The 2D covariance in pixels (a, b, c: xx, xy, yy) of a covariance in model units (xx, xy, xz, yy, yz, zz) at a
    // model point, through modelView and projection (column-major 4x4, as GL takes them) onto a viewport of width x
    // height pixels, before the blur; null when the point lies behind the near distance. As the vertex shader.
    static double[] covariance2d(float[] cov, int at, double x, double y, double z, float[] modelView, float[] projection,
                                 double width, double height, double near) {
        double[] seen = MeshLive.apply(modelView, x, y, z);
        double w = -seen[2];
        if (w < near) {
            return null;
        }
        double[] clip = MeshLive.apply(projection, seen[0], seen[1], seen[2]);
        double ndcX = clip[0] / clip[3];
        double ndcY = clip[1] / clip[3];
        double[] sigma = new double[9];
        SplatMath.unpack(cov, at, sigma);
        double[] turn = {modelView[0], modelView[4], modelView[8], modelView[1], modelView[5], modelView[9], modelView[2], modelView[6], modelView[10]};
        double[] inCamera = sandwich(turn, sigma);
        double[] jx = {projection[0] / w * width / 2, projection[4] / w * width / 2, (projection[8] + ndcX) / w * width / 2};
        double[] jy = {projection[1] / w * height / 2, projection[5] / w * height / 2, (projection[9] + ndcY) / w * height / 2};
        return new double[] {quadratic(jx, inCamera, jx), quadratic(jx, inCamera, jy), quadratic(jy, inCamera, jy)};
    }

    // M S M^T for row-major 3x3 M and S.
    static double[] sandwich(double[] m, double[] s) {
        double[] ms = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                ms[row * 3 + column] = m[row * 3] * s[column] + m[row * 3 + 1] * s[3 + column] + m[row * 3 + 2] * s[6 + column];
            }
        }
        double[] out = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                out[row * 3 + column] = ms[row * 3] * m[column * 3] + ms[row * 3 + 1] * m[column * 3 + 1] + ms[row * 3 + 2] * m[column * 3 + 2];
            }
        }
        return out;
    }

    private static double quadratic(double[] u, double[] s, double[] v) {
        double sum = 0;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                sum += u[row] * s[row * 3 + column] * v[column];
            }
        }
        return sum;
    }

    // The ellipse of a 2D covariance (a, b, c) with the blur added: {major radius, minor radius, axis x, axis y} in
    // pixels, the radii SIGMAS standard deviations (at most MAX_RADIUS_PX), and the opacity factor (1, or
    // Mip-Splatting's sqrt(det before / det after the blur)). As the vertex shader.
    static double[] ellipse(double a, double b, double c, boolean mip) {
        double blur = mip ? MIP_BLUR_PX : BLUR_PX;
        double rawDet = Math.max(a * c - b * b, 0);
        a += blur;
        c += blur;
        double det = a * c - b * b;
        double mid = 0.5 * (a + c);
        double radius = Math.hypot(0.5 * (a - c), b);
        double major = mid + radius;
        double minor = Math.max(mid - radius, 0);
        double ax = b;
        double ay = major - a;
        double length = Math.hypot(ax, ay);
        if (length < 1e-6) {
            ax = 1;
            ay = 0;
        } else {
            ax /= length;
            ay /= length;
        }
        double compensation = mip ? Math.sqrt(rawDet / det) : 1;
        return new double[] {Math.min(SIGMAS * Math.sqrt(major), MAX_RADIUS_PX), Math.min(SIGMAS * Math.sqrt(minor), MAX_RADIUS_PX), ax, ay, compensation};
    }

    // The direction the sort orders along: the camera's depth axis in model units (row 2 of the model view), unit length.
    static double[] sortAxis(float[] modelView) {
        double x = modelView[2];
        double y = modelView[6];
        double z = modelView[10];
        double length = Math.sqrt(x * x + y * y + z * z);
        if (!(length > 0)) {
            return new double[] {0, 0, 1};
        }
        return new double[] {x / length, y / length, z / length};
    }

    // Whether the order sorted along previous still holds closely enough along axis (within RESORT_DEGREES).
    static boolean sortStillGood(double[] previous, double[] axis) {
        if (previous == null) {
            return false;
        }
        double dot = previous[0] * axis[0] + previous[1] * axis[1] + previous[2] * axis[2];
        return dot >= Math.cos(Math.toRadians(RESORT_DEGREES));
    }

    // The splats in drawing order, farthest from the camera first: ascending camera-space z (the camera looks down -z),
    // which is ascending axis . position for axis = sortAxis. A counting sort over SORT_BUCKETS steps of that depth, so
    // linear in the count; splats within one step keep their file order. counts: SORT_BUCKETS + 1 ints of scratch.
    static void sortBackToFront(float[] positions, int count, double[] axis, int[] order, int[] counts) {
        float ax = (float) axis[0];
        float ay = (float) axis[1];
        float az = (float) axis[2];
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            float d = ax * positions[i * 3] + ay * positions[i * 3 + 1] + az * positions[i * 3 + 2];
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        float step = max > min ? (SORT_BUCKETS - 1) / (max - min) : 0;
        java.util.Arrays.fill(counts, 0, SORT_BUCKETS + 1, 0);
        for (int i = 0; i < count; i++) {
            float d = ax * positions[i * 3] + ay * positions[i * 3 + 1] + az * positions[i * 3 + 2];
            counts[1 + (int) ((d - min) * step)]++;
        }
        for (int k = 1; k <= SORT_BUCKETS; k++) {
            counts[k] += counts[k - 1];
        }
        for (int i = 0; i < count; i++) {
            float d = ax * positions[i * 3] + ay * positions[i * 3 + 1] + az * positions[i * 3 + 2];
            order[counts[(int) ((d - min) * step)]++] = i;
        }
    }

    // The splats as the texture holds them, 2 RGBA32UI texels each, TEXTURE_WIDTH texels a row (the last row padded):
    // x, y, z as float bits and the packed colour; then the covariance times COVARIANCE_SCALE as six half floats.
    static ByteBuffer pack(SplatCloud cloud) {
        int rows = rows(cloud.count);
        ByteBuffer out = ByteBuffer.allocateDirect(rows * TEXTURE_WIDTH * 16).order(ByteOrder.nativeOrder());
        float[] p = cloud.positions;
        float[] c = cloud.covariances;
        for (int i = 0; i < cloud.count; i++) {
            out.putFloat(p[i * 3]).putFloat(p[i * 3 + 1]).putFloat(p[i * 3 + 2]).putInt(cloud.rgba[i]);
            out.putInt(halves(c[i * 6], c[i * 6 + 1])).putInt(halves(c[i * 6 + 2], c[i * 6 + 3])).putInt(halves(c[i * 6 + 4], c[i * 6 + 5])).putInt(0);
        }
        out.position(0);
        return out;
    }

    static int rows(int count) {
        return Math.max(1, (count + SPLATS_PER_ROW - 1) / SPLATS_PER_ROW);
    }

    // Two covariance values scaled into half floats as GLSL's packHalf2x16 lays them out (the first in the low bits).
    static int halves(float first, float second) {
        return half(first * COVARIANCE_SCALE) | half(second * COVARIANCE_SCALE) << 16;
    }

    // IEEE 754 half float bits of a value, rounded to nearest, clamped to the largest finite half.
    static int half(float value) {
        int bits = Float.floatToIntBits(value);
        int sign = (bits >>> 16) & 0x8000;
        float magnitude = Math.abs(value);
        if (Float.isNaN(value)) {
            return 0;
        }
        if (magnitude >= 65504f) {
            return sign | 0x7BFF;
        }
        if (magnitude < 5.9604645e-8f / 2) {
            return sign;
        }
        if (magnitude < 6.1035156e-5f) {
            return sign | Math.round(magnitude / 5.9604645e-8f);
        }
        int exponent = ((bits >>> 23) & 0xFF) - 127 + 15;
        int mantissa = bits & 0x7FFFFF;
        int rounded = (exponent << 10 | mantissa >>> 13) + ((mantissa >>> 12) & 1);
        return sign | Math.min(rounded, 0x7BFF);
    }

    static float fromHalf(int half) {
        int sign = (half & 0x8000) != 0 ? -1 : 1;
        int exponent = (half >>> 10) & 0x1F;
        int mantissa = half & 0x3FF;
        if (exponent == 0) {
            return sign * mantissa * 5.9604645e-8f;
        }
        return sign * (1 + mantissa / 1024f) * (float) Math.pow(2, exponent - 15);
    }

    private static String glsl(double value) {
        return String.format(Locale.ROOT, "%.8f", value);
    }
}
