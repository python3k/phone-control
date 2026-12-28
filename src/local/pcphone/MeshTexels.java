package local.pcphone;

// The pictures of a textured mesh for the processor's drawing (MeshRaster): one small copy of each picture as ARGB
// pixels (FigureTextures makes them at most VIEW_PX on a side, enough for views at most MeshFileBuilder.MAX_HEIGHT_PX
// tall), sampled bilinearly at glTF texture coordinates (v = 0 is the top row) with the material's wrap, times the
// vertex colour. Without Android types.
final class MeshTexels {

    static final int VIEW_PX = 1024;

    static final class Picture {
        final int[] argb;
        final int width;
        final int height;

        Picture(int[] argb, int width, int height) {
            this.argb = argb;
            this.width = width;
            this.height = height;
        }
    }

    private final Picture[] pictures;
    private final int[] materialPicture;
    private final int[] wrapS;
    private final int[] wrapT;

    // pictures: by image number (null where it could not be made); materials: the model's.
    MeshTexels(Picture[] pictures, java.util.List<GlbModel.Material> materials) {
        this.pictures = pictures;
        materialPicture = new int[materials.size()];
        wrapS = new int[materials.size()];
        wrapT = new int[materials.size()];
        for (int m = 0; m < materials.size(); m++) {
            GlbModel.Material material = materials.get(m);
            materialPicture[m] = material.image;
            wrapS[m] = material.wrapS;
            wrapT[m] = material.wrapT;
        }
    }

    // The picture's colour (0xRRGGBB) at (u, v) for this material; white when it has no picture.
    int rgb(int material, float u, float v) {
        if (material < 0 || material >= materialPicture.length || materialPicture[material] < 0) {
            return 0xFFFFFF;
        }
        Picture picture = pictures[materialPicture[material]];
        if (picture == null) {
            return 0xFFFFFF;
        }
        float x = wrap(u, wrapS[material]) * picture.width - 0.5f;
        float y = wrap(v, wrapT[material]) * picture.height - 0.5f;
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        float fx = x - x0;
        float fy = y - y0;
        int left = texel(x0, picture.width, wrapS[material]);
        int right = texel(x0 + 1, picture.width, wrapS[material]);
        int top = texel(y0, picture.height, wrapT[material]);
        int bottom = texel(y0 + 1, picture.height, wrapT[material]);
        int a = picture.argb[top * picture.width + left];
        int b = picture.argb[top * picture.width + right];
        int c = picture.argb[bottom * picture.width + left];
        int d = picture.argb[bottom * picture.width + right];
        int rgb = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            float upper = ((a >> shift) & 0xFF) * (1 - fx) + ((b >> shift) & 0xFF) * fx;
            float lower = ((c >> shift) & 0xFF) * (1 - fx) + ((d >> shift) & 0xFF) * fx;
            rgb |= Math.min(255, Math.round(upper * (1 - fy) + lower * fy)) << shift;
        }
        return rgb;
    }

    // A coordinate brought into 0..1 by the wrap mode.
    static float wrap(float t, int mode) {
        if (mode == GlbModel.WRAP_CLAMP) {
            return Math.max(0, Math.min(1, t));
        }
        float whole = (float) Math.floor(t);
        float inside = t - whole;
        if (mode == GlbModel.WRAP_MIRROR && ((long) whole & 1) != 0) {
            return 1 - inside;
        }
        return inside;
    }

    private static int texel(int at, int size, int mode) {
        if (mode == GlbModel.WRAP_REPEAT) {
            return Math.floorMod(at, size);
        }
        return Math.max(0, Math.min(size - 1, at));
    }

    // inSampleSize for BitmapFactory: the largest power of two that keeps the picture's longer side at least maxPx
    // (or 1); the decoded picture is then scaled down to maxPx exactly where it is still larger (scaledSize).
    static int sampleSize(int width, int height, int maxPx) {
        int longer = Math.max(width, height);
        int sample = 1;
        while (longer / (sample * 2) >= maxPx) {
            sample *= 2;
        }
        return sample;
    }

    // {width, height} with the longer side at most maxPx, the shape kept.
    static int[] scaledSize(int width, int height, int maxPx) {
        int longer = Math.max(width, height);
        if (longer <= maxPx) {
            return new int[] {width, height};
        }
        double scale = (double) maxPx / longer;
        return new int[] {Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale))};
    }

    // The largest power of two not above size (OpenGL ES 2 makes mipmaps only of such textures).
    static int powerOfTwoBelow(int size) {
        return Integer.highestOneBit(Math.max(1, size));
    }
}
