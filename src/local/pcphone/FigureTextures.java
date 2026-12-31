package local.pcphone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.util.List;

// The pictures of a textured figure (a GLB), decoded on the phone from the bytes GlbReader found: a small copy of each
// for the processor's views (MeshTexels, at most MeshTexels.VIEW_PX) and, when the mesh is kept for the live drawing,
// the picture at the texture size setting (FigureTextureSettings: 4096 or 2048 on the longer side, decoded with
// inSampleSize where it can and scaled down the rest), held until ArMeshRenderer uploads it once and recycles it. A
// later upload (a new GL context at the next AR start) decodes it again from the bytes, which stay.
final class FigureTextures {

    private final List<GlbModel.Image> images;
    private final List<GlbModel.Material> materials;
    final MeshTexels texels;
    private final Bitmap[] ready;

    private FigureTextures(List<GlbModel.Image> images, List<GlbModel.Material> materials, MeshTexels texels, Bitmap[] ready) {
        this.images = images;
        this.materials = materials;
        this.texels = texels;
        this.ready = ready;
    }

    // forLive: the mesh is kept for the live drawing, so the full pictures are decoded now (at most maxPx).
    static FigureTextures decode(GlbModel model, int maxPx, boolean forLive) throws MeshFileException {
        int count = model.images.size();
        MeshTexels.Picture[] small = new MeshTexels.Picture[count];
        Bitmap[] ready = new Bitmap[count];
        try {
            for (int i = 0; i < count; i++) {
                if (!used(model, i)) {
                    continue;
                }
                Bitmap full = decode(model.images.get(i).bytes, forLive ? maxPx : MeshTexels.VIEW_PX);
                if (full == null) {
                    throw new MeshFileException("The GLB's picture " + (i + 1) + " could not be decoded");
                }
                small[i] = pixels(full, MeshTexels.VIEW_PX);
                if (forLive) {
                    ready[i] = full;
                } else {
                    full.recycle();
                }
            }
        } catch (OutOfMemoryError tooBig) {
            for (Bitmap one : ready) {
                if (one != null) {
                    one.recycle();
                }
            }
            throw new MeshFileException("The GLB's picture does not fit in memory; try 3D texture size 2048 in the settings");
        }
        return new FigureTextures(model.images, model.materials, new MeshTexels(small, model.materials), ready);
    }

    private static boolean used(GlbModel model, int image) {
        for (int material : model.mesh.groupMaterials) {
            if (material >= 0 && model.materials.get(material).image == image) {
                return true;
            }
        }
        return false;
    }

    // The picture with its longer side at most maxPx: decoded at the largest inSampleSize that keeps it at least that
    // large, then scaled down the rest of the way. Null when it is not a picture BitmapFactory reads.
    static Bitmap decode(byte[] bytes, int maxPx) {
        return decode(bytes, maxPx, true);
    }

    // premultiplied false keeps the colour of see-through texels as stored (the GPU viewer blends and cuts by alpha
    // itself; premultiplied, a texel with alpha 0 turns black, as the eyes' picture did).
    static Bitmap decode(byte[] bytes, int maxPx, boolean premultiplied) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = MeshTexels.sampleSize(bounds.outWidth, bounds.outHeight, maxPx);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inPremultiplied = premultiplied;
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (decoded == null) {
            return null;
        }
        // Scaling draws through a canvas, which premultiplies: a see-through picture kept as decoded stays as decoded,
        // at most twice maxPx (inSampleSize already halved it as far as that keeps maxPx).
        return !premultiplied && decoded.hasAlpha() ? decoded : scaled(decoded, maxPx);
    }

    // The bitmap itself when it fits maxPx, else a smaller copy (the original is recycled).
    static Bitmap scaled(Bitmap picture, int maxPx) {
        int[] size = MeshTexels.scaledSize(picture.getWidth(), picture.getHeight(), maxPx);
        if (size[0] == picture.getWidth() && size[1] == picture.getHeight()) {
            return picture;
        }
        Bitmap smaller = Bitmap.createScaledBitmap(picture, size[0], size[1], true);
        if (smaller != picture) {
            picture.recycle();
        }
        return smaller;
    }

    private static MeshTexels.Picture pixels(Bitmap picture, int maxPx) {
        int[] size = MeshTexels.scaledSize(picture.getWidth(), picture.getHeight(), maxPx);
        Bitmap small = size[0] == picture.getWidth() && size[1] == picture.getHeight()
            ? picture : Bitmap.createScaledBitmap(picture, size[0], size[1], true);
        int[] argb = new int[size[0] * size[1]];
        small.getPixels(argb, 0, size[0], 0, 0, size[0], size[1]);
        if (small != picture) {
            small.recycle();
        }
        return new MeshTexels.Picture(argb, size[0], size[1]);
    }

    int imageCount() {
        return images.size();
    }

    // The picture a material is drawn with; -1 for none.
    int imageOf(int material) {
        return material < 0 || material >= materials.size() ? -1 : materials.get(material).image;
    }

    // The wrap modes {s, t} of the first material that uses this picture.
    int[] wrapOf(int image) {
        for (GlbModel.Material material : materials) {
            if (material.image == image) {
                return new int[] {material.wrapS, material.wrapT};
            }
        }
        return new int[] {GlbModel.WRAP_REPEAT, GlbModel.WRAP_REPEAT};
    }

    // The picture for an upload, at most maxPx: the one decoded with the figure, handed out once, else decoded again.
    // The caller recycles it. Null when it cannot be decoded.
    Bitmap take(int image, int maxPx) {
        Bitmap held;
        synchronized (ready) {
            held = ready[image];
            ready[image] = null;
        }
        if (held != null) {
            return scaled(held, maxPx);
        }
        return decode(images.get(image).bytes, maxPx);
    }
}
