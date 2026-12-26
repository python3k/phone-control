package local.pcphone;

import java.util.Arrays;

// Collects a 3D file's vertices (with optional colours) and polygons while it is read, within the limits: polygons are
// split into triangles as a fan from their first corner. A vertex without a colour is light grey once any vertex has
// one; a file without colours gives a mesh without them (MeshRaster then draws it light grey).
final class MeshAccumulator {

    static final float GREY = 0.8f;

    private final int maxVertices;
    private final int maxTriangles;
    private float[] positions = new float[3 * 1024];
    private float[] colours;
    private int vertices;
    private int[] triangles = new int[3 * 1024];
    private int triangleCount;

    MeshAccumulator(int maxVertices, int maxTriangles) {
        this.maxVertices = maxVertices;
        this.maxTriangles = maxTriangles;
    }

    int vertexCount() {
        return vertices;
    }

    int triangleCount() {
        return triangleCount;
    }

    // The positions so far (x, y, z per vertex; the array may be longer); valid until the next vertex is added.
    float[] positionsSoFar() {
        return positions;
    }

    void vertex(float x, float y, float z) throws MeshFileException {
        add(x, y, z);
        if (colours != null) {
            ensureColours();
            colours[vertices * 3 - 3] = GREY;
            colours[vertices * 3 - 2] = GREY;
            colours[vertices * 3 - 1] = GREY;
        }
    }

    void vertex(float x, float y, float z, float red, float green, float blue) throws MeshFileException {
        add(x, y, z);
        if (colours == null) {
            colours = new float[positions.length];
            Arrays.fill(colours, 0, (vertices - 1) * 3, GREY);
        }
        ensureColours();
        colours[vertices * 3 - 3] = red;
        colours[vertices * 3 - 2] = green;
        colours[vertices * 3 - 1] = blue;
    }

    private void add(float x, float y, float z) throws MeshFileException {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
            throw new MeshFileException("Broken file: vertex " + (vertices + 1) + " is not a number");
        }
        if (vertices >= maxVertices) {
            throw new MeshFileException("The model has more than " + maxVertices + " vertices; the limit is " + maxVertices);
        }
        if (vertices * 3 + 3 > positions.length) {
            positions = Arrays.copyOf(positions, grown(positions.length, maxVertices * 3));
        }
        positions[vertices * 3] = x;
        positions[vertices * 3 + 1] = y;
        positions[vertices * 3 + 2] = z;
        vertices++;
    }

    private void ensureColours() {
        if (colours.length < positions.length) {
            colours = Arrays.copyOf(colours, positions.length);
        }
    }

    // One polygon by its corners' vertex indices (0-based); fewer than three corners (a line or a point) are skipped.
    void polygon(int[] corners, int count) throws MeshFileException {
        for (int i = 1; i + 1 < count; i++) {
            triangle(corners[0], corners[i], corners[i + 1]);
        }
    }

    private void triangle(int a, int b, int c) throws MeshFileException {
        if (triangleCount >= maxTriangles) {
            throw new MeshFileException("The model has more than " + maxTriangles + " triangles; the limit is " + maxTriangles);
        }
        if (triangleCount * 3 + 3 > triangles.length) {
            triangles = Arrays.copyOf(triangles, grown(triangles.length, maxTriangles * 3));
        }
        triangles[triangleCount * 3] = a;
        triangles[triangleCount * 3 + 1] = b;
        triangles[triangleCount * 3 + 2] = c;
        triangleCount++;
    }

    private static int grown(int length, int cap) {
        return (int) Math.min(cap, Math.max(length + 3L, length + (long) length / 2));
    }

    // The mesh; refused when it has no triangles or a corner names a vertex that is not there.
    Mesh finish() throws MeshFileException {
        if (vertices == 0) {
            throw new MeshFileException("The file has no vertices");
        }
        if (triangleCount == 0) {
            throw new MeshFileException("The file has no faces (a point cloud?); only meshes are supported");
        }
        int[] kept = Arrays.copyOf(triangles, triangleCount * 3);
        triangles = null;
        for (int index : kept) {
            if (index < 0 || index >= vertices) {
                throw new MeshFileException("Broken file: a face names vertex " + (index + 1) + " of " + vertices);
            }
        }
        float[] place = Arrays.copyOf(positions, vertices * 3);
        positions = null;
        float[] paint = colours == null ? new float[0] : Arrays.copyOf(colours, vertices * 3);
        colours = null;
        return new Mesh(place, paint, kept);
    }
}
