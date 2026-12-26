package local.pcphone;

// How often something ran and how long it took, between two readings. Adding costs no allocation, so it can run every
// frame; take() hands out the interval and starts the next one.
final class ArTiming {

    static final class Reading {
        final int count;
        final double averageMs;
        final double maxMs;

        Reading(int count, double averageMs, double maxMs) {
            this.count = count;
            this.averageMs = averageMs;
            this.maxMs = maxMs;
        }
    }

    private static final double NANOS_PER_MS = 1_000_000.0;

    private int count;
    private long totalNs;
    private long maxNs;

    synchronized void add(long nanos) {
        if (nanos < 0) {
            return;
        }
        count++;
        totalNs += nanos;
        maxNs = Math.max(maxNs, nanos);
    }

    synchronized Reading take() {
        Reading reading = new Reading(count, count == 0 ? 0 : totalNs / NANOS_PER_MS / count, maxNs / NANOS_PER_MS);
        count = 0;
        totalNs = 0;
        maxNs = 0;
        return reading;
    }
}
