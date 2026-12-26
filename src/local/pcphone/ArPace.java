package local.pcphone;

// Paces the AR loop to the camera: a session.update that returns a frame with the same camera timestamp as the last
// one is stale and gets no work, and the loop sleeps until shortly before the next camera frame is due (the interval
// learned from the timestamps), so update calls come about as often as camera frames. AR thread only.
final class ArPace {

    static final long MIN_SLEEP_MS = 2;
    static final long EARLY_NS = 1_000_000L;
    static final long DEFAULT_INTERVAL_NS = 33_333_333L;
    static final long MIN_INTERVAL_NS = 8_000_000L;
    static final long MAX_INTERVAL_NS = 100_000_000L;

    private long lastTimestamp;
    private long lastFreshAtNs;
    private long intervalNs = DEFAULT_INTERVAL_NS;

    // true when this frame's camera timestamp is new: only then is the frame processed and counted
    boolean fresh(long timestamp, long nowNs) {
        if (timestamp == 0 || timestamp == lastTimestamp) {
            return false;
        }
        if (lastTimestamp != 0 && timestamp > lastTimestamp) {
            long gap = Math.max(MIN_INTERVAL_NS, Math.min(MAX_INTERVAL_NS, timestamp - lastTimestamp));
            intervalNs = (intervalNs * 3 + gap) / 4;
        }
        lastTimestamp = timestamp;
        lastFreshAtNs = nowNs;
        return true;
    }

    // How long to wait before the next session.update: until a little before the next frame is due, at least
    // MIN_SLEEP_MS (also after a stale frame).
    long sleepMs(long nowNs) {
        long due = lastFreshAtNs + intervalNs - EARLY_NS;
        long waitNs = due - nowNs;
        long waitMs = Math.min(intervalNs / 1_000_000L, (waitNs + 999_999L) / 1_000_000L);
        return Math.max(MIN_SLEEP_MS, waitMs);
    }

    long intervalNs() {
        return intervalNs;
    }
}
