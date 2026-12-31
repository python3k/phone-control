package local.pcphone;

import java.util.List;

// What GlbReader found in one GLB file: the mesh (all its triangle primitives in the scene's pose, texture coordinates
// and one group per primitive), the materials the groups name and the embedded pictures, still encoded (JPEG or PNG;
// FigureTextures decodes them on the phone). In memory only.
final class GlbModel {

    static final int WRAP_REPEAT = 10497;
    static final int WRAP_CLAMP = 33071;
    static final int WRAP_MIRROR = 33648;

    // One material: the picture its base colour comes from (-1 for none), the base colour factor (r, g, b, a; already
    // multiplied into the vertex colours), whether it is unlit (KHR_materials_unlit: the light is baked into the
    // picture), how its texture coordinates wrap outside 0..1 (WRAP_*) and how its alpha counts (glTF alphaMode:
    // ALPHA_OPAQUE ignores it, ALPHA_MASK cuts below alphaCutoff, ALPHA_BLEND blends; only the GPU viewer uses it).
    static final class Material {
        final int image;
        final float[] baseColour;
        final boolean unlit;
        final int wrapS;
        final int wrapT;
        final int alphaMode;
        final float alphaCutoff;

        Material(int image, float[] baseColour, boolean unlit, int wrapS, int wrapT) {
            this(image, baseColour, unlit, wrapS, wrapT, ALPHA_OPAQUE, 0.5f);
        }

        Material(int image, float[] baseColour, boolean unlit, int wrapS, int wrapT, int alphaMode, float alphaCutoff) {
            this.image = image;
            this.baseColour = baseColour;
            this.unlit = unlit;
            this.wrapS = wrapS;
            this.wrapT = wrapT;
            this.alphaMode = alphaMode;
            this.alphaCutoff = alphaCutoff;
        }
    }

    static final int ALPHA_OPAQUE = 0;
    static final int ALPHA_MASK = 1;
    static final int ALPHA_BLEND = 2;

    // glTF's alphaMode word as ALPHA_*; anything else is OPAQUE (the default).
    static int alphaMode(Object word) {
        if ("MASK".equals(word)) {
            return ALPHA_MASK;
        }
        return "BLEND".equals(word) ? ALPHA_BLEND : ALPHA_OPAQUE;
    }

    static final class Image {
        final byte[] bytes;
        final String mimeType;

        Image(byte[] bytes, String mimeType) {
            this.bytes = bytes;
            this.mimeType = mimeType;
        }
    }

    final Mesh mesh;
    final List<Material> materials;
    final List<Image> images;
    // Skins, animations or morph targets the file has; the processor's views and the AR figure show the rest pose only.
    final boolean motionIgnored;
    // What moves (nodes, skins, morph targets, animations) for the animated GPU view; null for a still file.
    final GlbRig rig;
    // Primitives drawn as points or lines, left out.
    final int primitivesSkipped;

    GlbModel(Mesh mesh, List<Material> materials, List<Image> images, boolean motionIgnored, int primitivesSkipped) {
        this(mesh, materials, images, motionIgnored, primitivesSkipped, null);
    }

    GlbModel(Mesh mesh, List<Material> materials, List<Image> images, boolean motionIgnored, int primitivesSkipped, GlbRig rig) {
        this.rig = rig;
        this.mesh = mesh;
        this.materials = materials;
        this.images = images;
        this.motionIgnored = motionIgnored;
        this.primitivesSkipped = primitivesSkipped;
    }

    // Drawn with a picture: some group's material has one and the mesh has texture coordinates.
    boolean textured() {
        if (!mesh.textured()) {
            return false;
        }
        for (int material : mesh.groupMaterials) {
            if (material >= 0 && materials.get(material).image >= 0) {
                return true;
            }
        }
        return false;
    }

    // Every material that is used is unlit (the figure is drawn without the soft light, as its picture already has it).
    boolean unlit() {
        boolean any = false;
        for (int material : mesh.groupMaterials) {
            if (material < 0 || !materials.get(material).unlit) {
                return false;
            }
            any = true;
        }
        return any;
    }
}
