package local.pcphone;

import java.util.List;

// Colours the hull from the photos, per pixel of every drawn view (MeshRaster.Surface): a surface point takes its
// colour from the two pictures that see it best, those whose camera its normal faces most and from which it is not
// hidden behind another part of the hull (a depth test against the hull drawn from that picture), blended by how
// squarely each one sees it. A point no picture sees takes the picture it faces most, else light grey.
final class HullPaint implements MeshRaster.Surface {

    static final double MIN_FACING = 0.1;
    static final double HIDDEN_VOXELS = 2.5;
    static final int SHARPNESS = 4;
    static final int GREY = 0xB4B4B4;
    private static final int TRIES = 6;

    private final List<HullView> views;
    private final double[][] cameras;
    private final float[][] depths;
    private final double slack;
    private final double[] facing;
    private final boolean[] tried;
    private final float[] sample = new float[4];

    HullPaint(Mesh mesh, List<HullView> views, double voxel) {
        this.views = views;
        this.slack = HIDDEN_VOXELS * voxel;
        cameras = new double[views.size()][];
        depths = new float[views.size()][];
        for (int i = 0; i < views.size(); i++) {
            cameras[i] = views.get(i).towardCamera();
            depths[i] = depthMap(mesh, views.get(i));
        }
        facing = new double[views.size()];
        tried = new boolean[views.size()];
    }

    @Override
    public int rgb(float x, float y, float z, float nx, float ny, float nz) {
        int count = views.size();
        for (int i = 0; i < count; i++) {
            double[] d = cameras[i];
            facing[i] = nx * d[0] + ny * d[1] + nz * d[2];
            tried[i] = false;
        }
        double red = 0;
        double green = 0;
        double blue = 0;
        double weights = 0;
        int found = 0;
        for (int attempt = 0; attempt < Math.min(TRIES, count) && found < 2; attempt++) {
            int best = bestUntried();
            if (best < 0 || facing[best] < MIN_FACING) {
                break;
            }
            tried[best] = true;
            if (!sees(best, x, y, z) || !sample(views.get(best), x, y, z, sample) || sample[3] < 0.5f) {
                continue;
            }
            double weight = Math.pow(facing[best], SHARPNESS) * sample[3];
            red += sample[0] * weight;
            green += sample[1] * weight;
            blue += sample[2] * weight;
            weights += weight;
            found++;
        }
        if (weights > 0) {
            return pack(red / weights, green / weights, blue / weights);
        }
        java.util.Arrays.fill(tried, false);
        for (int attempt = 0; attempt < count; attempt++) {
            int best = bestUntried();
            tried[best] = true;
            if (sample(views.get(best), x, y, z, sample) && sample[3] >= 0.5f) {
                return pack(sample[0], sample[1], sample[2]);
            }
        }
        return GREY;
    }

    private int bestUntried() {
        int best = -1;
        for (int i = 0; i < facing.length; i++) {
            if (!tried[i] && (best < 0 || facing[i] > facing[best])) {
                best = i;
            }
        }
        return best;
    }

    // True when nothing of the hull lies in front of the point, seen from view i.
    boolean sees(int i, double x, double y, double z) {
        HullView view = views.get(i);
        double toward = view.toward(x, z);
        int px = (int) Math.floor(view.pixelX(view.u(x, z)));
        int py = (int) Math.floor(view.pixelY(view.v(y, toward)));
        if (px < 0 || py < 0 || px >= view.width || py >= view.height) {
            return false;
        }
        float nearest = depths[i][py * view.width + px];
        return nearest == -Float.MAX_VALUE || view.depth(y, toward) >= nearest - slack;
    }

    // The picture's colour at the point (r, g, b from 0 to 255, weighted by alpha so the background does not bleed in)
    // and its mean alpha (0 to 1) in sample; false when the point falls outside the picture.
    static boolean sample(HullView view, double x, double y, double z, float[] sample) {
        double fx = view.pixelX(view.u(x, z)) - 0.5;
        double fy = view.pixelY(view.v(y, view.toward(x, z))) - 0.5;
        int left = (int) Math.floor(fx);
        int top = (int) Math.floor(fy);
        if (left < -1 || top < -1 || left >= view.width || top >= view.height) {
            return false;
        }
        double ax = fx - left;
        double ay = fy - top;
        double r = 0;
        double g = 0;
        double b = 0;
        double alpha = 0;
        for (int dy = 0; dy < 2; dy++) {
            for (int dx = 0; dx < 2; dx++) {
                int px = left + dx;
                int py = top + dy;
                if (px < 0 || py < 0 || px >= view.width || py >= view.height) {
                    continue;
                }
                double share = (dx == 0 ? 1 - ax : ax) * (dy == 0 ? 1 - ay : ay);
                int pixel = view.argb[py * view.width + px];
                double a = (pixel >>> 24) / 255.0 * share;
                r += ((pixel >> 16) & 0xFF) * a;
                g += ((pixel >> 8) & 0xFF) * a;
                b += (pixel & 0xFF) * a;
                alpha += a;
            }
        }
        if (alpha <= 0) {
            sample[3] = 0;
            return true;
        }
        sample[0] = (float) (r / alpha);
        sample[1] = (float) (g / alpha);
        sample[2] = (float) (b / alpha);
        sample[3] = (float) alpha;
        return true;
    }

    private static int pack(double r, double g, double b) {
        return channel(r) << 16 | channel(g) << 8 | channel(b);
    }

    private static int channel(double value) {
        return (int) Math.max(0, Math.min(255, Math.round(value)));
    }

    // The nearest depth of the hull at every pixel of the view (-Float.MAX_VALUE where it shows nothing).
    static float[] depthMap(Mesh mesh, HullView view) {
        int width = view.width;
        int height = view.height;
        float[] map = new float[width * height];
        java.util.Arrays.fill(map, -Float.MAX_VALUE);
        float[] p = mesh.positions;
        int count = mesh.vertexCount();
        float[] sx = new float[count];
        float[] sy = new float[count];
        float[] sd = new float[count];
        for (int v = 0; v < count; v++) {
            double toward = view.toward(p[v * 3], p[v * 3 + 2]);
            sx[v] = (float) view.pixelX(view.u(p[v * 3], p[v * 3 + 2]));
            sy[v] = (float) view.pixelY(view.v(p[v * 3 + 1], toward));
            sd[v] = (float) view.depth(p[v * 3 + 1], toward);
        }
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            int a = t[i];
            int b = t[i + 1];
            int c = t[i + 2];
            float area = (sy[b] - sy[c]) * (sx[a] - sx[c]) + (sx[c] - sx[b]) * (sy[a] - sy[c]);
            if (Math.abs(area) < 1e-9f) {
                continue;
            }
            int left = Math.max(0, (int) Math.floor(Math.min(sx[a], Math.min(sx[b], sx[c]))));
            int right = Math.min(width - 1, (int) Math.ceil(Math.max(sx[a], Math.max(sx[b], sx[c]))));
            int up = Math.max(0, (int) Math.floor(Math.min(sy[a], Math.min(sy[b], sy[c]))));
            int down = Math.min(height - 1, (int) Math.ceil(Math.max(sy[a], Math.max(sy[b], sy[c]))));
            for (int y = up; y <= down; y++) {
                float py = y + 0.5f;
                for (int x = left; x <= right; x++) {
                    float px = x + 0.5f;
                    float w0 = ((sy[b] - sy[c]) * (px - sx[c]) + (sx[c] - sx[b]) * (py - sy[c])) / area;
                    float w1 = ((sy[c] - sy[a]) * (px - sx[c]) + (sx[a] - sx[c]) * (py - sy[c])) / area;
                    float w2 = 1 - w0 - w1;
                    if (w0 < -1e-5f || w1 < -1e-5f || w2 < -1e-5f) {
                        continue;
                    }
                    float depth = w0 * sd[a] + w1 * sd[b] + w2 * sd[c];
                    int at = y * width + x;
                    if (depth > map[at]) {
                        map[at] = depth;
                    }
                }
            }
        }
        return map;
    }
}
