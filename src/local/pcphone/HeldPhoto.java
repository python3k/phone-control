package local.pcphone;

import android.os.SystemClock;

final class HeldPhoto {

    private static volatile CapturedPhoto photo;
    private static volatile PhotoLevel lastSentLevel = PhotoLevel.SMALL;

    private HeldPhoto() {
    }

    static void keep(CapturedPhoto newest) {
        photo = newest;
        lastSentLevel = PhotoLevel.SMALL;
    }

    static CapturedPhoto fresh() {
        CapturedPhoto held = photo;
        if (held == null || !held.isFresh(SystemClock.elapsedRealtime())) {
            return null;
        }
        return held;
    }

    static void discard() {
        photo = null;
    }

    static PhotoLevel lastSentLevel() {
        return lastSentLevel;
    }

    static void recordSentLevel(PhotoLevel level) {
        lastSentLevel = level;
    }
}
