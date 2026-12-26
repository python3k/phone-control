package local.pcphone;

// The surface of a density grid (MeshGrid's numbering) at one level, as the phone trial made it (naive surface nets,
// docs/npc-360.md): one vertex in every cell the surface crosses, at the mean of its edge crossings, and two triangles
// joining the four cells around every grid edge the surface crosses. Smoother than marching cubes at the same grid,
// needs no case tables and never leaves cracks.
final class SurfaceNets {

    static final float TRIPOSR_LEVEL = 25f;
    private static final int[][] CORNERS = {
        {0, 0, 0}, {0, 0, 1}, {0, 1, 0}, {0, 1, 1}, {1, 0, 0}, {1, 0, 1}, {1, 1, 0}, {1, 1, 1}
    };
    private static final int[][] EDGES = edges();

    private SurfaceNets() {
    }

    // Vertices in the grid's own coordinates (-radius to radius); inside is where density is above level.
    static Mesh extract(float[] density, int n, float level, float radius) {
        int cells = n - 1;
        int[] cellVertex = new int[cells * cells * cells];
        java.util.Arrays.fill(cellVertex, -1);
        FloatList positions = new FloatList();
        float scale = 2 * radius / (n - 1);
        int vertices = 0;
        for (int i = 0; i < cells; i++) {
            for (int j = 0; j < cells; j++) {
                for (int k = 0; k < cells; k++) {
                    int insideCorners = 0;
                    for (int[] corner : CORNERS) {
                        if (density[index(n, i + corner[0], j + corner[1], k + corner[2])] > level) {
                            insideCorners++;
                        }
                    }
                    if (insideCorners == 0 || insideCorners == 8) {
                        continue;
                    }
                    float sumX = 0;
                    float sumY = 0;
                    float sumZ = 0;
                    int crossings = 0;
                    for (int[] edge : EDGES) {
                        int[] a = CORNERS[edge[0]];
                        int[] b = CORNERS[edge[1]];
                        float fa = density[index(n, i + a[0], j + a[1], k + a[2])] - level;
                        float fb = density[index(n, i + b[0], j + b[1], k + b[2])] - level;
                        if ((fa > 0) == (fb > 0)) {
                            continue;
                        }
                        float t = Math.max(0, Math.min(1, fa / (fa - fb)));
                        sumX += i + a[0] + (b[0] - a[0]) * t;
                        sumY += j + a[1] + (b[1] - a[1]) * t;
                        sumZ += k + a[2] + (b[2] - a[2]) * t;
                        crossings++;
                    }
                    positions.add(sumX / crossings * scale - radius);
                    positions.add(sumY / crossings * scale - radius);
                    positions.add(sumZ / crossings * scale - radius);
                    cellVertex[(i * cells + j) * cells + k] = vertices++;
                }
            }
        }
        IntList triangles = new IntList();
        int[] p = new int[3];
        for (int axis = 0; axis < 3; axis++) {
            int other1 = axis == 0 ? 1 : 0;
            int other2 = axis == 2 ? 1 : 2;
            for (p[axis] = 0; p[axis] < n - 1; p[axis]++) {
                for (p[other1] = 1; p[other1] < n - 1; p[other1]++) {
                    for (p[other2] = 1; p[other2] < n - 1; p[other2]++) {
                        boolean here = density[index(n, p[0], p[1], p[2])] > level;
                        int nextIndex = axis == 0 ? index(n, p[0] + 1, p[1], p[2]) : axis == 1 ? index(n, p[0], p[1] + 1, p[2]) : index(n, p[0], p[1], p[2] + 1);
                        boolean next = density[nextIndex] > level;
                        if (here == next) {
                            continue;
                        }
                        int[] quad = {
                            cell(cellVertex, cells, p, other1, other2, 1, 1),
                            cell(cellVertex, cells, p, other1, other2, 0, 1),
                            cell(cellVertex, cells, p, other1, other2, 0, 0),
                            cell(cellVertex, cells, p, other1, other2, 1, 0)
                        };
                        if (here != (axis == 1)) {
                            reverse(quad);
                        }
                        if (quad[0] < 0 || quad[1] < 0 || quad[2] < 0 || quad[3] < 0) {
                            continue;
                        }
                        triangles.add(quad[0]);
                        triangles.add(quad[1]);
                        triangles.add(quad[2]);
                        triangles.add(quad[0]);
                        triangles.add(quad[2]);
                        triangles.add(quad[3]);
                    }
                }
            }
        }
        return new Mesh(positions.toArray(), new float[0], triangles.toArray());
    }

    static int index(int n, int i, int j, int k) {
        return (i * n + j) * n + k;
    }

    private static int cell(int[] cellVertex, int cells, int[] p, int other1, int other2, int back1, int back2) {
        int[] c = {p[0], p[1], p[2]};
        c[other1] -= back1;
        c[other2] -= back2;
        return cellVertex[(c[0] * cells + c[1]) * cells + c[2]];
    }

    private static void reverse(int[] quad) {
        int first = quad[0];
        quad[0] = quad[3];
        quad[3] = first;
        int second = quad[1];
        quad[1] = quad[2];
        quad[2] = second;
    }

    private static int[][] edges() {
        int[][] found = new int[12][];
        int count = 0;
        for (int a = 0; a < 8; a++) {
            for (int b = a + 1; b < 8; b++) {
                int apart = Math.abs(CORNERS[a][0] - CORNERS[b][0]) + Math.abs(CORNERS[a][1] - CORNERS[b][1]) + Math.abs(CORNERS[a][2] - CORNERS[b][2]);
                if (apart == 1) {
                    found[count++] = new int[] {a, b};
                }
            }
        }
        return found;
    }

    static final class FloatList {
        private float[] items = new float[1024];
        private int size;

        void add(float value) {
            if (size == items.length) {
                items = java.util.Arrays.copyOf(items, size * 2);
            }
            items[size++] = value;
        }

        float[] toArray() {
            return java.util.Arrays.copyOf(items, size);
        }
    }

    static final class IntList {
        private int[] items = new int[1024];
        private int size;

        void add(int value) {
            if (size == items.length) {
                items = java.util.Arrays.copyOf(items, size * 2);
            }
            items[size++] = value;
        }

        int[] toArray() {
            return java.util.Arrays.copyOf(items, size);
        }
    }
}
