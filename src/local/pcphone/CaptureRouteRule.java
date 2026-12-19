package local.pcphone;

final class CaptureRouteRule {

    static final long RETRY_EVERY_MS = 6000; // provisional: wait between recorder restarts while the car microphone is not in use yet
    static final int MAX_RETRIES = 5; // provisional: restarts per route change before the app only reports the mismatch

    private CaptureRouteRule() {
    }

    static boolean shouldRestart(boolean capturing, boolean wantHandsFree, boolean haveHandsFree, long nowMs, long lastRestartAtMs, int retriesDone) {
        if (!capturing || wantHandsFree == haveHandsFree) {
            return false;
        }
        if (retriesDone >= MAX_RETRIES) {
            return false;
        }
        return nowMs - lastRestartAtMs >= RETRY_EVERY_MS;
    }
}
