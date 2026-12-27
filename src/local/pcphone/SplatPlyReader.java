package local.pcphone;

import java.io.IOException;
import java.util.Locale;

// Reads the body of a Gaussian splat PLY (PlyReader.isSplat) into a SplatCloud: the standard 3D Gaussian splatting
// layout as Brush exports it (x, y, z, scale_0..2, opacity, rot_0..3, f_dc_0..2, f_rest_*) or as the original training
// code does (with nx, ny, nz, f_dc before f_rest, then opacity, scale and rot), in any property order, binary little or
// big endian or ascii. Every vertex property must be a single value (no lists); elements before the vertices must be
// too. f_rest_* (the view-dependent colour) is read past: only the base colour is kept. Splats too faint to see
// (opacity under SplatMath.MIN_OPACITY) or with a value that is not a number are dropped. At most maxSplats.
final class SplatPlyReader {

    static final String[] REQUIRED = {
        "x", "y", "z", "f_dc_0", "f_dc_1", "f_dc_2", "opacity", "scale_0", "scale_1", "scale_2", "rot_0", "rot_1", "rot_2", "rot_3"
    };
    private static final int BLOCK_BYTES = 1 << 20;
    private static final int FLOAT = 0;
    private static final int DOUBLE = 1;
    private static final int INT8 = 2;
    private static final int UINT8 = 3;
    private static final int INT16 = 4;
    private static final int UINT16 = 5;
    private static final int INT32 = 6;
    private static final int UINT32 = 7;

    private final ByteSource source;
    private final PlyReader.Header header;
    private final int maxSplats;
    private int dropped;

    SplatPlyReader(ByteSource source, PlyReader.Header header, int maxSplats) {
        this.source = source;
        this.header = header;
        this.maxSplats = maxSplats;
    }

    // Splats dropped while reading (too faint or broken).
    int dropped() {
        return dropped;
    }

    SplatCloud read() throws IOException {
        PlyReader.Element vertex = header.element("vertex");
        if (vertex == null) {
            throw new MeshFileException("Broken PLY file: no vertex element");
        }
        for (String name : REQUIRED) {
            if (vertex.indexOf(name) < 0) {
                throw new MeshFileException("This splat PLY has no " + name + "; only the standard Gaussian splat layout is supported");
            }
        }
        for (PlyReader.Property property : vertex.properties) {
            if (property.list()) {
                throw new MeshFileException("This splat PLY has a list property (" + property.name + "); only the standard Gaussian splat layout is supported");
            }
        }
        if (vertex.count > maxSplats) {
            throw new MeshFileException("The splat has " + vertex.count + " splats; the limit is " + maxSplats);
        }
        if (vertex.count == 0) {
            throw new MeshFileException("The splat PLY has no splats");
        }
        for (PlyReader.Element element : header.elements) {
            if (element == vertex) {
                break;
            }
            skip(element);
        }
        int n = (int) vertex.count;
        float[] positions = new float[n * 3];
        float[] covariances = new float[n * 6];
        int[] rgba = new int[n];
        int[] wanted = new int[REQUIRED.length];
        for (int i = 0; i < wanted.length; i++) {
            wanted[i] = vertex.indexOf(REQUIRED[i]);
        }
        double[] row = new double[vertex.properties.size()];
        int kept = 0;
        if (header.format == PlyReader.Format.ASCII) {
            for (int v = 0; v < n; v++) {
                for (int p = 0; p < row.length; p++) {
                    row[p] = asciiValue();
                }
                kept += keep(row, wanted, positions, covariances, rgba, kept);
            }
        } else {
            boolean little = header.format == PlyReader.Format.LITTLE;
            int properties = row.length;
            int[] types = new int[properties];
            int[] offsets = new int[properties];
            int rowBytes = 0;
            for (int p = 0; p < properties; p++) {
                String type = vertex.properties.get(p).type;
                types[p] = code(type);
                offsets[p] = rowBytes;
                rowBytes += PlyReader.size(type);
            }
            int blockRows = Math.max(1, BLOCK_BYTES / rowBytes);
            byte[] block = new byte[blockRows * rowBytes];
            int v = 0;
            while (v < n) {
                int rows = Math.min(blockRows, n - v);
                source.fully(block, rows * rowBytes);
                for (int r = 0; r < rows; r++) {
                    int base = r * rowBytes;
                    for (int w = 0; w < wanted.length; w++) {
                        int p = wanted[w];
                        row[p] = decode(block, base + offsets[p], types[p], little);
                    }
                    kept += keep(row, wanted, positions, covariances, rgba, kept);
                }
                v += rows;
            }
        }
        dropped = n - kept;
        if (kept == 0) {
            throw new MeshFileException("The splat PLY has no visible splats");
        }
        return new SplatCloud(kept, positions, covariances, rgba, shBands(vertex), SplatMath.mipFromComments(header.comments),
            SplatMath.upFromComments(header.comments));
    }

    // One splat from its row into slot at; 1 when kept, 0 when dropped.
    private static int keep(double[] row, int[] wanted, float[] positions, float[] covariances, int[] rgba, int at) {
        double x = row[wanted[0]];
        double y = row[wanted[1]];
        double z = row[wanted[2]];
        double opacity = SplatMath.sigmoid(row[wanted[6]]);
        if (!(opacity >= SplatMath.MIN_OPACITY)) {
            return 0;
        }
        for (int w = 0; w < wanted.length; w++) {
            if (Double.isNaN(row[wanted[w]]) || Double.isInfinite(row[wanted[w]])) {
                return 0;
            }
        }
        positions[at * 3] = (float) x;
        positions[at * 3 + 1] = (float) y;
        positions[at * 3 + 2] = (float) z;
        double[] r = SplatMath.rotation(row[wanted[10]], row[wanted[11]], row[wanted[12]], row[wanted[13]]);
        SplatMath.covariance(r, SplatMath.scale(row[wanted[7]]), SplatMath.scale(row[wanted[8]]), SplatMath.scale(row[wanted[9]]), covariances, at * 6);
        rgba[at] = SplatMath.packRgba(SplatMath.colour(row[wanted[3]]), SplatMath.colour(row[wanted[4]]), SplatMath.colour(row[wanted[5]]), (float) opacity);
        return 1;
    }

    // The spherical-harmonic bands: 1 for the base colour only, 2 to 4 with f_rest (9, 24 or 45 of them).
    static int shBands(PlyReader.Element vertex) {
        int rest = 0;
        for (PlyReader.Property property : vertex.properties) {
            if (property.name.startsWith("f_rest_")) {
                rest++;
            }
        }
        int perChannel = rest / 3 + 1;
        int bands = (int) Math.round(Math.sqrt(perChannel));
        return Math.max(1, bands);
    }

    private double asciiValue() throws IOException {
        String word = source.word();
        if (word == null) {
            throw new MeshFileException("Broken PLY file: it ends too early");
        }
        try {
            return Double.parseDouble(word);
        } catch (NumberFormatException bad) {
            throw new MeshFileException("Broken PLY file: \"" + word + "\" is not a number");
        }
    }

    private void skip(PlyReader.Element element) throws IOException {
        int rowBytes = 0;
        for (PlyReader.Property property : element.properties) {
            if (property.list()) {
                throw new MeshFileException("This splat PLY has a list before its vertices (" + element.name + "); only the standard Gaussian splat layout is supported");
            }
            rowBytes += PlyReader.size(property.type);
        }
        if (header.format == PlyReader.Format.ASCII) {
            for (long i = 0; i < element.count * element.properties.size(); i++) {
                asciiValue();
            }
            return;
        }
        long left = element.count * rowBytes;
        byte[] block = new byte[(int) Math.min(BLOCK_BYTES, Math.max(1, left))];
        while (left > 0) {
            int take = (int) Math.min(block.length, left);
            source.fully(block, take);
            left -= take;
        }
    }

    private static int code(String type) {
        switch (type.toLowerCase(Locale.ROOT)) {
            case "float": case "float32":
                return FLOAT;
            case "double": case "float64":
                return DOUBLE;
            case "char": case "int8":
                return INT8;
            case "uchar": case "uint8":
                return UINT8;
            case "short": case "int16":
                return INT16;
            case "ushort": case "uint16":
                return UINT16;
            case "int": case "int32":
                return INT32;
            default:
                return UINT32;
        }
    }

    static double decode(byte[] b, int at, int type, boolean little) {
        switch (type) {
            case FLOAT:
                return Float.intBitsToFloat((int) bits(b, at, 4, little));
            case DOUBLE:
                return Double.longBitsToDouble(bits(b, at, 8, little));
            case INT8:
                return b[at];
            case UINT8:
                return b[at] & 0xff;
            case INT16:
                return (short) bits(b, at, 2, little);
            case UINT16:
                return bits(b, at, 2, little);
            case INT32:
                return (int) bits(b, at, 4, little);
            default:
                return bits(b, at, 4, little);
        }
    }

    private static long bits(byte[] b, int at, int size, boolean little) {
        long value = 0;
        for (int i = 0; i < size; i++) {
            int one = b[little ? at + i : at + size - 1 - i] & 0xff;
            value |= (long) one << (8 * i);
        }
        return value;
    }
}
