package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// The messages between the app and its build process (MeshService, process ":mesh"). One message each way carries
// the big data: BUILD holds the picture and DONE holds the mesh, each in one shared memory region (MeshMemory), so the
// binder only carries a file descriptor and never a burst of big messages (a burst overflowed the binder's buffer:
// FAILED BINDER TRANSACTION, parcel size 196820). The packing below is plain Java, so it is checked on the JVM.
final class MeshWire {

    static final int BUILD = 2;
    static final int CANCEL = 3;
    static final int PROGRESS = 10;
    static final int DONE = 12;
    static final int FAILED = 13;

    static final String ID = "id";
    static final String GRID = "grid";
    static final String THREADS = "threads";
    static final String FOLDER = "folder";
    static final String LOAD_MS = "load_ms";
    static final String ENCODE_MS = "encode_ms";
    static final String MEMORY = "memory";
    static final String BYTES = "bytes";
    static final String PERCENT = "percent";
    static final String STAGE = "stage";
    static final String SECONDS = "seconds";
    static final String PEAK_MB = "peak_mb";
    static final String WHY = "why";

    private static final int MESH_HEADER_BYTES = 12;

    private MeshWire() {
    }

    // The picture: its bytes as they are.
    static void putInput(ByteBuffer to, byte[] input) {
        to.put(input);
    }

    static byte[] takeInput(ByteBuffer from, int length) {
        if (length < 0 || length > from.remaining()) {
            throw new IllegalArgumentException("picture of " + length + " bytes in " + from.remaining());
        }
        byte[] input = new byte[length];
        from.get(input);
        return input;
    }

    // The mesh: three counts (positions, colours, triangles), then the three arrays, little-endian.
    static int meshBytes(Mesh mesh) {
        return MESH_HEADER_BYTES + 4 * (mesh.positions.length + mesh.colours.length + mesh.triangles.length);
    }

    static void putMesh(ByteBuffer to, Mesh mesh) {
        to.order(ByteOrder.LITTLE_ENDIAN);
        to.putInt(mesh.positions.length).putInt(mesh.colours.length).putInt(mesh.triangles.length);
        to.asFloatBuffer().put(mesh.positions);
        to.position(to.position() + 4 * mesh.positions.length);
        to.asFloatBuffer().put(mesh.colours);
        to.position(to.position() + 4 * mesh.colours.length);
        to.asIntBuffer().put(mesh.triangles);
        to.position(to.position() + 4 * mesh.triangles.length);
    }

    static Mesh takeMesh(ByteBuffer from) {
        from.order(ByteOrder.LITTLE_ENDIAN);
        if (from.remaining() < MESH_HEADER_BYTES) {
            throw new IllegalArgumentException("mesh header missing");
        }
        int positions = from.getInt();
        int colours = from.getInt();
        int triangles = from.getInt();
        if (positions < 0 || colours < 0 || triangles < 0
            || 4L * ((long) positions + colours + triangles) > from.remaining()) {
            throw new IllegalArgumentException("mesh incomplete");
        }
        Mesh mesh = new Mesh(new float[positions], new float[colours], new int[triangles]);
        from.asFloatBuffer().get(mesh.positions);
        from.position(from.position() + 4 * positions);
        from.asFloatBuffer().get(mesh.colours);
        from.position(from.position() + 4 * colours);
        from.asIntBuffer().get(mesh.triangles);
        from.position(from.position() + 4 * triangles);
        return mesh;
    }
}
