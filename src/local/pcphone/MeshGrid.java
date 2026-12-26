package local.pcphone;

// The density grid TripoSR's decoder is asked about: n points per side from -RADIUS to RADIUS on each axis, numbered
// (i * n + j) * n + k for the point (x_i, y_j, z_k). It is queried slice by slice, whole x planes at a time, so the
// points in memory stay at most MAX_POINTS.
final class MeshGrid {

    static final float RADIUS = 0.87f;
    static final int MAX_POINTS = 65536;

    private MeshGrid() {
    }

    // How many x planes one query takes; at least one.
    static int planesPerSlice(int n) {
        return Math.max(1, MAX_POINTS / (n * n));
    }

    static int slices(int n) {
        int planes = planesPerSlice(n);
        return (n + planes - 1) / planes;
    }

    static float coordinate(int index, int n) {
        return n <= 1 ? 0 : -RADIUS + 2 * RADIUS * index / (n - 1);
    }

    // The points of x planes first to first + planes - 1 (clipped to the grid), x y z each, in grid order.
    static float[] slicePoints(int n, int first, int planes) {
        int last = Math.min(n, first + planes);
        float[] points = new float[(last - first) * n * n * 3];
        int at = 0;
        for (int i = first; i < last; i++) {
            float x = coordinate(i, n);
            for (int j = 0; j < n; j++) {
                float y = coordinate(j, n);
                for (int k = 0; k < n; k++) {
                    points[at++] = x;
                    points[at++] = y;
                    points[at++] = coordinate(k, n);
                }
            }
        }
        return points;
    }
}
