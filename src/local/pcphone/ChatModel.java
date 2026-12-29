package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;

// A chat 3D file read and made ready to draw from any direction on the processor, as the 3D+ button's long press makes
// a file into a figure (MeshFileBuilder): turned upright by the figure-file-up setting and framed (MeshFit, or
// SplatMath.fit for a splat), then drawn by MeshRaster (textured or vertex-coloured, with soft light) or SplatRaster.
// The last one read is kept (softly) for the still and the full-screen viewer to share.
final class ChatModel {

    private static String sharedHash;
    private static SoftReference<ChatModel> shared = new SoftReference<>(null);

    private final MeshRaster mesh;
    private final SplatRaster splats;

    private ChatModel(MeshRaster mesh, SplatRaster splats) {
        this.mesh = mesh;
        this.splats = splats;
    }

    static synchronized ChatModel shared(Context context, String hash) throws IOException {
        ChatModel kept = hash.equals(sharedHash) ? shared.get() : null;
        if (kept != null) {
            return kept;
        }
        shared = new SoftReference<>(null);
        ChatModel read = read(context, hash);
        sharedHash = hash;
        shared = new SoftReference<>(read);
        return read;
    }

    private static ChatModel read(Context context, String hash) throws IOException {
        File file = ChatModelFiles.file(context, hash);
        byte[] head = new byte[ChatModels.HEAD_BYTES];
        int length;
        try (InputStream start = new FileInputStream(file)) {
            length = Math.max(0, start.read(head));
        }
        MeshFiles.Format format = ChatModels.formatOf(head, length);
        if (format == null) {
            throw new MeshFileException("Not an OBJ, PLY or GLB file");
        }
        try {
            MeshFiles.Result read;
            try (InputStream stream = new BufferedInputStream(new FileInputStream(file), 1 << 16)) {
                read = MeshFiles.read(stream, ChatModels.nameFor(format), file.length(), null);
            }
            MeshFit.Up up = MeshFit.stored(context);
            if (read.splats != null) {
                return new ChatModel(null, new SplatRaster(SplatMath.fit(read.splats, SplatMath.fitRotation(SplatMath.upOf(read.splats, up)))));
            }
            Mesh fitted = MeshFit.fit(read.mesh, up);
            if (read.glb == null) {
                return new ChatModel(new MeshRaster(fitted), null);
            }
            FigureTextures textures = read.glb.textured() ? FigureTextures.decode(read.glb, MeshTexels.VIEW_PX, false) : null;
            return new ChatModel(new MeshRaster(fitted, !read.glb.unlit(), textures == null ? null : textures.texels), null);
        } catch (OutOfMemoryError e) {
            throw new MeshFileException("The 3D file does not fit in memory");
        }
    }

    // The figure seen from azimuth and elevation (degrees, as MeshRaster), height pixels high (lower when the figure
    // would be wider than maxWidth), on a transparent background.
    Bitmap draw(double azimuth, double elevation, int height, int maxWidth) {
        double[] at = {elevation};
        int width = widthFor(height, at);
        if (width > maxWidth) {
            height = Math.max(1, (int) ((long) height * maxWidth / width));
            width = Math.min(maxWidth, widthFor(height, at));
        }
        MeshRaster.Picture picture = mesh != null ? mesh.draw(azimuth, elevation, height, width) : splats.draw(azimuth, elevation, height, width);
        return Bitmap.createBitmap(picture.argb, picture.width, picture.height, Bitmap.Config.ARGB_8888);
    }

    private int widthFor(int height, double[] at) {
        return mesh != null ? mesh.widthFor(height, at) : splats.widthFor(height, at);
    }
}
