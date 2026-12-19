package local.pcphone;

final class DiagnoseTaps {

    static final long FIX_WINDOW_MS = 10 * 60 * 1000L;
    static final String DIAGNOSE = "[wrench] diagnose";
    static final String DIAGNOSE_AND_FIX = "[wrench] diagnose and fix";
    private static final long NONE = Long.MIN_VALUE;

    private long diagnoseAtMs = NONE;

    String tap(long nowMs) {
        if (fixArmed(nowMs)) {
            diagnoseAtMs = NONE;
            return DIAGNOSE_AND_FIX;
        }
        diagnoseAtMs = nowMs;
        return DIAGNOSE;
    }

    boolean fixArmed(long nowMs) {
        return diagnoseAtMs != NONE && nowMs - diagnoseAtMs <= FIX_WINDOW_MS;
    }

    long armedUntilMs() {
        return diagnoseAtMs == NONE ? NONE : diagnoseAtMs + FIX_WINDOW_MS;
    }
}
