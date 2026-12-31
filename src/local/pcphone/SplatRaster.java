package local.pcphone;

// Draws a framed splat figure (SplatMath.fit) on the processor from any angle, in exactly the frame MeshRaster gives a
// mesh (the same turn, tilt, scale, width and centring from the splat centres), so its pictures stand in for it where a
// picture is needed (the front view for the shadow, feet trim, outline and thumbnail; all views for the processor
// drawing). Each splat is the same Gaussian ellipse as on the graphics chip (SplatLive, orthographic here), composited
// back to front.
final class SplatRaster {

    private final SplatCloud cloud;
    private final float centreX;
    private final float centreZ;
    private final float top;
    private final float bottom;
    private final float reach;

    SplatRaster(SplatCloud cloud) {
        this.cloud = cloud;
        float[] p = cloud.positions;
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < cloud.count; i++) {
            minX = Math.min(minX, p[i * 3]);
            maxX = Math.max(maxX, p[i * 3]);
            minY = Math.min(minY, p[i * 3 + 1]);
            maxY = Math.max(maxY, p[i * 3 + 1]);
            minZ = Math.min(minZ, p[i * 3 + 2]);
            maxZ = Math.max(maxZ, p[i * 3 + 2]);
        }
        centreX = (minX + maxX) / 2;
        centreZ = (minZ + maxZ) / 2;
        top = maxY;
        bottom = minY;
        float widest = 0;
        for (int i = 0; i < cloud.count; i++) {
            float dx = p[i * 3] - centreX;
            float dz = p[i * 3 + 2] - centreZ;
            widest = Math.max(widest, dx * dx + dz * dz);
        }
        reach = (float) Math.sqrt(widest);
    }

    // The width that holds the figure at every one of the elevations at this height (as MeshRaster).
    int widthFor(int height, double[] elevations) {
        int widest = 1;
        for (double elevation : elevations) {
            widest = Math.max(widest, ownWidth(height, elevation));
        }
        return widest;
    }

    private int ownWidth(int height, double elevationDegrees) {
        float tall = spanAt(elevationDegrees);
        if (tall <= 0) {
            return 1;
        }
        return Math.max(1, Math.round(height * 2 * reach / tall));
    }

    private float topAt(double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        // Past the top (|elevation| > 90) the figure is seen upside down: its bottom is then the picture's top.
        return (float) (Math.max(top * Math.cos(e), bottom * Math.cos(e)) + reach * Math.abs(Math.sin(e)));
    }

    private float spanAt(double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        return (float) ((top - bottom) * Math.abs(Math.cos(e)) + 2 * reach * Math.abs(Math.sin(e)));
    }

    // The linear map of MeshRaster's projection: {screen x, screen y (down), depth (larger nearer)} = rows . (x, y, z)
    // + offsets, rows row-major 3x3 then the three offsets.
    double[] projection(double angleDegrees, double elevationDegrees, int height, int width) {
        float tall = spanAt(elevationDegrees);
        double scale = tall <= 0 ? 0 : height / tall;
        double upper = topAt(elevationDegrees);
        double shift = (width - ownWidth(height, elevationDegrees)) / 2.0;
        double turn = Math.toRadians(-angleDegrees);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        double tilt = Math.toRadians(elevationDegrees);
        double tiltCos = Math.cos(tilt);
        double tiltSin = Math.sin(tilt);
        double[] rows = new double[12];
        double[][] units = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int k = 0; k < 3; k++) {
            double fx = -units[k][0];
            double fz = -units[k][2];
            double x = fx * cos + fz * sin;
            double toward = -fx * sin + fz * cos;
            double y = units[k][1];
            rows[k] = x * scale;
            rows[3 + k] = -(y * tiltCos - toward * tiltSin) * scale;
            rows[6 + k] = toward * tiltCos + y * tiltSin;
        }
        double[] origin = {centreX, 0, centreZ};
        rows[9] = (reach * scale + shift) - (rows[0] * origin[0] + rows[1] * origin[1] + rows[2] * origin[2]);
        rows[10] = upper * scale - (rows[3] * origin[0] + rows[4] * origin[1] + rows[5] * origin[2]);
        rows[11] = -(rows[6] * origin[0] + rows[7] * origin[1] + rows[8] * origin[2]);
        return rows;
    }

    MeshRaster.Picture draw(double angleDegrees, double elevationDegrees, int height, int width) {
        double[] m = projection(angleDegrees, elevationDegrees, height, width);
        int n = cloud.count;
        float[] p = cloud.positions;
        float[] c = cloud.covariances;
        int[] order = new int[n];
        double[] depthAxis = {m[6], m[7], m[8]};
        double axisLength = Math.sqrt(m[6] * m[6] + m[7] * m[7] + m[8] * m[8]);
        for (int k = 0; k < 3; k++) {
            depthAxis[k] /= axisLength;
        }
        SplatLive.sortBackToFront(p, n, depthAxis, order, new int[SplatLive.SORT_BUCKETS + 1]);
        float[] colour = new float[width * height * 4];
        double[] sigma = new double[9];
        double[] screenRows = {m[0], m[1], m[2], m[3], m[4], m[5], 0, 0, 0};
        for (int o = 0; o < n; o++) {
            int i = order[o];
            double x = p[i * 3];
            double y = p[i * 3 + 1];
            double z = p[i * 3 + 2];
            double sx = m[0] * x + m[1] * y + m[2] * z + m[9];
            double sy = m[3] * x + m[4] * y + m[5] * z + m[10];
            SplatMath.unpack(c, i * 6, sigma);
            double[] onScreen = SplatLive.sandwich(screenRows, sigma);
            double a = onScreen[0] + (cloud.mip ? SplatLive.MIP_BLUR_PX : SplatLive.BLUR_PX);
            double b = onScreen[1];
            double cc = onScreen[4] + (cloud.mip ? SplatLive.MIP_BLUR_PX : SplatLive.BLUR_PX);
            double det = a * cc - b * b;
            if (!(det > 0)) {
                continue;
            }
            double[] shape = SplatLive.ellipse(onScreen[0], onScreen[1], onScreen[4], cloud.mip);
            double opacity = cloud.opacity(i) * shape[4];
            double radius = Math.min(shape[0], Math.max(width, height));
            int left = Math.max(0, (int) Math.floor(sx - radius));
            int right = Math.min(width - 1, (int) Math.ceil(sx + radius));
            int upper = Math.max(0, (int) Math.floor(sy - radius));
            int lower = Math.min(height - 1, (int) Math.ceil(sy + radius));
            if (left > right || upper > lower) {
                continue;
            }
            double ia = cc / det;
            double ib = -b / det;
            double ic = a / det;
            int rgba = cloud.rgba[i];
            float r = (rgba & 0xFF) / 255f;
            float g = ((rgba >> 8) & 0xFF) / 255f;
            float bl = ((rgba >> 16) & 0xFF) / 255f;
            for (int py = upper; py <= lower; py++) {
                double dy = py + 0.5 - sy;
                for (int px = left; px <= right; px++) {
                    double dx = px + 0.5 - sx;
                    double power = -0.5 * (ia * dx * dx + 2 * ib * dx * dy + ic * dy * dy);
                    if (power < -0.5 * SplatLive.SIGMAS * SplatLive.SIGMAS) {
                        continue;
                    }
                    float alpha = (float) Math.min(0.99, opacity * Math.exp(power));
                    if (alpha < 1 / 255f) {
                        continue;
                    }
                    int at = (py * width + px) * 4;
                    float keep = 1 - alpha;
                    colour[at] = r * alpha + colour[at] * keep;
                    colour[at + 1] = g * alpha + colour[at + 1] * keep;
                    colour[at + 2] = bl * alpha + colour[at + 2] * keep;
                    colour[at + 3] = alpha + colour[at + 3] * keep;
                }
            }
        }
        int[] argb = new int[width * height];
        for (int k = 0; k < argb.length; k++) {
            float alpha = colour[k * 4 + 3];
            if (alpha <= 0) {
                continue;
            }
            argb[k] = channel(alpha) << 24 | channel(colour[k * 4] / alpha) << 16 | channel(colour[k * 4 + 1] / alpha) << 8 | channel(colour[k * 4 + 2] / alpha);
        }
        return new MeshRaster.Picture(argb, width, height);
    }

    private static int channel(float value) {
        return Math.round(Math.max(0, Math.min(1, value)) * 255);
    }
}
