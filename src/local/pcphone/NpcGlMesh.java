package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

// A rigged GLB (GlbModel with a GlbRig) packed for the animated GPU view (NpcGlRenderer), without Android types: one
// interleaved vertex buffer for the whole mesh (STRIDE bytes per vertex: position three floats, normal three signed
// bytes and a spare, texture coordinates two floats, colour four unsigned bytes, four palette entries as unsigned shorts,
// four weights as unsigned bytes that sum to 255, the vertex's own number as an int for the morph offsets), one 32-bit
// index list per material group (OpenGL ES 3 draws them without the 16-bit split of MeshChunks), and the morph targets'
// offsets in one float texture of MORPH_TEXTURE_WIDTH texels a row (x y z and a spare), each target over its own span of
// vertices; at most MAX_MORPHS of them reach the shader.
final class NpcGlMesh {

    static final int STRIDE = 44;
    static final int POSITION_OFFSET = 0;
    static final int NORMAL_OFFSET = 12;
    static final int UV_OFFSET = 16;
    static final int COLOUR_OFFSET = 24;
    static final int JOINTS_OFFSET = 28;
    static final int WEIGHTS_OFFSET = 36;
    static final int VERTEX_OFFSET = 40;
    static final int MORPH_TEXTURE_WIDTH = 1024;
    static final int MAX_MORPHS = 64;

    final ByteBuffer vertices;
    final int vertexCount;
    final IntBuffer[] groupIndices;
    final int[] groupMaterials;
    final FloatBuffer morphTexels;
    final int morphRows;
    // Per morph (up to MAX_MORPHS): start vertex, end vertex, first texel.
    final int[] morphRanges;
    final int morphCount;
    // Per group: the centre of its vertices at rest (x, y, z), to draw see-through groups back to front.
    final float[] groupCentres;

    private NpcGlMesh(ByteBuffer vertices, int vertexCount, IntBuffer[] groupIndices, int[] groupMaterials, FloatBuffer morphTexels,
                      int morphRows, int[] morphRanges, int morphCount, float[] groupCentres) {
        this.groupCentres = groupCentres;
        this.vertices = vertices;
        this.vertexCount = vertexCount;
        this.groupIndices = groupIndices;
        this.groupMaterials = groupMaterials;
        this.morphTexels = morphTexels;
        this.morphRows = morphRows;
        this.morphRanges = morphRanges;
        this.morphCount = morphCount;
    }

    static NpcGlMesh pack(GlbModel model) {
        Mesh mesh = model.mesh;
        GlbRig rig = model.rig;
        int count = mesh.vertexCount();
        float[] normals = rig.normals != null ? rig.normals : MeshRaster.vertexNormals(mesh);
        boolean coloured = mesh.colours.length == count * 3;
        boolean uvs = mesh.textured();
        ByteBuffer v = ByteBuffer.allocateDirect(count * STRIDE).order(ByteOrder.nativeOrder());
        int[] quantized = new int[4];
        for (int i = 0; i < count; i++) {
            v.putFloat(mesh.positions[i * 3]).putFloat(mesh.positions[i * 3 + 1]).putFloat(mesh.positions[i * 3 + 2]);
            v.put(MeshChunks.signedByte(normals[i * 3])).put(MeshChunks.signedByte(normals[i * 3 + 1])).put(MeshChunks.signedByte(normals[i * 3 + 2])).put((byte) 0);
            v.putFloat(uvs ? mesh.uvs[i * 2] : 0).putFloat(uvs ? mesh.uvs[i * 2 + 1] : 0);
            for (int c = 0; c < 3; c++) {
                v.put(MeshChunks.unsignedByte(coloured ? mesh.colours[i * 3 + c] : MeshRaster.GREY));
            }
            v.put((byte) 255);
            for (int k = 0; k < 4; k++) {
                v.putShort(rig.vertexJoints[i * 4 + k]);
            }
            quantize(rig.vertexWeights, i * 4, quantized);
            for (int k = 0; k < 4; k++) {
                v.put((byte) quantized[k]);
            }
            v.putInt(i);
        }
        v.flip();
        int groups = Math.max(1, mesh.groupCount());
        IntBuffer[] indices = new IntBuffer[groups];
        int[] materials = new int[groups];
        float[] centres = new float[groups * 3];
        for (int g = 0; g < groups; g++) {
            int[] triangles = mesh.groupCount() == 0 ? mesh.triangles : mesh.groupTriangles(g);
            for (int corner : triangles) {
                for (int k = 0; k < 3; k++) {
                    centres[g * 3 + k] += mesh.positions[corner * 3 + k] / Math.max(1, triangles.length);
                }
            }
            ByteBuffer bytes = ByteBuffer.allocateDirect(triangles.length * 4).order(ByteOrder.nativeOrder());
            IntBuffer list = bytes.asIntBuffer();
            list.put(triangles);
            list.flip();
            indices[g] = list;
            materials[g] = mesh.groupCount() == 0 ? -1 : mesh.groupMaterials[g];
        }
        int morphs = Math.min(MAX_MORPHS, rig.morphs.size());
        int[] ranges = new int[morphs * 3];
        int texels = 0;
        for (int m = 0; m < morphs; m++) {
            GlbRig.Morph morph = rig.morphs.get(m);
            ranges[m * 3] = morph.start;
            ranges[m * 3 + 1] = morph.end;
            ranges[m * 3 + 2] = texels;
            texels += morph.end - morph.start;
        }
        int rows = Math.max(1, (texels + MORPH_TEXTURE_WIDTH - 1) / MORPH_TEXTURE_WIDTH);
        FloatBuffer deltas = ByteBuffer.allocateDirect(rows * MORPH_TEXTURE_WIDTH * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int m = 0; m < morphs; m++) {
            float[] d = rig.morphs.get(m).deltas;
            for (int i = 0; i < d.length; i += 3) {
                deltas.put(d[i]).put(d[i + 1]).put(d[i + 2]).put(0);
            }
        }
        deltas.position(0);
        return new NpcGlMesh(v, count, indices, materials, deltas, rows, ranges, morphs, centres);
    }

    // Four weights (summing to 1) as bytes that sum to exactly 255: rounded, the remainder given to the largest.
    static void quantize(float[] weights, int at, int[] out) {
        int sum = 0;
        int largest = 0;
        for (int k = 0; k < 4; k++) {
            out[k] = Math.round(Math.max(0, Math.min(1, weights[at + k])) * 255);
            sum += out[k];
            if (weights[at + k] > weights[at + largest]) {
                largest = k;
            }
        }
        out[largest] = Math.max(0, out[largest] + 255 - sum);
    }

    long bytes() {
        long total = (long) vertices.capacity() + morphTexels.capacity() * 4L;
        for (IntBuffer list : groupIndices) {
            total += list.capacity() * 4L;
        }
        return total;
    }
}
