package local.pcphone;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

// A figure's mesh kept for the live 3D drawing on the graphics chip (ArMeshRenderer), framed exactly as MeshRaster
// frames its pictures: +y up, the front facing -z, the vertical axis through the middle of its box at x = z = 0, the
// lowest point at y = 0 and the height 1, so the figure's height in metres is its only scale. Every vertex has a
// colour (the file's, the photos' paint, or MeshRaster's grey). lit: MeshRaster gives its pictures soft light (3D files,
// TripoSR); a mesh painted from photos is drawn unlit. ground: the front view drawn by MeshRaster, which stands for the
// figure where a picture is needed (the contact band, the shadow, the feet trim, the outline, the thumbnail).
// A splat figure (a Gaussian splat PLY) has splats instead of a mesh (mesh null), framed the same way (SplatMath.fit),
// drawn live by ArSplatRenderer; its ground picture is drawn by SplatRaster. A textured mesh (a GLB) also keeps its
// pictures (textures), and its parts are packed group by group, each with its material.
final class FigureMesh {

    final Mesh mesh;
    final SplatCloud splats;
    final FigureTextures textures;
    final boolean lit;
    final Bitmap ground;
    // The widest distance of a vertex (or splat centre) from the vertical axis, in heights.
    final float reach;
    private volatile List<MeshChunks.Packed> packed;
    private volatile java.nio.ByteBuffer packedSplats;

    private FigureMesh(Mesh mesh, SplatCloud splats, FigureTextures textures, boolean lit, Bitmap ground, float reach) {
        this.mesh = mesh;
        this.splats = splats;
        this.textures = textures;
        this.lit = lit;
        this.ground = ground;
        this.reach = reach;
    }

    // A framed splat figure (SplatMath.fit).
    static FigureMesh ofSplats(SplatCloud splats, Bitmap ground) {
        return new FigureMesh(null, splats, null, false, ground, splats.reach());
    }

    boolean isSplat() {
        return splats != null;
    }

    // The splats packed for the texture (SplatLive.pack): made once on the builder's worker (prepareSplats) and handed
    // out once for the upload; a later upload packs them again.
    java.nio.ByteBuffer takePackedSplats() {
        java.nio.ByteBuffer ready = packedSplats;
        packedSplats = null;
        return ready != null ? ready : SplatLive.pack(splats);
    }

    void prepareSplats() {
        packedSplats = SplatLive.pack(splats);
    }

    // Null when the mesh has no height (nothing to draw).
    static FigureMesh of(Mesh mesh, boolean lit, Bitmap ground) {
        return of(mesh, lit, ground, null);
    }

    // textures: the pictures of a textured mesh, or null.
    static FigureMesh of(Mesh mesh, boolean lit, Bitmap ground, FigureTextures textures) {
        Mesh framed = framed(mesh);
        if (framed == null) {
            return null;
        }
        float widest = 0;
        float[] p = framed.positions;
        for (int i = 0; i < p.length; i += 3) {
            widest = Math.max(widest, p[i] * p[i] + p[i + 2] * p[i + 2]);
        }
        return new FigureMesh(framed, null, textures != null && framed.textured() ? textures : null, lit, ground, (float) Math.sqrt(widest));
    }

    // The mesh moved and scaled as MeshRaster frames it (see above), with one colour per vertex; null without height.
    static Mesh framed(Mesh mesh) {
        float[] p = mesh.positions;
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < p.length; i += 3) {
            minX = Math.min(minX, p[i]);
            maxX = Math.max(maxX, p[i]);
            minY = Math.min(minY, p[i + 1]);
            maxY = Math.max(maxY, p[i + 1]);
            minZ = Math.min(minZ, p[i + 2]);
            maxZ = Math.max(maxZ, p[i + 2]);
        }
        float tall = maxY - minY;
        if (!(tall > 0)) {
            return null;
        }
        float centreX = (minX + maxX) / 2;
        float centreZ = (minZ + maxZ) / 2;
        float[] out = new float[p.length];
        for (int i = 0; i < p.length; i += 3) {
            out[i] = (p[i] - centreX) / tall;
            out[i + 1] = (p[i + 1] - minY) / tall;
            out[i + 2] = (p[i + 2] - centreZ) / tall;
        }
        return mesh.withPositions(out).withColours(coloursOf(mesh));
    }

    // The mesh's own vertex colours, or MeshRaster's grey for every vertex when it has none.
    static float[] coloursOf(Mesh mesh) {
        if (mesh.colours.length == mesh.positions.length) {
            return mesh.colours;
        }
        float[] grey = new float[mesh.positions.length];
        java.util.Arrays.fill(grey, MeshRaster.GREY);
        return grey;
    }

    // The colour of every vertex from a painter (HullPaint: the photos), at the vertex and its normal.
    static float[] painted(Mesh mesh, MeshRaster.Surface paint) {
        float[] p = mesh.positions;
        float[] normals = MeshRaster.vertexNormals(mesh);
        float[] colours = new float[p.length];
        for (int i = 0; i < p.length; i += 3) {
            int rgb = paint.rgb(p[i], p[i + 1], p[i + 2], normals[i], normals[i + 1], normals[i + 2]);
            colours[i] = ((rgb >> 16) & 0xFF) / 255f;
            colours[i + 1] = ((rgb >> 8) & 0xFF) / 255f;
            colours[i + 2] = (rgb & 0xFF) / 255f;
        }
        return colours;
    }

    int triangleCount() {
        return mesh == null ? 0 : mesh.triangleCount();
    }

    // The parts packed for the graphics chip: made once on the builder's worker (prepare) and handed out once for the
    // upload; a later upload (a new GL context at the next AR start) packs them again on its own thread.
    List<MeshChunks.Packed> takePacked() {
        List<MeshChunks.Packed> ready = packed;
        packed = null;
        return ready != null ? ready : pack();
    }

    void prepare() {
        packed = pack();
    }

    // The parts packed ahead are not needed (an animated figure is drawn skinned instead); an upload packs them again.
    void dropPacked() {
        packed = null;
    }

    boolean textured() {
        return textures != null;
    }

    private List<MeshChunks.Packed> pack() {
        float[] normals = MeshRaster.vertexNormals(mesh);
        List<MeshChunks.Packed> parts = new ArrayList<>();
        if (textures == null) {
            for (MeshChunks.Chunk chunk : MeshChunks.split(mesh.triangles, mesh.vertexCount(), MeshChunks.MAX_VERTICES)) {
                parts.add(MeshChunks.pack(chunk, mesh.positions, mesh.colours, normals));
            }
            return parts;
        }
        for (int group = 0; group < mesh.groupCount(); group++) {
            int material = mesh.groupMaterials[group];
            int drawnWith = textures.imageOf(material) >= 0 ? material : -1;
            for (MeshChunks.Chunk chunk : MeshChunks.split(mesh.groupTriangles(group), mesh.vertexCount(), MeshChunks.MAX_VERTICES)) {
                parts.add(MeshChunks.pack(chunk, mesh.positions, mesh.colours, normals, mesh.uvs, drawnWith));
            }
        }
        return parts;
    }

    static long bytes(List<MeshChunks.Packed> parts) {
        long total = 0;
        for (MeshChunks.Packed part : parts) {
            total += part.vertices.capacity() + part.indices.capacity();
        }
        return total;
    }
}
