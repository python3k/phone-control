package local.pcphone;

// The voxel grid a visual hull is carved from: cellsHigh cells over the figure's height (y 0 to 1) plus PAD empty
// cells on every side, square across x and z and centred on the turning axis. Each voxel counts the views whose
// silhouette its centre falls outside; it is part of the hull while that count stays under the tolerance, so one
// stray AI view cannot cut away what the others show.
final class HullGrid {

    static final int PAD = 2;
    static final int FULL_COUNT = Byte.MAX_VALUE;

    final int nx;
    final int ny;
    final int nz;
    final double voxel;
    final byte[] misses;

    HullGrid(int cellsHigh, double halfWidth) {
        voxel = 1.0 / cellsHigh;
        int across = (int) Math.ceil(2 * halfWidth / voxel);
        nx = across + 2 * PAD;
        nz = nx;
        ny = cellsHigh + 2 * PAD;
        misses = new byte[nx * ny * nz];
    }

    double x(int ix) {
        return (ix - (nx - 1) / 2.0) * voxel;
    }

    double y(int iy) {
        return (iy - PAD + 0.5) * voxel;
    }

    double z(int iz) {
        return (iz - (nz - 1) / 2.0) * voxel;
    }

    int index(int ix, int iy, int iz) {
        return (iy * nz + iz) * nx + ix;
    }

    boolean kept(int index, int tolerance) {
        return misses[index] < tolerance;
    }

    // Per voxel: kept with this tolerance.
    boolean[] occupancy(int tolerance) {
        boolean[] kept = new boolean[misses.length];
        for (int i = 0; i < kept.length; i++) {
            kept[i] = misses[i] < tolerance;
        }
        return kept;
    }

    // Per voxel: kept if the view had not been carved (its own miss taken back); misses must be counted in full.
    boolean[] occupancyWithout(HullView view, int tolerance) {
        boolean[] kept = new boolean[misses.length];
        double[] us = new double[nx * nz];
        double[] towards = new double[nx * nz];
        columns(view, us, towards);
        for (int iy = 0; iy < ny; iy++) {
            double y = y(iy);
            for (int column = 0; column < nx * nz; column++) {
                int at = iy * nx * nz + column;
                boolean outside = !view.insideAt(view.pixelX(us[column]), view.pixelY(view.v(y, towards[column])));
                kept[at] = misses[at] - (outside ? 1 : 0) < tolerance;
            }
        }
        return kept;
    }

    // Kept, with at least one of its six neighbours carved (or off the grid).
    boolean onSurface(boolean[] kept, int ix, int iy, int iz) {
        if (!kept[index(ix, iy, iz)]) {
            return false;
        }
        if (ix == 0 || iy == 0 || iz == 0 || ix == nx - 1 || iy == ny - 1 || iz == nz - 1) {
            return true;
        }
        return !kept[index(ix - 1, iy, iz)] || !kept[index(ix + 1, iy, iz)] || !kept[index(ix, iy - 1, iz)]
            || !kept[index(ix, iy + 1, iz)] || !kept[index(ix, iy, iz - 1)] || !kept[index(ix, iy, iz + 1)];
    }

    int keptCount(int tolerance) {
        int kept = 0;
        for (byte miss : misses) {
            if (miss < tolerance) {
                kept++;
            }
        }
        return kept;
    }

    void reset() {
        java.util.Arrays.fill(misses, (byte) 0);
    }

    private void columns(HullView view, double[] us, double[] towards) {
        for (int iz = 0; iz < nz; iz++) {
            for (int ix = 0; ix < nx; ix++) {
                us[iz * nx + ix] = view.u(x(ix), z(iz));
                towards[iz * nx + ix] = view.toward(x(ix), z(iz));
            }
        }
    }

    // Counts one miss for every voxel still kept whose centre falls outside the view's grown silhouette; with
    // FULL_COUNT as the tolerance every miss is counted.
    void carve(HullView view, int tolerance) {
        double[] us = new double[nx * nz];
        double[] towards = new double[nx * nz];
        columns(view, us, towards);
        for (int iy = 0; iy < ny; iy++) {
            double y = y(iy);
            for (int column = 0; column < nx * nz; column++) {
                int at = iy * nx * nz + column;
                if (misses[at] >= tolerance) {
                    continue;
                }
                double px = view.pixelX(us[column]);
                double py = view.pixelY(view.v(y, towards[column]));
                if (!view.insideAt(px, py) && misses[at] < Byte.MAX_VALUE) {
                    misses[at]++;
                }
            }
        }
    }

    // Takes back the misses a full-count carve of the view (at its current placement) added.
    void uncarve(HullView view) {
        double[] us = new double[nx * nz];
        double[] towards = new double[nx * nz];
        columns(view, us, towards);
        for (int iy = 0; iy < ny; iy++) {
            double y = y(iy);
            for (int column = 0; column < nx * nz; column++) {
                int at = iy * nx * nz + column;
                if (misses[at] > 0 && !view.insideAt(view.pixelX(us[column]), view.pixelY(view.v(y, towards[column])))) {
                    misses[at]--;
                }
            }
        }
    }

    // {uMin, uMax, vMin, vMax} of the kept voxels (per voxel) seen from the view (voxel centres, grown by half a voxel); null
    // when none is kept.
    double[] box(HullView view, boolean[] kept) {
        double uMin = Double.MAX_VALUE;
        double uMax = -Double.MAX_VALUE;
        double vMin = Double.MAX_VALUE;
        double vMax = -Double.MAX_VALUE;
        for (int iy = 0; iy < ny; iy++) {
            for (int iz = 0; iz < nz; iz++) {
                for (int ix = 0; ix < nx; ix++) {
                    if (!onSurface(kept, ix, iy, iz)) {
                        continue;
                    }
                    double u = view.u(x(ix), z(iz));
                    double v = view.v(y(iy), view.toward(x(ix), z(iz)));
                    uMin = Math.min(uMin, u);
                    uMax = Math.max(uMax, u);
                    vMin = Math.min(vMin, v);
                    vMax = Math.max(vMax, v);
                }
            }
        }
        if (uMin > uMax) {
            return null;
        }
        double half = voxel / 2;
        return new double[] {uMin - half, uMax + half, vMin - half, vMax + half};
    }

    // The kept voxels seen from the view as a mask of its pixels (each voxel a square about one voxel wide).
    boolean[] footprint(HullView view, boolean[] kept) {
        boolean[] mask = new boolean[view.width * view.height];
        int reach = Math.max(0, (int) Math.ceil(voxel * view.scale / 2));
        for (int iy = 0; iy < ny; iy++) {
            for (int iz = 0; iz < nz; iz++) {
                for (int ix = 0; ix < nx; ix++) {
                    if (!onSurface(kept, ix, iy, iz)) {
                        continue;
                    }
                    double toward = view.toward(x(ix), z(iz));
                    int px = (int) Math.floor(view.pixelX(view.u(x(ix), z(iz))));
                    int py = (int) Math.floor(view.pixelY(view.v(y(iy), toward)));
                    for (int y = Math.max(0, py - reach); y <= Math.min(view.height - 1, py + reach); y++) {
                        for (int x = Math.max(0, px - reach); x <= Math.min(view.width - 1, px + reach); x++) {
                            mask[y * view.width + x] = true;
                        }
                    }
                }
            }
        }
        return mask;
    }

    // Occupancy (1 kept, 0 carved) blurred once, so the surface comes out smooth rather than blocky.
    float[] smoothed(int tolerance) {
        float[] field = new float[misses.length];
        for (int i = 0; i < field.length; i++) {
            field[i] = misses[i] < tolerance ? 1 : 0;
        }
        HullMath.blur(field, nx, ny, nz);
        return field;
    }
}
