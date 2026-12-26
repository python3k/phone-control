package local.pcphone;

// The messages between the app and its build process (MeshService, process ":mesh"). Big arrays travel in parts of
// at most PART_ITEMS items, so no single message comes near the system's 1 MB transaction limit.
final class MeshWire {

    static final int IMAGE_PART = 1;
    static final int BUILD = 2;
    static final int CANCEL = 3;
    static final int PROGRESS = 10;
    static final int MESH_PART = 11;
    static final int DONE = 12;
    static final int FAILED = 13;

    static final String ID = "id";
    static final String GRID = "grid";
    static final String THREADS = "threads";
    static final String FOLDER = "folder";
    static final String LOAD_MS = "load_ms";
    static final String ENCODE_MS = "encode_ms";
    static final String OFFSET = "offset";
    static final String TOTAL = "total";
    static final String BYTES = "bytes";
    static final String FLOATS = "floats";
    static final String INTS = "ints";
    static final String KIND = "kind";
    static final String PERCENT = "percent";
    static final String STAGE = "stage";
    static final String SECONDS = "seconds";
    static final String PEAK_MB = "peak_mb";
    static final String WHY = "why";

    static final int POSITIONS = 0;
    static final int COLOURS = 1;
    static final int TRIANGLES = 2;
    static final int PART_ITEMS = 49152;

    private MeshWire() {
    }

    static int parts(int total) {
        return Math.max(1, (total + PART_ITEMS - 1) / PART_ITEMS);
    }

    static int partStart(int part) {
        return part * PART_ITEMS;
    }

    static int partEnd(int part, int total) {
        return Math.min(total, (part + 1) * PART_ITEMS);
    }

    // Collects one mesh from its parts, in any order; complete once every item of the three arrays came.
    static final class MeshParts {
        private float[] positions;
        private float[] colours;
        private int[] triangles;
        private int received;
        private int expected = -1;

        void add(int kind, int offset, int total, float[] floats, int[] ints) {
            if (kind == POSITIONS) {
                positions = positions == null ? new float[total] : positions;
                System.arraycopy(floats, 0, positions, offset, floats.length);
                received += floats.length;
            } else if (kind == COLOURS) {
                colours = colours == null ? new float[total] : colours;
                System.arraycopy(floats, 0, colours, offset, floats.length);
                received += floats.length;
            } else if (kind == TRIANGLES) {
                triangles = triangles == null ? new int[total] : triangles;
                System.arraycopy(ints, 0, triangles, offset, ints.length);
                received += ints.length;
            }
        }

        void expect(int positionsCount, int coloursCount, int trianglesCount) {
            expected = positionsCount + coloursCount + trianglesCount;
            positions = positions == null ? new float[positionsCount] : positions;
            colours = colours == null ? new float[coloursCount] : colours;
            triangles = triangles == null ? new int[trianglesCount] : triangles;
        }

        boolean complete() {
            return expected >= 0 && received == expected;
        }

        Mesh mesh() {
            return new Mesh(positions, colours, triangles);
        }
    }
}
