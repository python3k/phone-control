package local.pcphone;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Reads a PLY mesh, ascii or binary (little or big endian): `element vertex` with x, y, z and optional red, green,
// blue (uchar 0 to 255, ushort, or float 0 to 1), and `element face` with a vertex_indices (or vertex_index) list.
// Other elements and properties are read past. A Gaussian splat (vertex properties such as f_dc_0, opacity,
// scale_0, rot_0 and no faces) is read by SplatPlyReader instead (isSplat, on the same header).
final class PlyReader {

    static final String COMPRESSED_MESSAGE = "This PLY is a compressed Gaussian splat (packed_position); export it uncompressed";
    private static final int MAX_HEADER_LINES = 4096;

    enum Format { ASCII, LITTLE, BIG }

    static final class Property {
        final String name;
        final String type;
        final String countType;

        Property(String name, String type, String countType) {
            this.name = name;
            this.type = type;
            this.countType = countType;
        }

        boolean list() {
            return countType != null;
        }
    }

    static final class Element {
        final String name;
        final long count;
        final List<Property> properties = new ArrayList<>();

        Element(String name, long count) {
            this.name = name;
            this.count = count;
        }

        int indexOf(String... names) {
            for (int i = 0; i < properties.size(); i++) {
                for (String wanted : names) {
                    if (properties.get(i).name.equals(wanted)) {
                        return i;
                    }
                }
            }
            return -1;
        }
    }

    static final class Header {
        Format format;
        final List<Element> elements = new ArrayList<>();
        final List<String> comments = new ArrayList<>();

        Element element(String name) {
            for (Element element : elements) {
                if (element.name.equals(name)) {
                    return element;
                }
            }
            return null;
        }
    }

    private final ByteSource source;
    private final int maxVertices;
    private final int maxTriangles;
    private final byte[] scratch = new byte[8];
    private Format format;

    PlyReader(ByteSource source, int maxVertices, int maxTriangles) {
        this.source = source;
        this.maxVertices = maxVertices;
        this.maxTriangles = maxTriangles;
    }

    Mesh read() throws IOException {
        return read(header(source));
    }

    // The body after a header already read from the same source.
    Mesh read(Header header) throws IOException {
        format = header.format;
        Element vertex = header.element("vertex");
        Element face = header.element("face");
        if (vertex == null) {
            throw new MeshFileException("Broken PLY file: no vertex element");
        }
        if (isSplat(header)) {
            throw new MeshFileException("This PLY is a Gaussian splat, not a mesh");
        }
        if (vertex.indexOf("packed_position") >= 0) {
            throw new MeshFileException(COMPRESSED_MESSAGE);
        }
        if (face == null || face.count == 0) {
            throw new MeshFileException("The PLY has no faces (a point cloud?); only meshes are supported");
        }
        if (vertex.count > maxVertices) {
            throw new MeshFileException("The model has " + vertex.count + " vertices; the limit is " + maxVertices);
        }
        if (face.count > maxTriangles) {
            throw new MeshFileException("The model has " + face.count + " faces; the limit is " + maxTriangles + " triangles");
        }
        MeshAccumulator mesh = new MeshAccumulator(maxVertices, maxTriangles);
        for (Element element : header.elements) {
            if (element == vertex) {
                vertices(element, mesh);
            } else if (element == face) {
                faces(element, mesh);
            } else {
                skip(element);
            }
        }
        return mesh.finish();
    }

    // A splat stores Gaussians, not a surface: spherical-harmonic colour, opacity, scale and rotation per point.
    static boolean isSplat(Header header) {
        Element vertex = header.element("vertex");
        if (vertex == null) {
            return false;
        }
        Element face = header.element("face");
        boolean faces = face != null && face.count > 0;
        boolean gaussian = vertex.indexOf("f_dc_0") >= 0
            || vertex.indexOf("opacity") >= 0 && (vertex.indexOf("scale_0") >= 0 || vertex.indexOf("rot_0") >= 0);
        return gaussian && !faces;
    }

    static Header header(ByteSource source) throws IOException {
        String first = source.line();
        if (first == null) {
            throw new MeshFileException("The file is empty");
        }
        if (!first.trim().equals("ply")) {
            throw new MeshFileException("Broken PLY file: it does not start with \"ply\"");
        }
        Header header = new Header();
        for (int lines = 0; ; lines++) {
            String line = source.line();
            if (line == null || lines > MAX_HEADER_LINES) {
                throw new MeshFileException("Broken PLY file: no end_header");
            }
            String[] words = line.trim().split("\\s+");
            switch (words[0]) {
                case "format":
                    header.format = format(words);
                    break;
                case "element":
                    if (words.length < 3) {
                        throw new MeshFileException("Broken PLY file: \"" + line.trim() + "\"");
                    }
                    header.elements.add(new Element(words[1], count(words[2])));
                    break;
                case "property":
                    if (header.elements.isEmpty()) {
                        throw new MeshFileException("Broken PLY file: a property before any element");
                    }
                    header.elements.get(header.elements.size() - 1).properties.add(property(words, line));
                    break;
                case "comment":
                    header.comments.add(line.trim().substring("comment".length()).trim());
                    break;
                case "end_header":
                    if (header.format == null) {
                        throw new MeshFileException("Broken PLY file: no format line");
                    }
                    return header;
                default:
                    break;
            }
        }
    }

    private static Format format(String[] words) throws MeshFileException {
        String kind = words.length > 1 ? words[1] : "";
        switch (kind) {
            case "ascii":
                return Format.ASCII;
            case "binary_little_endian":
                return Format.LITTLE;
            case "binary_big_endian":
                return Format.BIG;
            default:
                throw new MeshFileException("Broken PLY file: unknown format \"" + kind + "\"");
        }
    }

    private static long count(String word) throws MeshFileException {
        try {
            long value = Long.parseLong(word);
            if (value < 0) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException bad) {
            throw new MeshFileException("Broken PLY file: element count \"" + word + "\"");
        }
    }

    private static Property property(String[] words, String line) throws MeshFileException {
        if (words.length >= 5 && words[1].equals("list")) {
            return new Property(words[4], type(words[3], line), type(words[2], line));
        }
        if (words.length >= 3 && !words[1].equals("list")) {
            return new Property(words[2], type(words[1], line), null);
        }
        throw new MeshFileException("Broken PLY file: \"" + line.trim() + "\"");
    }

    private static String type(String word, String line) throws MeshFileException {
        String type = word.toLowerCase(Locale.ROOT);
        if (size(type) == 0) {
            throw new MeshFileException("Broken PLY file: unknown type in \"" + line.trim() + "\"");
        }
        return type;
    }

    // Bytes per value of a PLY type; 0 when it is none.
    static int size(String type) {
        switch (type) {
            case "char": case "int8": case "uchar": case "uint8":
                return 1;
            case "short": case "int16": case "ushort": case "uint16":
                return 2;
            case "int": case "int32": case "uint": case "uint32": case "float": case "float32":
                return 4;
            case "double": case "float64":
                return 8;
            default:
                return 0;
        }
    }

    private void vertices(Element element, MeshAccumulator mesh) throws IOException {
        int x = element.indexOf("x");
        int y = element.indexOf("y");
        int z = element.indexOf("z");
        if (x < 0 || y < 0 || z < 0) {
            throw new MeshFileException("Broken PLY file: the vertices have no x, y and z");
        }
        int red = element.indexOf("red", "r", "diffuse_red");
        int green = element.indexOf("green", "g", "diffuse_green");
        int blue = element.indexOf("blue", "b", "diffuse_blue");
        boolean coloured = red >= 0 && green >= 0 && blue >= 0;
        int count = element.properties.size();
        double[] row = new double[count];
        for (long v = 0; v < element.count; v++) {
            for (int p = 0; p < count; p++) {
                Property property = element.properties.get(p);
                if (property.list()) {
                    skipList(property);
                } else {
                    row[p] = value(property.type);
                }
            }
            if (coloured) {
                mesh.vertex((float) row[x], (float) row[y], (float) row[z], colour(row[red], element.properties.get(red).type),
                    colour(row[green], element.properties.get(green).type), colour(row[blue], element.properties.get(blue).type));
            } else {
                mesh.vertex((float) row[x], (float) row[y], (float) row[z]);
            }
        }
    }

    // A colour channel as 0 to 1: integer types by their range, floats as they are (or as 0 to 255 when above 1).
    static float colour(double value, String type) {
        double scaled;
        switch (size(type) == 1 ? "byte" : type) {
            case "byte":
                scaled = value / 255.0;
                break;
            case "short": case "int16": case "ushort": case "uint16":
                scaled = value / 65535.0;
                break;
            default:
                scaled = value > 1 ? value / 255.0 : value;
                break;
        }
        return (float) Math.max(0, Math.min(1, scaled));
    }

    private void faces(Element element, MeshAccumulator mesh) throws IOException {
        int list = element.indexOf("vertex_indices", "vertex_index");
        if (list < 0 || !element.properties.get(list).list()) {
            throw new MeshFileException("Broken PLY file: the faces have no vertex_indices list");
        }
        int[] corners = new int[16];
        for (long f = 0; f < element.count; f++) {
            for (int p = 0; p < element.properties.size(); p++) {
                Property property = element.properties.get(p);
                if (p != list) {
                    if (property.list()) {
                        skipList(property);
                    } else {
                        value(property.type);
                    }
                    continue;
                }
                long sides = (long) value(property.countType);
                if (sides < 0 || sides > 1 << 16) {
                    throw new MeshFileException("Broken PLY file: a face with " + sides + " corners");
                }
                if (sides > corners.length) {
                    corners = new int[(int) sides];
                }
                for (int i = 0; i < sides; i++) {
                    double index = value(property.type);
                    corners[i] = index < 0 || index > Integer.MAX_VALUE ? -1 : (int) index;
                }
                mesh.polygon(corners, (int) sides);
            }
        }
    }

    private void skip(Element element) throws IOException {
        for (long i = 0; i < element.count; i++) {
            for (Property property : element.properties) {
                if (property.list()) {
                    skipList(property);
                } else {
                    value(property.type);
                }
            }
        }
    }

    private void skipList(Property property) throws IOException {
        long count = (long) value(property.countType);
        if (count < 0 || count > 1 << 20) {
            throw new MeshFileException("Broken PLY file: a list of " + count + " values");
        }
        for (long i = 0; i < count; i++) {
            value(property.type);
        }
    }

    private double value(String type) throws IOException {
        if (format == Format.ASCII) {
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
        int size = size(type);
        source.fully(scratch, size);
        long bits = 0;
        for (int i = 0; i < size; i++) {
            int b = scratch[format == Format.LITTLE ? i : size - 1 - i] & 0xff;
            bits |= (long) b << (8 * i);
        }
        switch (type) {
            case "char": case "int8":
                return (byte) bits;
            case "uchar": case "uint8": case "ushort": case "uint16": case "uint": case "uint32":
                return bits;
            case "short": case "int16":
                return (short) bits;
            case "int": case "int32":
                return (int) bits;
            case "float": case "float32":
                return Float.intBitsToFloat((int) bits);
            default:
                return Double.longBitsToDouble(bits);
        }
    }
}
