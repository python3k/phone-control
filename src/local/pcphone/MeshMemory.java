package local.pcphone;

import android.os.Build;
import android.os.Bundle;
import android.os.SharedMemory;
import android.system.ErrnoException;

import java.nio.ByteBuffer;
import java.util.function.Consumer;
import java.util.function.Function;

// One shared memory region for the big data between the app and its build process (MeshWire): only its file
// descriptor goes through the binder. In memory only, nothing goes to disk. The writer keeps its region until the
// message is sent, then closes it (the binder holds the receiver's own descriptor by then); the reader always closes
// the region it got, also when it does not use it. Android 8.1 (API 27) and up.
final class MeshMemory {

    static final int MIN_SDK = 27;

    private MeshMemory() {
    }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= MIN_SDK;
    }

    // A new region of size bytes, filled by fill and unmapped again; closed when filling fails.
    static SharedMemory write(String name, int size, Consumer<ByteBuffer> fill) throws ErrnoException {
        SharedMemory memory = SharedMemory.create(name, Math.max(1, size));
        try {
            ByteBuffer mapped = memory.mapReadWrite();
            try {
                fill.accept(mapped);
            } finally {
                SharedMemory.unmap(mapped);
            }
            return memory;
        } catch (ErrnoException | RuntimeException | Error problem) {
            memory.close();
            throw problem;
        }
    }

    // Reads the region with take and closes it, whatever happens.
    static <T> T read(SharedMemory memory, Function<ByteBuffer, T> take) throws ErrnoException {
        try {
            ByteBuffer mapped = memory.mapReadOnly();
            try {
                return take.apply(mapped);
            } finally {
                SharedMemory.unmap(mapped);
            }
        } finally {
            memory.close();
        }
    }

    // The region a message carries, else null. The caller closes it (read does).
    @SuppressWarnings("deprecation")
    static SharedMemory from(Bundle data) {
        if (!supported()) {
            return null;
        }
        return Build.VERSION.SDK_INT >= 33 ? data.getParcelable(MeshWire.MEMORY, SharedMemory.class)
            : (SharedMemory) data.getParcelable(MeshWire.MEMORY);
    }

    static void close(SharedMemory memory) {
        if (memory != null) {
            memory.close();
        }
    }
}
