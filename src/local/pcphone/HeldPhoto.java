package local.pcphone;

import android.os.SystemClock;

final class HeldPhoto {

    private static volatile CapturedPhoto photo;
    private static volatile CapturedPhoto newest;
    private static volatile PhotoLevel lastSentLevel = PhotoLevel.SMALL;

    private HeldPhoto() {
    }

    static void keep(CapturedPhoto incoming) {
        newest = incoming;
        CapturedPhoto held = photo;
        long heldAge = held == null ? 0 : held.ageMs(SystemClock.elapsedRealtime());
        if (HeldPhotoRule.replaces(held == null ? null : held.source(), heldAge, incoming.source())) {
            photo = incoming;
            lastSentLevel = PhotoLevel.SMALL;
        }
    }

    static CapturedPhoto fresh() {
        return freshOf(photo);
    }

    // The newest picture of any kind, as camera-watch fetches each interval frame.
    static CapturedPhoto freshNewest() {
        return freshOf(newest);
    }

    private static CapturedPhoto freshOf(CapturedPhoto held) {
        if (held == null || !held.isFresh(SystemClock.elapsedRealtime())) {
            return null;
        }
        return held;
    }

    static void discard() {
        photo = null;
        newest = null;
    }

    static PhotoLevel lastSentLevel() {
        return lastSentLevel;
    }

    static void recordSentLevel(PhotoLevel level) {
        lastSentLevel = level;
    }
}
