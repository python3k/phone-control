package local.pcphone;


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

    // Android's trim warnings come early and often while the camera and AR run (measured: level 15 with about 2 GB
    // free), so they never stop a build; only free memory below ABORT_MB does (checked every second).
    static boolean mustAbortOnTrim(int level) {
        return false;
    }
}
