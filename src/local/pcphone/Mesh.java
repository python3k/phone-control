package local.pcphone;

// A figure's 3D shape: vertex positions (x, y, z), vertex colours (r, g, b from 0 to 1, or empty) and triangles as
// vertex index triples. In memory only.
final class Mesh {

    final float[] positions;
    final float[] colours;
    final int[] triangles;

    Mesh(float[] positions, float[] colours, int[] triangles) {
        this.positions = positions;
        this.colours = colours;
        this.triangles = triangles;
    }

    int vertexCount() {
        return positions.length / 3;
    }

    int triangleCount() {
        return triangles.length / 3;
    }

    Mesh withColours(float[] vertexColours) {
        return new Mesh(positions, vertexColours, triangles);
    }

    // TripoSR's frame (z up, the photo's subject facing +x) turned to +y up with the subject facing -z, as the trial's
    // export did (-90 degrees about x, then +90 about y): x' = -y, y' = z, z' = -x.
    Mesh upright() {
        float[] turned = new float[positions.length];
        for (int i = 0; i < positions.length; i += 3) {
            turned[i] = -positions[i + 1];
            turned[i + 1] = positions[i + 2];
            turned[i + 2] = -positions[i];
        }
        return new Mesh(turned, colours, triangles);
    }

    // Only the largest connected part (stray specks in the density field go), vertices renumbered.
    Mesh largestPart() {
        int count = vertexCount();
        if (count == 0) {
            return this;
        }
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        for (int t = 0; t < triangles.length; t += 3) {
            join(parent, triangles[t], triangles[t + 1]);
            join(parent, triangles[t + 1], triangles[t + 2]);
        }
        int[] size = new int[count];
        int biggest = 0;
        for (int i = 0; i < count; i++) {
            int root = root(parent, i);
            if (++size[root] > size[biggest]) {
                biggest = root;
            }
        }
        int[] renumbered = new int[count];
        int kept = 0;
        for (int i = 0; i < count; i++) {
            renumbered[i] = root(parent, i) == biggest ? kept++ : -1;
        }
        float[] keptPositions = new float[kept * 3];
        float[] keptColours = colours.length == 0 ? colours : new float[kept * 3];
        for (int i = 0; i < count; i++) {
            if (renumbered[i] >= 0) {
                System.arraycopy(positions, i * 3, keptPositions, renumbered[i] * 3, 3);
                if (keptColours.length > 0) {
                    System.arraycopy(colours, i * 3, keptColours, renumbered[i] * 3, 3);
                }
            }
        }
        int keptTriangles = 0;
        int[] all = new int[triangles.length];
        for (int t = 0; t < triangles.length; t += 3) {
            if (renumbered[triangles[t]] >= 0) {
                all[keptTriangles++] = renumbered[triangles[t]];
                all[keptTriangles++] = renumbered[triangles[t + 1]];
                all[keptTriangles++] = renumbered[triangles[t + 2]];
            }
        }
        int[] keptIndexes = new int[keptTriangles];
        System.arraycopy(all, 0, keptIndexes, 0, keptTriangles);
        return new Mesh(keptPositions, keptColours, keptIndexes);
    }

    private static void join(int[] parent, int a, int b) {
        int rootA = root(parent, a);
        int rootB = root(parent, b);
        if (rootA != rootB) {
            parent[rootA] = rootB;
        }
    }

    private static int root(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
}
