package local.pcphone;

import java.util.Locale;

// The maths of drawing a figure's mesh (FigureMesh) in 3D on the graphics chip, without Android types. Matrices are 4x4,
// column-major, as OpenGL takes them. The model matrix stands the framed mesh (height 1, feet at the origin, front -z)
// on the anchor as the flat sprite stands there (NpcMath.spriteCorners): its feet on the anchor, as tall as the
// figure's height, its front towards where the camera was when it was placed, moved by the same feet trim (down along
// world up, across along the camera's right) and leaned around the anchor by the figure's lean, as a turn about the
// line from the camera to the anchor, which the screen shows as the same turn around the feet. The projection is the
// CPU image's camera model through the upright turn, the pane's fit (window, zoom, steady shift) and the surface, so
// the mesh lands where the overlay, the taps and the sprites put things. The occlusion depth image coordinates follow
// from the fragment's window position by the same mapping as for the sprites (ArOcclusion.depthUv).
final class MeshLive {

    static final double NEAR_M = ArMath.IN_FRONT_M;
    static final double DEPTH_MARGIN_M = 0.05;
    static final double MIN_DEPTH_SPAN_M = 0.1;

    static final String VERTEX_SHADER =
        "attribute vec3 a_position;\n"
        + "attribute vec4 a_colour;\n"
        + "attribute vec3 a_normal;\n"
        + "uniform mat4 u_modelView;\n"
        + "uniform mat4 u_projection;\n"
        + "uniform mat3 u_normalMatrix;\n"
        + "uniform vec3 u_lightDirection;\n"
        + "uniform float u_shade;\n"
        + "varying vec3 v_colour;\n"
        + "varying float v_depth;\n"
        + "void main() {\n"
        + "  vec4 seen = u_modelView * vec4(a_position, 1.0);\n"
        + "  v_depth = -seen.z;\n"
        + "  vec3 normal = u_normalMatrix * a_normal;\n"
        + "  float facing = abs(dot(normal, u_lightDirection)) / max(length(normal), 0.0001);\n"
        + "  float shade = mix(1.0, " + glsl(MeshRaster.AMBIENT) + " + " + glsl(1 - MeshRaster.AMBIENT) + " * facing, u_shade);\n"
        + "  v_colour = a_colour.rgb * shade;\n"
        + "  gl_Position = u_projection * seen;\n"
        + "}\n";

    static final String FRAGMENT_SHADER =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
        + "precision highp float;\n"
        + "#else\n"
        + "precision mediump float;\n"
        + "#endif\n"
        + "uniform vec3 u_light;\n"
        + "uniform float u_alpha;\n"
        + "uniform sampler2D u_depth;\n"
        + "uniform float u_occlude;\n"
        + "uniform vec2 u_depthTexel;\n"
        + "uniform vec3 u_depthAcross;\n"
        + "uniform vec3 u_depthDown;\n"
        + "varying vec3 v_colour;\n"
        + "varying float v_depth;\n"
        + "void main() {\n"
        + "  vec3 onSurface = vec3(gl_FragCoord.xy, 1.0);\n"
        + "  vec2 v_depthUv = vec2(dot(u_depthAcross, onSurface), dot(u_depthDown, onSurface));\n"
        + "  vec4 color = vec4(min(v_colour * u_light, vec3(1.0)), 1.0) * u_alpha;\n"
        + ArOcclusion.shaderLines()
        + "  gl_FragColor = color;\n"
        + "}\n";

    // A textured mesh's (a GLB): as above, the colour times the texture at the vertex's texture coordinates (glTF's,
    // v = 0 the picture's top row, which is how GLUtils.texImage2D lays a bitmap's first row at t = 0).
    static final String TEXTURED_VERTEX_SHADER = VERTEX_SHADER
        .replace("varying vec3 v_colour;\n", "attribute vec2 a_uv;\nvarying vec2 v_uv;\nvarying vec3 v_colour;\n")
        .replace("  gl_Position = u_projection * seen;\n", "  v_uv = a_uv;\n  gl_Position = u_projection * seen;\n");

    static final String TEXTURED_FRAGMENT_SHADER = FRAGMENT_SHADER
        .replace("varying vec3 v_colour;\n", "uniform sampler2D u_texture;\nvarying vec2 v_uv;\nvarying vec3 v_colour;\n")
        .replace("vec4(min(v_colour * u_light, vec3(1.0)), 1.0)", "vec4(min(texture2D(u_texture, v_uv).rgb * v_colour * u_light, vec3(1.0)), 1.0)");

    private MeshLive() {
    }

    // The mesh's turn around world up, from the camera's angle around the anchor when it was placed (NpcMath
    // azimuthDegrees): its front (-z) then faces that camera, as the views' angle 0 does.
    static double yawDegrees(double frontAzimuthDegrees) {
        return frontAzimuthDegrees + 180;
    }

    // feet: the anchor (world); footShift: NpcFeet.shift of the ground picture {down share of the height, across share of
    // its width}; groundWidthPerHeight: that picture's shape; cameraPose: ARCore's camera pose this frame.
    static float[] modelMatrix(float[] feet, double heightM, double yawDegrees, double leanDegrees, double[] footShift,
                               double groundWidthPerHeight, float[] cameraPose) {
        double[] forward = forward(feet, cameraPose);
        double[] right = rightOf(forward, cameraPose);
        double down = footShift == null ? 0 : footShift[0];
        double across = footShift == null ? 0 : footShift[1];
        double[] shift = {
            -right[0] * across * heightM * groundWidthPerHeight,
            -down * heightM - right[1] * across * heightM * groundWidthPerHeight,
            -right[2] * across * heightM * groundWidthPerHeight
        };
        double yaw = Math.toRadians(yawDegrees);
        double[] yawTurn = {Math.cos(yaw), 0, -Math.sin(yaw), 0, 1, 0, Math.sin(yaw), 0, Math.cos(yaw)};
        double[] lean = turnAbout(forward, Math.toRadians(leanDegrees));
        double[] linear = times3(lean, yawTurn);
        double[] shifted = apply3(lean, shift);
        float[] m = new float[16];
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                m[column * 4 + row] = (float) (linear[column * 3 + row] * heightM);
            }
        }
        for (int row = 0; row < 3; row++) {
            m[12 + row] = (float) (feet[row] + shifted[row]);
        }
        m[15] = 1;
        return m;
    }

    // From the camera to the anchor, unit length; the camera's own forward when they meet.
    static double[] forward(float[] feet, float[] cameraPose) {
        double[] f = {feet[0] - cameraPose[12], feet[1] - cameraPose[13], feet[2] - cameraPose[14]};
        double length = Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]);
        if (length < 1e-6) {
            return new double[] {-cameraPose[8], -cameraPose[9], -cameraPose[10]};
        }
        return new double[] {f[0] / length, f[1] / length, f[2] / length};
    }

    // Level and to the right of the line of sight (forward x world up); the camera's own right, levelled, when it looks
    // straight up or down.
    static double[] rightOf(double[] forward, float[] cameraPose) {
        double x = -forward[2];
        double z = forward[0];
        double length = Math.hypot(x, z);
        if (length < 1e-6) {
            x = cameraPose[0];
            z = cameraPose[2];
            length = Math.hypot(x, z);
            if (length < 1e-6) {
                return new double[] {1, 0, 0};
            }
        }
        return new double[] {x / length, 0, z / length};
    }

    // The turn by radians about a unit axis, right-handed (column-major 3x3): about the line of sight it shows on
    // screen as a clockwise turn, as the sprite's lean.
    static double[] turnAbout(double[] axis, double radians) {
        double c = Math.cos(radians);
        double s = Math.sin(radians);
        double t = 1 - c;
        double x = axis[0];
        double y = axis[1];
        double z = axis[2];
        return new double[] {
            t * x * x + c, t * x * y + s * z, t * x * z - s * y,
            t * x * y - s * z, t * y * y + c, t * y * z + s * x,
            t * x * z + s * y, t * y * z - s * x, t * z * z + c
        };
    }

    // ARCore's camera pose turned into the view matrix (world to camera: x right, y up, looking down -z).
    static float[] viewMatrix(float[] pose) {
        float[] view = new float[16];
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                view[column * 4 + row] = pose[row * 4 + column];
            }
        }
        for (int row = 0; row < 3; row++) {
            view[12 + row] = -(pose[row * 4] * pose[12] + pose[row * 4 + 1] * pose[13] + pose[row * 4 + 2] * pose[14]);
        }
        view[15] = 1;
        return view;
    }

    // Camera space to clip space: the camera model's pinhole (shares of the sensor image) through the upright turn, the
    // fit and the surface's normalised coordinates; depth between nearM and farM along the optical axis.
    static float[] projection(ArCameraModel camera, int turn, PictureFit fit, int width, int height, double nearM, double farM) {
        double[] o = sensorToNdc(0, 0, turn, fit, width, height);
        double[] along = sensorToNdc(1, 0, turn, fit, width, height);
        double[] downward = sensorToNdc(0, 1, turn, fit, width, height);
        double[] a = {along[0] - o[0], along[1] - o[1]};
        double[] b = {downward[0] - o[0], downward[1] - o[1]};
        float[] p = new float[16];
        for (int row = 0; row < 2; row++) {
            p[row] = (float) (a[row] * camera.fx);
            p[4 + row] = (float) (-b[row] * camera.fy);
            p[8 + row] = (float) -(o[row] + a[row] * camera.cx + b[row] * camera.cy);
        }
        p[10] = (float) (-(farM + nearM) / (farM - nearM));
        p[14] = (float) (-2 * farM * nearM / (farM - nearM));
        p[11] = -1;
        return p;
    }

    private static double[] sensorToNdc(double sx, double sy, int turn, PictureFit fit, int width, int height) {
        double[] upright = ArMath.sensorToUpright(sx, sy, turn);
        float[] ndc = GlGeometry.pixelsToNdc(new float[] {fit.x((float) upright[0]), fit.y((float) upright[1])}, width, height);
        return new double[] {ndc[0], ndc[1]};
    }

    // The near and far depth for a figure whose anchor lies feetDepthM along the optical axis: every point of it lies
    // within its height times (1 + reach) of the anchor, plus the feet trim and a margin.
    static double[] depthRange(double feetDepthM, double heightM, double reach, double[] footShift, double groundWidthPerHeight) {
        double shift = footShift == null ? 0 : heightM * (Math.abs(footShift[0]) + Math.abs(footShift[1]) * groundWidthPerHeight);
        double radius = heightM * (1 + reach) + shift + DEPTH_MARGIN_M;
        double near = Math.max(NEAR_M, feetDepthM - radius);
        double far = Math.max(near + MIN_DEPTH_SPAN_M, feetDepthM + radius);
        return new double[] {near, far};
    }

    // The depth image coordinates of a fragment as two rows, across then down: uv = row . (windowX, windowY, 1), with the
    // window position as gl_FragCoord gives it (pixels from the bottom left).
    static float[] depthRows(PictureFit fit, int turn, ArDepthCrop crop, int surfaceHeight) {
        float[] o = ArOcclusion.depthUv(new float[] {0, surfaceHeight}, fit, turn, crop);
        float[] x = ArOcclusion.depthUv(new float[] {1, surfaceHeight}, fit, turn, crop);
        float[] y = ArOcclusion.depthUv(new float[] {0, surfaceHeight - 1}, fit, turn, crop);
        return new float[] {x[0] - o[0], y[0] - o[0], o[0], x[1] - o[1], y[1] - o[1], o[1]};
    }

    static float[] multiply(float[] a, float[] b) {
        float[] m = new float[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[column * 4 + k];
                }
                m[column * 4 + row] = sum;
            }
        }
        return m;
    }

    // The upper left 3x3 of a 4x4 (column-major both), for the normals; the shader normalises them.
    static float[] normalMatrix(float[] m) {
        return new float[] {m[0], m[1], m[2], m[4], m[5], m[6], m[8], m[9], m[10]};
    }

    // A point through a 4x4 matrix: x, y, z, w.
    static double[] apply(float[] m, double x, double y, double z) {
        double[] out = new double[4];
        for (int row = 0; row < 4; row++) {
            out[row] = m[row] * x + m[4 + row] * y + m[8 + row] * z + m[12 + row];
        }
        return out;
    }

    private static double[] times3(double[] a, double[] b) {
        double[] m = new double[9];
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                m[column * 3 + row] = a[row] * b[column * 3] + a[3 + row] * b[column * 3 + 1] + a[6 + row] * b[column * 3 + 2];
            }
        }
        return m;
    }

    private static double[] apply3(double[] m, double[] v) {
        return new double[] {
            m[0] * v[0] + m[3] * v[1] + m[6] * v[2],
            m[1] * v[0] + m[4] * v[1] + m[7] * v[2],
            m[2] * v[0] + m[5] * v[1] + m[8] * v[2]
        };
    }

    private static String glsl(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
