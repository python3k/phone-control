package local.pcphone;

// Turns a smoothed hull field into a closed triangle mesh: marching tetrahedra, the table-free member of the marching
// cubes family. Every cube of eight neighbouring voxel centres is split into six tetrahedra along its main diagonal
// (the same split in every cube, so neighbours share their faces' diagonals and the surface has no cracks); each
// tetrahedron the level crosses gives one triangle or two. Vertices on a grid edge are shared, and every triangle
// faces outward (its normal points from the inside corners to the outside ones). Only the largest part is kept.
final class HullSurface {

    static final float LEVEL = 0.5f;
    private static final int[][] TETRAHEDRA = {
        {0, 1, 3, 7}, {0, 1, 5, 7}, {0, 2, 3, 7}, {0, 2, 6, 7}, {0, 4, 5, 7}, {0, 4, 6, 7},
    };

    private HullSurface() {
    }

    static Mesh extract(float[] field, HullGrid grid) throws MeshFileException {
        int nx = grid.nx;
        int ny = grid.ny;
        int nz = grid.nz;
        MeshAccumulator mesh = new MeshAccumulator(MeshFiles.MAX_VERTICES, MeshFiles.MAX_TRIANGLES);
        EdgeVertices shared = new EdgeVertices(1 << 16);
        int[] corner = new int[8];
        float[] value = new float[8];
        int[] triangle = new int[3];
        for (int iy = 0; iy + 1 < ny; iy++) {
            for (int iz = 0; iz + 1 < nz; iz++) {
                for (int ix = 0; ix + 1 < nx; ix++) {
                    int inside = 0;
                    for (int c = 0; c < 8; c++) {
                        corner[c] = grid.index(ix + (c & 1), iy + ((c >> 1) & 1), iz + ((c >> 2) & 1));
                        value[c] = field[corner[c]];
                        if (value[c] > LEVEL) {
                            inside++;
                        }
                    }
                    if (inside == 0 || inside == 8) {
                        continue;
                    }
                    for (int[] tetra : TETRAHEDRA) {
                        tetrahedron(tetra, corner, value, field, grid, mesh, shared, triangle);
                    }
                }
            }
        }
        return mesh.finish().largestPart();
    }

    private static void tetrahedron(int[] tetra, int[] corner, float[] value, float[] field, HullGrid grid, MeshAccumulator mesh,
                                    EdgeVertices shared, int[] triangle) throws MeshFileException {
        int[] in = new int[4];
        int[] out = new int[4];
        int ins = 0;
        int outs = 0;
        for (int k : tetra) {
            if (value[k] > LEVEL) {
                in[ins++] = corner[k];
            } else {
                out[outs++] = corner[k];
            }
        }
        if (ins == 0 || outs == 0) {
            return;
        }
        if (ins == 1 || outs == 1) {
            boolean single = ins == 1;
            int lone = single ? in[0] : out[0];
            int[] others = single ? out : in;
            for (int i = 0; i < 3; i++) {
                triangle[i] = vertex(lone, others[i], field, grid, mesh, shared);
            }
            emit(triangle, in, ins, out, outs, grid, mesh);
            return;
        }
        int a = vertex(in[0], out[0], field, grid, mesh, shared);
        int b = vertex(in[0], out[1], field, grid, mesh, shared);
        int c = vertex(in[1], out[1], field, grid, mesh, shared);
        int d = vertex(in[1], out[0], field, grid, mesh, shared);
        triangle[0] = a;
        triangle[1] = b;
        triangle[2] = c;
        emit(triangle, in, ins, out, outs, grid, mesh);
        triangle[0] = a;
        triangle[1] = c;
        triangle[2] = d;
        emit(triangle, in, ins, out, outs, grid, mesh);
    }

    // Adds the triangle turned so its normal points from the inside corners toward the outside ones.
    private static void emit(int[] triangle, int[] in, int ins, int[] out, int outs, HullGrid grid, MeshAccumulator mesh)
        throws MeshFileException {
        float[] p = mesh.positionsSoFar();
        int a = triangle[0] * 3;
        int b = triangle[1] * 3;
        int c = triangle[2] * 3;
        double ux = p[b] - p[a];
        double uy = p[b + 1] - p[a + 1];
        double uz = p[b + 2] - p[a + 2];
        double vx = p[c] - p[a];
        double vy = p[c + 1] - p[a + 1];
        double vz = p[c + 2] - p[a + 2];
        double nx = uy * vz - uz * vy;
        double ny = uz * vx - ux * vz;
        double nz = ux * vy - uy * vx;
        double[] inside = centre(in, ins, grid);
        double[] outside = centre(out, outs, grid);
        double facing = nx * (outside[0] - inside[0]) + ny * (outside[1] - inside[1]) + nz * (outside[2] - inside[2]);
        if (facing < 0) {
            mesh.polygon(new int[] {triangle[0], triangle[2], triangle[1]}, 3);
        } else {
            mesh.polygon(triangle, 3);
        }
    }

    private static double[] centre(int[] indexes, int count, HullGrid grid) {
        double[] sum = new double[3];
        for (int i = 0; i < count; i++) {
            double[] at = position(indexes[i], grid);
            sum[0] += at[0];
            sum[1] += at[1];
            sum[2] += at[2];
        }
        return new double[] {sum[0] / count, sum[1] / count, sum[2] / count};
    }

    private static double[] position(int index, HullGrid grid) {
        int ix = index % grid.nx;
        int iz = (index / grid.nx) % grid.nz;
        int iy = index / (grid.nx * grid.nz);
        return new double[] {grid.x(ix), grid.y(iy), grid.z(iz)};
    }

    // The vertex where the level crosses the edge between two voxel centres, made once per edge.
    private static int vertex(int from, int to, float[] field, HullGrid grid, MeshAccumulator mesh, EdgeVertices shared)
        throws MeshFileException {
        long key = from < to ? (long) from << 32 | to : (long) to << 32 | from;
        int known = shared.get(key);
        if (known >= 0) {
            return known;
        }
        float a = field[from];
        float b = field[to];
        double t = (LEVEL - a) / (b - a);
        double[] p = position(from, grid);
        double[] q = position(to, grid);
        mesh.vertex((float) (p[0] + (q[0] - p[0]) * t), (float) (p[1] + (q[1] - p[1]) * t), (float) (p[2] + (q[2] - p[2]) * t));
        int made = mesh.vertexCount() - 1;
        shared.put(key, made);
        return made;
    }

    // Open addressing from an edge's key to its vertex.
    static final class EdgeVertices {
        private long[] keys;
        private int[] values;
        private int size;

        EdgeVertices(int capacity) {
            keys = new long[capacity];
            values = new int[capacity];
            java.util.Arrays.fill(values, -1);
        }

        int get(long key) {
            int mask = keys.length - 1;
            for (int at = slot(key, mask); ; at = (at + 1) & mask) {
                if (values[at] < 0) {
                    return -1;
                }
                if (keys[at] == key) {
                    return values[at];
                }
            }
        }

        void put(long key, int value) {
            if ((size + 1) * 2 > keys.length) {
                grow();
            }
            int mask = keys.length - 1;
            int at = slot(key, mask);
            while (values[at] >= 0 && keys[at] != key) {
                at = (at + 1) & mask;
            }
            if (values[at] < 0) {
                size++;
            }
            keys[at] = key;
            values[at] = value;
        }

        private void grow() {
            long[] oldKeys = keys;
            int[] oldValues = values;
            keys = new long[oldKeys.length * 2];
            values = new int[oldKeys.length * 2];
            java.util.Arrays.fill(values, -1);
            size = 0;
            for (int i = 0; i < oldKeys.length; i++) {
                if (oldValues[i] >= 0) {
                    put(oldKeys[i], oldValues[i]);
                }
            }
        }

        private static int slot(long key, int mask) {
            long mixed = key * 0x9E3779B97F4A7C15L;
            return (int) (mixed >>> 32) & mask;
        }
    }
}
