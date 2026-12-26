package local.pcphone;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

// One 3D file, OBJ or PLY, read into a mesh within the limits: at most MAX_BYTES, MAX_VERTICES and MAX_TRIANGLES
// (larger files are refused, not thinned). A file that starts with "ply" is read as PLY whatever its name; otherwise
// the name must end in .obj or .ply.
final class MeshFiles {

    static final long MAX_BYTES = 64L << 20;
    static final int MAX_TRIANGLES = 1_500_000;
    static final int MAX_VERTICES = 3_000_000;

    enum Format { OBJ, PLY }

    // What a read found, besides the mesh.
    static final class Result {
        final Mesh mesh;
        final Format format;
        final boolean textureIgnored;

        Result(Mesh mesh, Format format, boolean textureIgnored) {
            this.mesh = mesh;
            this.format = format;
            this.textureIgnored = textureIgnored;
        }
    }

    private MeshFiles() {
    }

    // By the file name's extension; null when it is neither.
    static Format formatOf(String name) {
        if (name == null) {
            return null;
        }
        String lower = name.trim().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".obj")) {
            return Format.OBJ;
        }
        if (lower.endsWith(".ply")) {
            return Format.PLY;
        }
        return null;
    }

    // bytes: the file's size when known, else -1. listener: bytes read so far, about every megabyte (may throw to stop).
    static Result read(InputStream input, String name, long bytes, ByteSource.Listener listener) throws IOException {
        if (bytes > MAX_BYTES) {
            throw tooBig(bytes);
        }
        if (bytes == 0) {
            throw new MeshFileException("The file is empty");
        }
        ByteSource source = new ByteSource(input, read -> {
            if (read > MAX_BYTES) {
                throw tooBig(read);
            }
            if (listener != null) {
                listener.read(read);
            }
        });
        int first = source.peek();
        if (first < 0) {
            throw new MeshFileException("The file is empty");
        }
        Format format = first == 'p' ? Format.PLY : formatOf(name);
        if (format == null) {
            throw new MeshFileException("Not an OBJ or PLY file");
        }
        if (format == Format.PLY) {
            return new Result(new PlyReader(source, MAX_VERTICES, MAX_TRIANGLES).read(), Format.PLY, false);
        }
        ObjReader obj = new ObjReader(source, MAX_VERTICES, MAX_TRIANGLES);
        Mesh mesh = obj.read();
        return new Result(mesh, Format.OBJ, obj.textured());
    }

    private static MeshFileException tooBig(long bytes) {
        return new MeshFileException("The file is " + ((bytes + (1 << 20) - 1) >> 20) + " MB or more; the limit is " + (MAX_BYTES >> 20) + " MB");
    }
}
