package local.pcphone;

// A figure's 3D shape: vertex positions (x, y, z), vertex colours (r, g, b from 0 to 1, or empty) and triangles as
// vertex index triples. A textured mesh (a GLB file) also has texture coordinates (u, v per vertex, glTF's: v = 0 is
// the image's top row) and its triangles in groups, each drawn with one material (groupStarts: the first triangle of
// each group, in order; groupMaterials: its material number, -1 for none); a plain mesh has none of these. In memory
// only.
final class Mesh {

    private static final int[] NO_GROUPS = new int[0];
    private static final float[] NO_UVS = new float[0];

    final float[] positions;
    final float[] colours;
    final int[] triangles;
    final float[] uvs;
    final int[] groupStarts;
    final int[] groupMaterials;

    Mesh(float[] positions, float[] colours, int[] triangles) {
        this(positions, colours, triangles, NO_UVS, NO_GROUPS, NO_GROUPS);
    }

    Mesh(float[] positions, float[] colours, int[] triangles, float[] uvs, int[] groupStarts, int[] groupMaterials) {
        this.positions = positions;
        this.colours = colours;
        this.triangles = triangles;
        this.uvs = uvs;
        this.groupStarts = groupStarts;
        this.groupMaterials = groupMaterials;
    }

    boolean textured() {
        return uvs.length > 0 && uvs.length / 2 == positions.length / 3;
    }

    int groupCount() {
        return groupStarts.length;
    }

    // The triangles of group g as a vertex index list (all triangles when the mesh has no groups).
    int[] groupTriangles(int group) {
        if (groupStarts.length == 0) {
            return triangles;
        }
        int from = groupStarts[group] * 3;
        int to = group + 1 < groupStarts.length ? groupStarts[group + 1] * 3 : triangles.length;
        return java.util.Arrays.copyOfRange(triangles, from, to);
    }

    // The material of every triangle (-1 for none).
    int[] triangleMaterials() {
        int[] materials = new int[triangleCount()];
        java.util.Arrays.fill(materials, -1);
        for (int g = 0; g < groupStarts.length; g++) {
            int to = g + 1 < groupStarts.length ? groupStarts[g + 1] : materials.length;
            java.util.Arrays.fill(materials, groupStarts[g], to, groupMaterials[g]);
        }
        return materials;
    }

    // Moved vertices; colours, texture coordinates, triangles and groups stay.
    Mesh withPositions(float[] moved) {
        return new Mesh(moved, colours, triangles, uvs, groupStarts, groupMaterials);
    }

    int vertexCount() {
        return positions.length / 3;
    }

    int triangleCount() {
        return triangles.length / 3;
    }

    Mesh withColours(float[] vertexColours) {
        return new Mesh(positions, vertexColours, triangles, uvs, groupStarts, groupMaterials);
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
