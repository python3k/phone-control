package local.pcphone;

final class StallDetector {

    static final long FRAME_STALL_MS = 4000; // provisional: silence from the microphone reader that counts as a stall, settle from live stall events
    static final long TRANSCRIBE_STUCK_MS = 120000; // provisional: one transcription this long counts as stuck, a 30 s phrase normally takes about 5 s

    private StallDetector() {
    }

    static boolean captureStalled(boolean listening, long nowMs, long lastFrameAtMs) {
        return listening && nowMs - lastFrameAtMs > FRAME_STALL_MS;
    }

    static boolean transcribeStuck(long nowMs, long busySinceMs) {
        return busySinceMs > 0 && nowMs - busySinceMs > TRANSCRIBE_STUCK_MS;
    }
}
