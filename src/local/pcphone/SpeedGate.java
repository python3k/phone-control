package local.pcphone;

// Pauses AR above walking speed: two speed samples in a row over the limit pause it; it resumes once no sample has
// been over the limit for the quiet time (also when no samples come at all, as while AR itself is paused).
final class SpeedGate {

    static final double LIMIT_MPS = 10 / 3.6;
    static final long QUIET_MS = 30_000;
    static final int FAST_SAMPLES = 2;

    private int fastInARow;
    private boolean paused;
    private long lastFastAtMs;

    void feed(double metresPerSecond, long nowMs) {
        if (metresPerSecond > LIMIT_MPS) {
            fastInARow++;
            if (fastInARow >= FAST_SAMPLES || paused) {
                paused = true;
                lastFastAtMs = nowMs;
            }
        } else {
            fastInARow = 0;
        }
    }

    boolean paused(long nowMs) {
        if (paused && nowMs - lastFastAtMs >= QUIET_MS) {
            paused = false;
            fastInARow = 0;
        }
        return paused;
    }

    void reset() {
        paused = false;
        fastInARow = 0;
    }
}
