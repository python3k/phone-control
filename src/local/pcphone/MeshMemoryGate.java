package local.pcphone;

import android.content.ComponentCallbacks2;

// When a 3D build may start, and when a running one must stop to keep the phone (and the camera) alive: the system's
// available memory in MB against the start minimum (mesh-min-mb) and the abort floor, and the system's trim signal.
final class MeshMemoryGate {

    static final long DEFAULT_START_MB = 2200;
    static final long ABORT_MB = 600;

    private MeshMemoryGate() {
    }

    static boolean mayStart(long availableMb, long startMb) {
        return availableMb >= startMb;
    }

    static boolean mustAbort(long availableMb) {
        return availableMb < ABORT_MB;
    }

    static boolean mustAbortOnTrim(int level) {
        return level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE;
    }
}
