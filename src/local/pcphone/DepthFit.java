package local.pcphone;

import java.util.Arrays;

// Makes one view's model depth usable: the model gives relative inverse depth with an unknown scale and shift, so
// scale and shift are fitted (robust least squares, Tukey weights) to the visual hull's front depth seen from the
// same view, inside the silhouette away from its edge; where the hull is in front of the real surface (a hollow the
// silhouettes cannot carve) the fit treats it as an outlier. The fitted depth is then kept between where the ray
// enters the hull and where it leaves its first solid part; at the silhouette edge, or when the fit fails, the hull's
// own front is used. Each pixel also gets a weight: how squarely the fitted surface faces the camera.
final class DepthFit {

    static final double EDGE_VOXELS = 1.5;
    static final double SIGMA_FLOOR_VOXELS = 0.25;
    static final double TUKEY = 4.685;
    static final int ROUNDS = 8;
    static final int MIN_PIXELS = 50;
    static final int MAX_SAMPLES = 20000;
    static final float MIN_WEIGHT = 0.05f;

    static final class Fit {
        final boolean ok;
        final double scale;
        final double shift;
        final double rms;
        final int used;

        Fit(boolean ok, double scale, double shift, double rms, int used) {
            this.ok = ok;
            this.scale = scale;
            this.shift = shift;
            this.rms = rms;
            this.used = used;
        }
    }

    static final class Result {
        final float[] depth;
        final float[] weight;
        final Fit fit;
        final int deeper;

        Result(float[] depth, float[] weight, Fit fit, int deeper) {
            this.depth = depth;
            this.weight = weight;
            this.fit = fit;
            this.deeper = deeper;
        }
    }

    private DepthFit() {
    }

    // model: the model's depth on the view's pixels; front and back: the hull's entry and first exit
    // (HullDepthMaps); voxel: the grid's cell size.
    static Result apply(HullView view, float[] model, float[] front, float[] back, double voxel) {
        int edgePx = Math.max(2, (int) Math.round(EDGE_VOXELS * voxel * view.scale));
        boolean[] core = core(view, front, back, edgePx);
        Fit fit = fit(model, front, core, SIGMA_FLOOR_VOXELS * voxel);
        float[] depth = clamped(model, fit, front, back, core);
        int deeper = 0;
        for (int i = 0; i < depth.length; i++) {
            if (!Float.isNaN(depth[i]) && depth[i] < front[i] - voxel) {
                deeper++;
            }
        }
        return new Result(depth, facing(depth, view.width, view.height, view.scale), fit, deeper);
    }

    // Solid pixels at least edgePx inside the silhouette where the hull has both an entry and an exit.
    static boolean[] core(HullView view, float[] front, float[] back, int edgePx) {
        boolean[] outside = new boolean[view.width * view.height];
        for (int i = 0; i < outside.length; i++) {
            outside[i] = view.argb[i] >>> 24 < HullView.SOLID_ALPHA;
        }
        boolean[] near = HullMath.dilate(outside, view.width, view.height, edgePx);
        boolean[] core = new boolean[outside.length];
        for (int i = 0; i < core.length; i++) {
            core[i] = !near[i] && front[i] != HullDepthMaps.NONE && back[i] != HullDepthMaps.NONE;
        }
        return core;
    }

    // scale and shift so that scale * model + shift matches target where use is true; sigmaFloor keeps the Tukey
    // width from shrinking below the grid's precision.
    static Fit fit(float[] model, float[] target, boolean[] use, double sigmaFloor) {
        int count = 0;
        for (boolean each : use) {
            if (each) {
                count++;
            }
        }
        if (count < MIN_PIXELS) {
            return new Fit(false, 0, 0, 0, count);
        }
        int stride = Math.max(1, count / MAX_SAMPLES);
        int n = (count + stride - 1) / stride;
        double[] m = new double[n];
        double[] t = new double[n];
        int k = 0;
        int seen = 0;
        for (int i = 0; i < use.length && k < n; i++) {
            if (use[i] && seen++ % stride == 0) {
                m[k] = model[i];
                t[k] = target[i];
                k++;
            }
        }
        n = k;
        double spreadModel = spread(m, n);
        if (!(spreadModel > 1e-12)) {
            return new Fit(false, 0, 0, 0, n);
        }
        double scale = spread(t, n) / spreadModel;
        double[] residual = new double[n];
        for (int i = 0; i < n; i++) {
            residual[i] = t[i] - scale * m[i];
        }
        double shift = median(residual, n);
        double limit = 0;
        for (int round = 0; round < ROUNDS; round++) {
            for (int i = 0; i < n; i++) {
                residual[i] = Math.abs(t[i] - scale * m[i] - shift);
            }
            limit = TUKEY * Math.max(sigmaFloor, 1.4826 * median(residual.clone(), n));
            double sw = 0;
            double sm = 0;
            double st = 0;
            double smm = 0;
            double smt = 0;
            for (int i = 0; i < n; i++) {
                double r = residual[i] / limit;
                if (r >= 1) {
                    continue;
                }
                double w = (1 - r * r) * (1 - r * r);
                sw += w;
                sm += w * m[i];
                st += w * t[i];
                smm += w * m[i] * m[i];
                smt += w * m[i] * t[i];
            }
            double det = sw * smm - sm * sm;
            if (sw <= 0 || Math.abs(det) < 1e-18) {
                break;
            }
            scale = (sw * smt - sm * st) / det;
            shift = (st - scale * sm) / sw;
        }
        double squares = 0;
        int inliers = 0;
        for (int i = 0; i < n; i++) {
            double r = t[i] - scale * m[i] - shift;
            if (Math.abs(r) < limit) {
                squares += r * r;
                inliers++;
            }
        }
        boolean ok = scale > 0 && inliers >= MIN_PIXELS && !Double.isNaN(scale) && !Double.isNaN(shift);
        return new Fit(ok, scale, shift, inliers == 0 ? 0 : Math.sqrt(squares / inliers), inliers);
    }

    // The fitted depth kept between the hull's first exit and its entry; the hull's entry at the edge or without a
    // fit; NaN where the hull shows nothing.
    static float[] clamped(float[] model, Fit fit, float[] front, float[] back, boolean[] core) {
        float[] depth = new float[front.length];
        for (int i = 0; i < depth.length; i++) {
            if (front[i] == HullDepthMaps.NONE) {
                depth[i] = Float.NaN;
            } else if (!fit.ok || !core[i]) {
                depth[i] = front[i];
            } else {
                double d = Math.min(front[i], fit.scale * model[i] + fit.shift);
                if (back[i] != HullDepthMaps.NONE) {
                    d = Math.max(back[i], d);
                }
                depth[i] = (float) d;
            }
        }
        return depth;
    }

    // Per pixel the cosine between the surface normal and the view direction, from the depth's slope (pixels are
    // 1 / scale apart), at least MIN_WEIGHT; 0 where there is no depth.
    static float[] facing(float[] depth, int width, int height, double scale) {
        float[] weight = new float[depth.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int at = y * width + x;
                if (Float.isNaN(depth[at])) {
                    continue;
                }
                double gx = slope(depth, at, x > 0 ? at - 1 : -1, x + 1 < width ? at + 1 : -1) * scale;
                double gy = slope(depth, at, y > 0 ? at - width : -1, y + 1 < height ? at + width : -1) * scale;
                weight[at] = (float) Math.max(MIN_WEIGHT, 1 / Math.sqrt(1 + gx * gx + gy * gy));
            }
        }
        return weight;
    }

    private static double slope(float[] depth, int at, int before, int after) {
        boolean hasBefore = before >= 0 && !Float.isNaN(depth[before]);
        boolean hasAfter = after >= 0 && !Float.isNaN(depth[after]);
        if (hasBefore && hasAfter) {
            return (depth[after] - depth[before]) / 2.0;
        }
        if (hasAfter) {
            return depth[after] - depth[at];
        }
        if (hasBefore) {
            return depth[at] - depth[before];
        }
        return 0;
    }

    // The distance between the quartiles.
    private static double spread(double[] values, int n) {
        double[] sorted = Arrays.copyOf(values, n);
        Arrays.sort(sorted);
        return sorted[(3 * (n - 1)) / 4] - sorted[(n - 1) / 4];
    }

    private static double median(double[] values, int n) {
        Arrays.sort(values, 0, n);
        return n % 2 == 1 ? values[n / 2] : (values[n / 2 - 1] + values[n / 2]) / 2;
    }
}
