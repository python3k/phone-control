package local.pcphone;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

// One 3D file, OBJ or PLY, read into a mesh within the limits: at most MAX_BYTES, MAX_VERTICES and MAX_TRIANGLES
// (larger files are refused, not thinned). A file that starts with "ply" is read as PLY whatever its name; otherwise
// the name must end in .obj or .ply. A Gaussian splat PLY is read into splats instead (SplatPlyReader), within
// MAX_SPLAT_BYTES and MAX_SPLATS: a splat file carries up to 62 values per splat, most of them view-dependent colour
// that is read past, so it may be larger than a mesh file.
final class MeshFiles {

    static final long MAX_BYTES = 64L << 20;
    static final int MAX_TRIANGLES = 1_500_000;
    static final int MAX_VERTICES = 3_000_000;
    static final long MAX_SPLAT_BYTES = 320L << 20;
    static final int MAX_SPLATS = 1_000_000;

    enum Format { OBJ, PLY }

    // What a read found: a mesh, or splats (then mesh is null).
    static final class Result {
        final Mesh mesh;
        final Format format;
        final boolean textureIgnored;
        final SplatCloud splats;
        final int splatsDropped;

        Result(Mesh mesh, Format format, boolean textureIgnored) {
            this(mesh, format, textureIgnored, null, 0);
        }

        Result(Mesh mesh, Format format, boolean textureIgnored, SplatCloud splats, int splatsDropped) {
            this.mesh = mesh;
            this.format = format;
            this.textureIgnored = textureIgnored;
            this.splats = splats;
            this.splatsDropped = splatsDropped;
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
        if (bytes > MAX_SPLAT_BYTES || bytes > MAX_BYTES && formatOf(name) == Format.OBJ) {
            throw tooBig(bytes, bytes > MAX_SPLAT_BYTES ? MAX_SPLAT_BYTES : MAX_BYTES);
        }
        if (bytes == 0) {
            throw new MeshFileException("The file is empty");
        }
        long[] limit = {MAX_BYTES};
        ByteSource source = new ByteSource(input, read -> {
            if (read > limit[0]) {
                throw tooBig(read, limit[0]);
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
            PlyReader.Header header = PlyReader.header(source);
            if (PlyReader.isSplat(header)) {
                limit[0] = MAX_SPLAT_BYTES;
                SplatPlyReader splats = new SplatPlyReader(source, header, MAX_SPLATS);
                SplatCloud cloud = splats.read();
                return new Result(null, Format.PLY, false, cloud, splats.dropped());
            }
            if (bytes > MAX_BYTES) {
                throw tooBig(bytes, MAX_BYTES);
            }
            return new Result(new PlyReader(source, MAX_VERTICES, MAX_TRIANGLES).read(header), Format.PLY, false);
        }
        if (bytes > MAX_BYTES) {
            throw tooBig(bytes, MAX_BYTES);
        }
        ObjReader obj = new ObjReader(source, MAX_VERTICES, MAX_TRIANGLES);
        Mesh mesh = obj.read();
        return new Result(mesh, Format.OBJ, obj.textured());
    }

    private static MeshFileException tooBig(long bytes, long limit) {
        return new MeshFileException("The file is " + ((bytes + (1 << 20) - 1) >> 20) + " MB or more; the limit is " + (limit >> 20) + " MB");
    }
}
