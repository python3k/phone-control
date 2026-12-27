package local.pcphone;

import java.util.List;
import java.util.Locale;

// The conversions of the standard 3D Gaussian splatting PLY (as Brush and the original training code write it) and
// the framing of a splat figure. Stored values: opacity as a logit (sigmoid gives 0 to 1), scale as the log of the
// standard deviation per axis (exp), rotation as a quaternion w, x, y, z (normalised here), colour as the
// spherical-harmonic base coefficient per channel (0.5 + SH_C0 * f_dc). The covariance is R diag(scale^2) R^T.
final class SplatMath {

    static final double SH_C0 = 0.28209479177387814;
    static final float MIN_OPACITY = 1f / 255f;
    static final double MAX_LOG_SCALE = 10;

    private SplatMath() {
    }

    static double sigmoid(double logit) {
        return 1 / (1 + Math.exp(-logit));
    }

    static double scale(double logScale) {
        return Math.exp(Math.min(MAX_LOG_SCALE, logScale));
    }

    // A colour channel 0 to 1 from its base spherical-harmonic coefficient.
    static float colour(double dc) {
        return (float) Math.max(0, Math.min(1, 0.5 + SH_C0 * dc));
    }

    static int packRgba(float r, float g, float b, float a) {
        return channel(r) | channel(g) << 8 | channel(b) << 16 | channel(a) << 24;
    }

    private static int channel(float value) {
        return Math.round(Math.max(0, Math.min(1, value)) * 255);
    }

    // The 3x3 rotation of a quaternion (w, x, y, z), row-major; the identity when it has no length.
    static double[] rotation(double w, double x, double y, double z) {
        double length = Math.sqrt(w * w + x * x + y * y + z * z);
        if (!(length > 1e-12)) {
            return new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
        }
        w /= length;
        x /= length;
        y /= length;
        z /= length;
        return new double[] {
            1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)
        };
    }

    // R diag(s^2) R^T as xx, xy, xz, yy, yz, zz into out at offset.
    static void covariance(double[] r, double sx, double sy, double sz, float[] out, int offset) {
        double[] s2 = {sx * sx, sy * sy, sz * sz};
        int at = offset;
        for (int row = 0; row < 3; row++) {
            for (int column = row; column < 3; column++) {
                double sum = 0;
                for (int k = 0; k < 3; k++) {
                    sum += r[row * 3 + k] * s2[k] * r[column * 3 + k];
                }
                out[at++] = (float) sum;
            }
        }
    }

    // The up direction a file names in its comments as Brush reads them ("Vertical axis: y" means -y, the training
    // frame's y points down; "x" is +x, "z" is -z; three numbers are the direction itself), or null when none does.
    static float[] upFromComments(List<String> comments) {
        float[] found = null;
        for (String comment : comments) {
            String lower = comment.toLowerCase(Locale.ROOT).trim();
            if (!lower.startsWith("vertical axis:")) {
                continue;
            }
            String rest = lower.substring("vertical axis:".length()).trim();
            switch (rest) {
                case "x":
                    found = new float[] {1, 0, 0};
                    break;
                case "y":
                    found = new float[] {0, -1, 0};
                    break;
                case "z":
                    found = new float[] {0, 0, -1};
                    break;
                default:
                    float[] numbers = numbers(rest);
                    if (numbers != null) {
                        found = numbers;
                    }
                    break;
            }
        }
        return found;
    }

    private static float[] numbers(String text) {
        String[] words = text.replace('[', ' ').replace(']', ' ').replace(',', ' ').trim().split("\\s+");
        if (words.length != 3) {
            return null;
        }
        float[] out = new float[3];
        try {
            for (int i = 0; i < 3; i++) {
                out[i] = Float.parseFloat(words[i]);
            }
        } catch (NumberFormatException bad) {
            return null;
        }
        double length = Math.sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2]);
        if (!(length > 1e-6)) {
            return null;
        }
        for (int i = 0; i < 3; i++) {
            out[i] /= length;
        }
        return out;
    }

    // Whether a file comment says Brush trained it with the Mip-Splatting filter.
    static boolean mipFromComments(List<String> comments) {
        boolean mip = false;
        for (String comment : comments) {
            String lower = comment.toLowerCase(Locale.ROOT).trim();
            if (lower.startsWith("splatrendermode:")) {
                mip = lower.substring("splatrendermode:".length()).trim().equals("mip");
            }
        }
        return mip;
    }

    // The up direction used: the file's own, else the training frame's -y (figure-file-up y) or +z (figure-file-up z).
    static float[] upOf(SplatCloud cloud, MeshFit.Up fallback) {
        if (cloud.up != null) {
            return cloud.up;
        }
        return fallback == MeshFit.Up.Z ? new float[] {0, 0, 1} : new float[] {0, -1, 0};
    }

    // The turn (row-major 3x3) that brings up to +y by the shortest way (half a turn about x when up is -y), then
    // turns the figure as MeshFit turns a y-up file (x and z negated), so its +z front faces the camera at angle 0.
    static double[] fitRotation(float[] up) {
        double ux = up[0];
        double uy = up[1];
        double uz = up[2];
        double length = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= length;
        uy /= length;
        uz /= length;
        double[] toUp;
        double ax = -uz;
        double az = ux;
        double sin = Math.sqrt(ax * ax + az * az);
        double cos = uy;
        if (sin < 1e-9) {
            toUp = cos > 0 ? new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1} : new double[] {1, 0, 0, 0, -1, 0, 0, 0, -1};
        } else {
            ax /= sin;
            az /= sin;
            double t = 1 - cos;
            toUp = new double[] {
                t * ax * ax + cos, -sin * az, t * ax * az,
                sin * az, cos, -sin * ax,
                t * ax * az, sin * ax, t * az * az + cos
            };
        }
        double[] fit = new double[9];
        for (int row = 0; row < 3; row++) {
            double sign = row == 1 ? 1 : -1;
            for (int column = 0; column < 3; column++) {
                fit[row * 3 + column] = sign * toUp[row * 3 + column];
            }
        }
        return fit;
    }

    // The cloud turned by rotation and framed as FigureMesh frames a mesh: centred on its vertical axis, the lowest
    // centre at y = 0, height 1. Works in place on the cloud's arrays (the given cloud must not be used after).
    static SplatCloud fit(SplatCloud cloud, double[] rotation) throws MeshFileException {
        float[] p = cloud.positions;
        float[] c = cloud.covariances;
        int n = cloud.count;
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        double[] full = new double[9];
        double[] scratch = new double[9];
        for (int i = 0; i < n; i++) {
            double x = p[i * 3];
            double y = p[i * 3 + 1];
            double z = p[i * 3 + 2];
            float tx = (float) (rotation[0] * x + rotation[1] * y + rotation[2] * z);
            float ty = (float) (rotation[3] * x + rotation[4] * y + rotation[5] * z);
            float tz = (float) (rotation[6] * x + rotation[7] * y + rotation[8] * z);
            p[i * 3] = tx;
            p[i * 3 + 1] = ty;
            p[i * 3 + 2] = tz;
            minX = Math.min(minX, tx);
            maxX = Math.max(maxX, tx);
            minY = Math.min(minY, ty);
            maxY = Math.max(maxY, ty);
            minZ = Math.min(minZ, tz);
            maxZ = Math.max(maxZ, tz);
            unpack(c, i * 6, full);
            turned(rotation, full, scratch, c, i * 6);
        }
        float tall = maxY - minY;
        if (!(tall > 0)) {
            throw new MeshFileException("The splat has no height along its up axis; try pcphone config figure-file-up "
                + (cloud.up == null ? "y or z" : "y"));
        }
        float centreX = (minX + maxX) / 2;
        float centreZ = (minZ + maxZ) / 2;
        float squared = tall * tall;
        for (int i = 0; i < n; i++) {
            p[i * 3] = (p[i * 3] - centreX) / tall;
            p[i * 3 + 1] = (p[i * 3 + 1] - minY) / tall;
            p[i * 3 + 2] = (p[i * 3 + 2] - centreZ) / tall;
            for (int k = 0; k < 6; k++) {
                c[i * 6 + k] /= squared;
            }
        }
        return new SplatCloud(n, p, c, cloud.rgba, cloud.shBands, cloud.mip, cloud.up);
    }

    // xx, xy, xz, yy, yz, zz as a full row-major 3x3.
    static void unpack(float[] c, int at, double[] full) {
        full[0] = c[at];
        full[1] = c[at + 1];
        full[2] = c[at + 2];
        full[3] = c[at + 1];
        full[4] = c[at + 3];
        full[5] = c[at + 4];
        full[6] = c[at + 2];
        full[7] = c[at + 4];
        full[8] = c[at + 5];
    }

    // R S R^T written back as xx, xy, xz, yy, yz, zz.
    private static void turned(double[] r, double[] s, double[] rs, float[] out, int at) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                rs[row * 3 + column] = r[row * 3] * s[column] + r[row * 3 + 1] * s[3 + column] + r[row * 3 + 2] * s[6 + column];
            }
        }
        int k = at;
        for (int row = 0; row < 3; row++) {
            for (int column = row; column < 3; column++) {
                out[k++] = (float) (rs[row * 3] * r[column * 3] + rs[row * 3 + 1] * r[column * 3 + 1] + rs[row * 3 + 2] * r[column * 3 + 2]);
            }
        }
    }
}
