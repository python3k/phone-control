package local.pcphone;

import java.util.List;

// What moves in a GLB (GlbReader), next to its mesh (GlbModel.mesh, whose positions are the rest pose): every node with its
// name, parent and rest transform; the palette, one matrix per entry, that the mesh's vertices are bound to (each vertex
// to at most four entries with weights summing to 1): first the joints of every skin (world matrix times inverse bind
// matrix), then one entry per mesh node that is not skinned (world matrix times the inverse of its rest world matrix, as
// its vertices are stored in their rest world positions); the vertex normals in the rest pose when every primitive has
// them; the morph targets (position offsets over a span of vertices, named from the mesh's extras.targetNames as Blender
// writes them) and the animations (GlbClip). Plain Java, no Android types.
final class GlbRig {

    // One morph target: position offsets for the vertices start (inclusive) to end (exclusive), x y z each.
    static final class Morph {
        final String name;
        final int start;
        final int end;
        final float[] deltas;

        Morph(String name, int start, int end, float[] deltas) {
            this.name = name;
            this.start = start;
            this.end = end;
            this.deltas = deltas;
        }
    }

    final String[] names;
    final int[] parents;
    final float[] restT;
    final float[] restR;
    final float[] restS;
    // A node's fixed local matrix (a node written as a matrix, not animated); null for transform nodes.
    final float[][] fixed;
    // Nodes parents first.
    final int[] order;
    final int[] paletteNodes;
    // Per palette entry, 16 numbers (column-major): the inverse bind matrix of a joint, the inverse rest world matrix of a
    // plain mesh node.
    final float[] paletteInverse;
    final int jointCount;
    // Per vertex four palette entries and four weights.
    final short[] vertexJoints;
    final float[] vertexWeights;
    // Per vertex x y z in the rest pose, or null (then they come from the triangles).
    final float[] normals;
    final List<Morph> morphs;
    final float[] morphDefaults;
    // Per node: its mesh's first morph in morphs and how many (-1 and 0 for a node without one).
    final int[] nodeMorphStart;
    final int[] nodeMorphCount;
    final List<GlbClip> clips;
    // Per morph: the first morph of the same name (case aside) on any mesh, itself for the first; one weight by name
    // drives every mesh that has that target (the eyelashes blink with the lids).
    final int[] morphLead;

    GlbRig(String[] names, int[] parents, float[] restT, float[] restR, float[] restS, float[][] fixed, int[] paletteNodes,
           float[] paletteInverse, boolean[] rigid, int jointCount, short[] vertexJoints, float[] vertexWeights, float[] normals,
           List<Morph> morphs, float[] morphDefaults, int[] nodeMorphStart, int[] nodeMorphCount, List<GlbClip> clips) {
        this.names = names;
        this.parents = parents;
        this.restT = restT;
        this.restR = restR;
        this.restS = restS;
        this.fixed = fixed;
        this.order = order(parents);
        this.paletteNodes = paletteNodes;
        this.paletteInverse = paletteInverse;
        this.jointCount = jointCount;
        this.vertexJoints = vertexJoints;
        this.vertexWeights = vertexWeights;
        this.normals = normals;
        this.morphs = morphs;
        this.morphDefaults = morphDefaults;
        this.nodeMorphStart = nodeMorphStart;
        this.nodeMorphCount = nodeMorphCount;
        this.clips = clips;
        this.morphLead = new int[morphs.size()];
        for (int m = 0; m < morphLead.length; m++) {
            morphLead[m] = m;
            for (int k = 0; k < m; k++) {
                if (morphs.get(k).name.equalsIgnoreCase(morphs.get(m).name)) {
                    morphLead[m] = k;
                    break;
                }
            }
        }
        if (rigid != null) {
            float[] world = worlds(new NpcPose(this), new float[nodeCount() * 16]);
            for (int e = 0; e < paletteNodes.length; e++) {
                if (rigid[e]) {
                    float[] inverse = invert(world, paletteNodes[e] * 16);
                    System.arraycopy(inverse, 0, paletteInverse, e * 16, 16);
                }
            }
        }
    }

    int nodeCount() {
        return parents.length;
    }

    int paletteSize() {
        return paletteNodes.length;
    }

    int vertexCount() {
        return vertexWeights.length / 4;
    }

    // The node with this name, -1 when none.
    int node(String name) {
        for (int n = 0; n < names.length; n++) {
            if (name.equals(names[n])) {
                return n;
            }
        }
        return -1;
    }

    // Every node's world matrix (16 numbers each, column-major) for the pose, into world.
    float[] worlds(NpcPose pose, float[] world) {
        float[] local = new float[16];
        for (int n : order) {
            if (fixed[n] != null) {
                System.arraycopy(fixed[n], 0, local, 0, 16);
            } else {
                trs(pose.t, pose.r, pose.s, n, local);
            }
            int parent = parents[n];
            if (parent < 0) {
                System.arraycopy(local, 0, world, n * 16, 16);
            } else {
                multiply(world, parent * 16, local, 0, world, n * 16);
            }
        }
        return world;
    }

    // The world matrices of node and its ancestors only (root first), into world: enough for a chain's positions while one
    // of its bones turns, far cheaper than every node.
    void worldsAlong(NpcPose pose, int node, float[] world) {
        int depth = 0;
        for (int n = node; n >= 0; n = parents[n]) {
            depth++;
        }
        int[] path = new int[depth];
        for (int n = node, i = depth - 1; n >= 0; n = parents[n], i--) {
            path[i] = n;
        }
        float[] local = new float[16];
        for (int n : path) {
            if (fixed[n] != null) {
                System.arraycopy(fixed[n], 0, local, 0, 16);
            } else {
                trs(pose.t, pose.r, pose.s, n, local);
            }
            if (parents[n] < 0) {
                System.arraycopy(local, 0, world, n * 16, 16);
            } else {
                multiply(world, parents[n] * 16, local, 0, world, n * 16);
            }
        }
    }

    // The palette for the pose (16 numbers per entry, column-major) into out; world is scratch of 16 per node.
    float[] palette(NpcPose pose, float[] world, float[] out) {
        worlds(pose, world);
        for (int e = 0; e < paletteNodes.length; e++) {
            multiply(world, paletteNodes[e] * 16, paletteInverse, e * 16, out, e * 16);
        }
        return out;
    }

    // A vertex moved by the palette: sum of weight * entry * (position + morph offsets), as the vertex shader does.
    float[] skin(float[] palette, float[] positions, int vertex, float[] weights) {
        float x = positions[vertex * 3];
        float y = positions[vertex * 3 + 1];
        float z = positions[vertex * 3 + 2];
        for (int m = 0; m < morphs.size() && weights != null; m++) {
            Morph morph = morphs.get(m);
            if (vertex >= morph.start && vertex < morph.end) {
                int at = (vertex - morph.start) * 3;
                x += weights[m] * morph.deltas[at];
                y += weights[m] * morph.deltas[at + 1];
                z += weights[m] * morph.deltas[at + 2];
            }
        }
        float[] out = new float[3];
        for (int k = 0; k < 4; k++) {
            float w = vertexWeights[vertex * 4 + k];
            if (w == 0) {
                continue;
            }
            int e = (vertexJoints[vertex * 4 + k] & 0xFFFF) * 16;
            out[0] += w * (palette[e] * x + palette[e + 4] * y + palette[e + 8] * z + palette[e + 12]);
            out[1] += w * (palette[e + 1] * x + palette[e + 5] * y + palette[e + 9] * z + palette[e + 13]);
            out[2] += w * (palette[e + 2] * x + palette[e + 6] * y + palette[e + 10] * z + palette[e + 14]);
        }
        return out;
    }

    // Translation * rotation * scale of node n, column-major, into out.
    static void trs(float[] t, float[] r, float[] s, int n, float[] out) {
        float x = r[n * 4];
        float y = r[n * 4 + 1];
        float z = r[n * 4 + 2];
        float w = r[n * 4 + 3];
        float sx = s[n * 3];
        float sy = s[n * 3 + 1];
        float sz = s[n * 3 + 2];
        out[0] = (1 - 2 * (y * y + z * z)) * sx;
        out[1] = (2 * (x * y + z * w)) * sx;
        out[2] = (2 * (x * z - y * w)) * sx;
        out[3] = 0;
        out[4] = (2 * (x * y - z * w)) * sy;
        out[5] = (1 - 2 * (x * x + z * z)) * sy;
        out[6] = (2 * (y * z + x * w)) * sy;
        out[7] = 0;
        out[8] = (2 * (x * z + y * w)) * sz;
        out[9] = (2 * (y * z - x * w)) * sz;
        out[10] = (1 - 2 * (x * x + y * y)) * sz;
        out[11] = 0;
        out[12] = t[n * 3];
        out[13] = t[n * 3 + 1];
        out[14] = t[n * 3 + 2];
        out[15] = 1;
    }

    static float[] multiplyNew(float[] a, float[] b) {
        float[] out = new float[16];
        multiply(a, 0, b, 0, out, 0);
        return out;
    }

    // out[oo..] = a[ao..] * b[bo..], 4x4 column-major; out may not overlap b.
    static void multiply(float[] a, int ao, float[] b, int bo, float[] out, int oo) {
        float[] m = new float[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) {
                    sum += a[ao + k * 4 + row] * b[bo + column * 4 + k];
                }
                m[column * 4 + row] = sum;
            }
        }
        System.arraycopy(m, 0, out, oo, 16);
    }

    // The inverse of a 4x4 matrix (column-major, at offset); the identity when it has none.
    static float[] invert(float[] m, int at) {
        double[] a = new double[16];
        for (int i = 0; i < 16; i++) {
            a[i] = m[at + i];
        }
        double[] inv = new double[16];
        inv[0] = a[5] * a[10] * a[15] - a[5] * a[11] * a[14] - a[9] * a[6] * a[15] + a[9] * a[7] * a[14] + a[13] * a[6] * a[11] - a[13] * a[7] * a[10];
        inv[4] = -a[4] * a[10] * a[15] + a[4] * a[11] * a[14] + a[8] * a[6] * a[15] - a[8] * a[7] * a[14] - a[12] * a[6] * a[11] + a[12] * a[7] * a[10];
        inv[8] = a[4] * a[9] * a[15] - a[4] * a[11] * a[13] - a[8] * a[5] * a[15] + a[8] * a[7] * a[13] + a[12] * a[5] * a[11] - a[12] * a[7] * a[9];
        inv[12] = -a[4] * a[9] * a[14] + a[4] * a[10] * a[13] + a[8] * a[5] * a[14] - a[8] * a[6] * a[13] - a[12] * a[5] * a[10] + a[12] * a[6] * a[9];
        inv[1] = -a[1] * a[10] * a[15] + a[1] * a[11] * a[14] + a[9] * a[2] * a[15] - a[9] * a[3] * a[14] - a[13] * a[2] * a[11] + a[13] * a[3] * a[10];
        inv[5] = a[0] * a[10] * a[15] - a[0] * a[11] * a[14] - a[8] * a[2] * a[15] + a[8] * a[3] * a[14] + a[12] * a[2] * a[11] - a[12] * a[3] * a[10];
        inv[9] = -a[0] * a[9] * a[15] + a[0] * a[11] * a[13] + a[8] * a[1] * a[15] - a[8] * a[3] * a[13] - a[12] * a[1] * a[11] + a[12] * a[3] * a[9];
        inv[13] = a[0] * a[9] * a[14] - a[0] * a[10] * a[13] - a[8] * a[1] * a[14] + a[8] * a[2] * a[13] + a[12] * a[1] * a[10] - a[12] * a[2] * a[9];
        inv[2] = a[1] * a[6] * a[15] - a[1] * a[7] * a[14] - a[5] * a[2] * a[15] + a[5] * a[3] * a[14] + a[13] * a[2] * a[7] - a[13] * a[3] * a[6];
        inv[6] = -a[0] * a[6] * a[15] + a[0] * a[7] * a[14] + a[4] * a[2] * a[15] - a[4] * a[3] * a[14] - a[12] * a[2] * a[7] + a[12] * a[3] * a[6];
        inv[10] = a[0] * a[5] * a[15] - a[0] * a[7] * a[13] - a[4] * a[1] * a[15] + a[4] * a[3] * a[13] + a[12] * a[1] * a[7] - a[12] * a[3] * a[5];
        inv[14] = -a[0] * a[5] * a[14] + a[0] * a[6] * a[13] + a[4] * a[1] * a[14] - a[4] * a[2] * a[13] - a[12] * a[1] * a[6] + a[12] * a[2] * a[5];
        inv[3] = -a[1] * a[6] * a[11] + a[1] * a[7] * a[10] + a[5] * a[2] * a[11] - a[5] * a[3] * a[10] - a[9] * a[2] * a[7] + a[9] * a[3] * a[6];
        inv[7] = a[0] * a[6] * a[11] - a[0] * a[7] * a[10] - a[4] * a[2] * a[11] + a[4] * a[3] * a[10] + a[8] * a[2] * a[7] - a[8] * a[3] * a[6];
        inv[11] = -a[0] * a[5] * a[11] + a[0] * a[7] * a[9] + a[4] * a[1] * a[11] - a[4] * a[3] * a[9] - a[8] * a[1] * a[7] + a[8] * a[3] * a[5];
        inv[15] = a[0] * a[5] * a[10] - a[0] * a[6] * a[9] - a[4] * a[1] * a[10] + a[4] * a[2] * a[9] + a[8] * a[1] * a[6] - a[8] * a[2] * a[5];
        double det = a[0] * inv[0] + a[1] * inv[4] + a[2] * inv[8] + a[3] * inv[12];
        float[] out = new float[16];
        if (Math.abs(det) < 1e-20) {
            out[0] = 1;
            out[5] = 1;
            out[10] = 1;
            out[15] = 1;
            return out;
        }
        for (int i = 0; i < 16; i++) {
            out[i] = (float) (inv[i] / det);
        }
        return out;
    }

    // Parents before children: the roots in order, then breadth first.
    static int[] order(int[] parents) {
        int n = parents.length;
        int[] out = new int[n];
        boolean[] placed = new boolean[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (parents[i] < 0) {
                out[count++] = i;
                placed[i] = true;
            }
        }
        for (int head = 0; head < count; head++) {
            int node = out[head];
            for (int c = 0; c < n; c++) {
                if (!placed[c] && parents[c] == node) {
                    out[count++] = c;
                    placed[c] = true;
                }
            }
        }
        for (int i = 0; i < n && count < n; i++) {
            if (!placed[i]) {
                out[count++] = i;
            }
        }
        return out;
    }
}
