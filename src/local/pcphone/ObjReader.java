package local.pcphone;

import java.io.IOException;

// Reads a Wavefront OBJ mesh: `v x y z` with optional vertex colours `r g b` (0 to 1, or 0 to 255), and `f` faces of
// three or more corners in any of the forms i, i/t, i//n and i/t/n, with negative indices counted back from the
// latest vertex. Textures (mtllib, usemtl, vt) are not supported yet: they are skipped and textured() says so.
final class ObjReader {

    private final ByteSource source;
    private final MeshAccumulator mesh;
    private boolean textured;
    private int lineNumber;
    private int[] corners = new int[16];

    ObjReader(ByteSource source, int maxVertices, int maxTriangles) {
        this.source = source;
        this.mesh = new MeshAccumulator(maxVertices, maxTriangles);
    }

    boolean textured() {
        return textured;
    }

    Mesh read() throws IOException {
        String line;
        String[] words = new String[16];
        while ((line = source.line()) != null) {
            lineNumber++;
            int count = split(line, words);
            if (count == 0) {
                continue;
            }
            if (count > words.length) {
                words = new String[count];
                split(line, words);
            }
            String kind = words[0];
            if (kind.equals("v")) {
                vertex(words, count);
            } else if (kind.equals("f")) {
                face(words, count);
            } else if (kind.equals("vt") || kind.equals("mtllib") || kind.equals("usemtl")) {
                textured = true;
            }
        }
        return mesh.finish();
    }

    private void vertex(String[] words, int count) throws MeshFileException {
        if (count < 4) {
            throw broken("a vertex needs x, y and z");
        }
        float x = number(words[1]);
        float y = number(words[2]);
        float z = number(words[3]);
        if (count >= 7) {
            float red = number(words[4]);
            float green = number(words[5]);
            float blue = number(words[6]);
            float scale = red > 1 || green > 1 || blue > 1 ? 1 / 255f : 1;
            mesh.vertex(x, y, z, red * scale, green * scale, blue * scale);
        } else {
            mesh.vertex(x, y, z);
        }
    }

    private void face(String[] words, int count) throws MeshFileException {
        int sides = count - 1;
        if (sides > corners.length) {
            corners = new int[sides];
        }
        for (int i = 0; i < sides; i++) {
            corners[i] = index(words[i + 1]);
        }
        mesh.polygon(corners, sides);
    }

    // The vertex part of i, i/t, i//n or i/t/n as a 0-based index; negative counts back from the latest vertex.
    private int index(String word) throws MeshFileException {
        int slash = word.indexOf('/');
        String part = slash < 0 ? word : word.substring(0, slash);
        int value;
        try {
            value = Integer.parseInt(part);
        } catch (NumberFormatException bad) {
            throw broken("\"" + word + "\" is not a vertex index");
        }
        if (value == 0) {
            throw broken("vertex index 0 (OBJ counts from 1)");
        }
        int resolved = value > 0 ? value - 1 : mesh.vertexCount() + value;
        if (resolved < 0) {
            throw broken("vertex index " + value + " goes before the first vertex");
        }
        return resolved;
    }

    private float number(String word) throws MeshFileException {
        try {
            return Float.parseFloat(word);
        } catch (NumberFormatException bad) {
            throw broken("\"" + word + "\" is not a number");
        }
    }

    private MeshFileException broken(String why) {
        return new MeshFileException("Broken OBJ file, line " + lineNumber + ": " + why);
    }

    // The line's words up to a # comment; returns how many there are (they fill words only as far as it reaches).
    static int split(String line, String[] words) {
        int count = 0;
        int i = 0;
        int end = line.length();
        while (i < end) {
            char c = line.charAt(i);
            if (c == '#') {
                break;
            }
            if (c <= ' ') {
                i++;
                continue;
            }
            int start = i;
            while (i < end && line.charAt(i) > ' ' && line.charAt(i) != '#') {
                i++;
            }
            if (count < words.length) {
                words[count] = line.substring(start, i);
            }
            count++;
        }
        return count;
    }
}
