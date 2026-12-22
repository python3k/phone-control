package local.pcphone;

// The robot's hands on the floating bubble: lit while a screen command runs and for a short hold after the last one,
// so a single tap is still seen. A command that never reports back stops counting after STUCK_MS.
final class HandsLight {

    static final long HOLD_MS = 2000;
    static final long STUCK_MS = 20000;
    private static final long LONG_AGO = Long.MIN_VALUE / 2;

    private int running;
    private long lastStartMs = LONG_AGO;
    private long lastEndMs = LONG_AGO;

    void started(long now) {
        if (!runningFresh(now)) {
            running = 0;
        }
        running++;
        lastStartMs = now;
    }

    void finished(long now) {
        if (running > 0) {
            running--;
        }
        lastEndMs = now;
    }

    private boolean runningFresh(long now) {
        return running > 0 && now - lastStartMs < STUCK_MS;
    }

    boolean lit(long now) {
        return runningFresh(now) || now - lastEndMs < HOLD_MS || now - lastStartMs < HOLD_MS;
    }

    // How long until lit() may change by itself; 0 when it stays dark.
    long recheckInMs(long now) {
        if (!lit(now)) {
            return 0;
        }
        long wait = Math.max(HOLD_MS - (now - lastEndMs), HOLD_MS - (now - lastStartMs));
        if (runningFresh(now)) {
            wait = Math.max(wait, STUCK_MS - (now - lastStartMs));
        }
        return Math.max(1, wait);
    }
}
