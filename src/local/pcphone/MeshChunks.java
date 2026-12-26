package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

// A mesh cut into parts of at most MAX_VERTICES vertices each, so every part draws with 16-bit indices (core OpenGL ES
// 2, no extension): the triangles are taken in their order and a part closes when the next triangle would bring in too
// many vertices, so a vertex shared across a cut is repeated in both parts. Each part is packed for one vertex buffer
// (STRIDE bytes per vertex: position as three floats, colour as four unsigned bytes, normal as three signed bytes and
// one spare) and one index buffer (unsigned shorts).
final class MeshChunks {

    static final int MAX_VERTICES = 65535;
    static final int STRIDE = 20;
    static final int POSITION_OFFSET = 0;
    static final int COLOUR_OFFSET = 12;
    static final int NORMAL_OFFSET = 16;

    static final class Chunk {
        // The mesh's vertex number of each of this part's vertices.
        final int[] vertices;
        // The part's triangles, as numbers into vertices.
        final int[] indices;

        Chunk(int[] vertices, int[] indices) {
            this.vertices = vertices;
            this.indices = indices;
        }
    }

    static final class Packed {
        final ByteBuffer vertices;
        final ByteBuffer indices;
        final int indexCount;

        Packed(ByteBuffer vertices, ByteBuffer indices, int indexCount) {
            this.vertices = vertices;
            this.indices = indices;
            this.indexCount = indexCount;
        }
    }

    private MeshChunks() {
    }

    static List<Chunk> split(int[] triangles, int vertexCount, int maxVertices) {
        List<Chunk> chunks = new ArrayList<>();
        int[] local = new int[vertexCount];
        int[] stamp = new int[vertexCount];
        int part = 1;
        int[] vertices = new int[Math.min(vertexCount, maxVertices)];
        int used = 0;
        int[] indices = new int[Math.min(triangles.length, 3 * maxVertices)];
        int indexCount = 0;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int fresh = 0;
            for (int corner = 0; corner < 3; corner++) {
                int v = triangles[t + corner];
                if (stamp[v] != part && !repeatedBefore(triangles, t, corner)) {
                    fresh++;
                }
            }
            if (used + fresh > maxVertices) {
                chunks.add(new Chunk(java.util.Arrays.copyOf(vertices, used), java.util.Arrays.copyOf(indices, indexCount)));
                part++;
                used = 0;
                indexCount = 0;
            }
            for (int corner = 0; corner < 3; corner++) {
                int v = triangles[t + corner];
                if (stamp[v] != part) {
                    stamp[v] = part;
                    local[v] = used;
                    vertices[used++] = v;
                }
                if (indexCount == indices.length) {
                    indices = java.util.Arrays.copyOf(indices, indices.length * 2);
                }
                indices[indexCount++] = local[v];
            }
        }
        if (indexCount > 0) {
            chunks.add(new Chunk(java.util.Arrays.copyOf(vertices, used), java.util.Arrays.copyOf(indices, indexCount)));
        }
        return chunks;
    }

    private static boolean repeatedBefore(int[] triangles, int t, int corner) {
        for (int before = 0; before < corner; before++) {
            if (triangles[t + before] == triangles[t + corner]) {
                return true;
            }
        }
        return false;
    }

    // positions and normals three floats per vertex, colours three floats 0..1 per vertex (the mesh's numbering).
    static Packed pack(Chunk chunk, float[] positions, float[] colours, float[] normals) {
        ByteBuffer vertices = ByteBuffer.allocateDirect(chunk.vertices.length * STRIDE).order(ByteOrder.nativeOrder());
        for (int v : chunk.vertices) {
            vertices.putFloat(positions[v * 3]).putFloat(positions[v * 3 + 1]).putFloat(positions[v * 3 + 2]);
            vertices.put(unsignedByte(colours[v * 3])).put(unsignedByte(colours[v * 3 + 1])).put(unsignedByte(colours[v * 3 + 2])).put((byte) 255);
            vertices.put(signedByte(normals[v * 3])).put(signedByte(normals[v * 3 + 1])).put(signedByte(normals[v * 3 + 2])).put((byte) 0);
        }
        vertices.flip();
        ByteBuffer indices = ByteBuffer.allocateDirect(chunk.indices.length * 2).order(ByteOrder.nativeOrder());
        for (int index : chunk.indices) {
            indices.putShort((short) index);
        }
        indices.flip();
        return new Packed(vertices, indices, chunk.indices.length);
    }

    static byte unsignedByte(float share) {
        return (byte) Math.round(Math.max(0, Math.min(1, share)) * 255);
    }

    static byte signedByte(float value) {
        return (byte) Math.round(Math.max(-1, Math.min(1, value)) * 127);
    }

    // Bytes on the graphics chip for these parts: vertex and index buffers.
    static long bytes(List<Chunk> chunks) {
        long total = 0;
        for (Chunk chunk : chunks) {
            total += (long) chunk.vertices.length * STRIDE + 2L * chunk.indices.length;
        }
        return total;
    }
}
