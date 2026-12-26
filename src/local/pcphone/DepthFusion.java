package local.pcphone;

// A truncated signed distance field on the visual hull's voxel grid: every view's fitted depth (DepthFit) is
// integrated along its straight-on rays. A voxel in front of a view's surface counts as outside, one within
// TRUNCATION_VOXELS behind it as the surface band, one further behind is hidden from that view and not counted;
// each count is weighted by how squarely the view sees that surface. Only voxels in or at the hull are visited.
// The result is an occupancy field (1 inside, 0 outside, the surface at HullSurface.LEVEL) blurred once and never
// larger than the hull: a voxel no view sees keeps the hull's own value.
final class DepthFusion {

    static final double TRUNCATION_VOXELS = 3;
    static final float ACTIVE = 0.01f;

    private final HullGrid grid;
    private final float[] hull;
    private final float[] sum;
    private final float[] weight;
    private final double band;

    // hull: the hull's smoothed occupancy (HullGrid.smoothed).
    DepthFusion(HullGrid grid, float[] hull) {
        this.grid = grid;
        this.hull = hull;
        sum = new float[hull.length];
        weight = new float[hull.length];
        band = TRUNCATION_VOXELS * grid.voxel;
    }

    // depth and weights on the view's pixels (NaN depth: not seen).
    void integrate(HullView view, float[] depth, float[] weights) {
        int nx = grid.nx;
        int nz = grid.nz;
        double[] us = new double[nx * nz];
        double[] towards = new double[nx * nz];
        for (int iz = 0; iz < nz; iz++) {
            for (int ix = 0; ix < nx; ix++) {
                us[iz * nx + ix] = view.u(grid.x(ix), grid.z(iz));
                towards[iz * nx + ix] = view.toward(grid.x(ix), grid.z(iz));
            }
        }
        for (int iy = 0; iy < grid.ny; iy++) {
            double y = grid.y(iy);
            for (int column = 0; column < nx * nz; column++) {
                int at = iy * nx * nz + column;
                if (hull[at] <= ACTIVE) {
                    continue;
                }
                double toward = towards[column];
                int px = (int) Math.floor(view.pixelX(us[column]));
                int py = (int) Math.floor(view.pixelY(view.v(y, toward)));
                if (px < 0 || py < 0 || px >= view.width || py >= view.height) {
                    continue;
                }
                int pixel = py * view.width + px;
                float surface = depth[pixel];
                if (Float.isNaN(surface)) {
                    continue;
                }
                double distance = view.depth(y, toward) - surface;
                if (distance < -band) {
                    continue;
                }
                float w = weights[pixel];
                sum[at] += (float) (w * Math.min(1, distance / band));
                weight[at] += w;
            }
        }
    }

    // The fused occupancy, never above the hull's.
    float[] field() {
        float[] inside = new float[hull.length];
        for (int i = 0; i < inside.length; i++) {
            inside[i] = hull[i] <= ACTIVE ? 0 : weight[i] > 0 ? 0.5f - 0.5f * sum[i] / weight[i] : 1;
        }
        HullMath.blur(inside, grid.nx, grid.ny, grid.nz);
        for (int i = 0; i < inside.length; i++) {
            inside[i] = Math.min(inside[i], hull[i]);
        }
        return inside;
    }

    // Voxels inside the hull that the depth took out.
    int carved(float[] field) {
        int carved = 0;
        for (int i = 0; i < field.length; i++) {
            if (hull[i] > HullSurface.LEVEL && field[i] <= HullSurface.LEVEL) {
                carved++;
            }
        }
        return carved;
    }
}
