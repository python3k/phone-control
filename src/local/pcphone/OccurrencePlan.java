package local.pcphone;

import java.util.List;

final class OccurrencePlan {

    static final long LATE_AFTER_MS = 10 * 60 * 1000L;

    private OccurrencePlan() {
    }

    // An occurrence that reaches its time is due; one noticed much later (the phone was off) is missed and shown late.
    static OccurrenceStatus arrival(Occurrence occurrence, long nowMs) {
        long wakeAt = occurrence.wakeAt();
        if (wakeAt < 0 || wakeAt > nowMs) {
            return null;
        }
        return nowMs - wakeAt > LATE_AFTER_MS ? OccurrenceStatus.MISSED : OccurrenceStatus.DUE;
    }

    // Each enabled job keeps one scheduled occurrence ahead; firings missed while the phone was off are not replayed.
    static long nextToPlan(ScheduledJob job, List<Occurrence> occurrences, long nowMs) {
        if (!job.enabled) {
            return -1;
        }
        long after = nowMs;
        for (Occurrence occurrence : occurrences) {
            if (occurrence.status == OccurrenceStatus.SCHEDULED) {
                return -1;
            }
            after = Math.max(after, occurrence.dueAt);
        }
        return job.rule.nextDueAfter(after);
    }

    static long nextWake(List<Occurrence> occurrences) {
        long next = -1;
        for (Occurrence occurrence : occurrences) {
            long wakeAt = occurrence.wakeAt();
            if (wakeAt >= 0 && (next < 0 || wakeAt < next)) {
                next = wakeAt;
            }
        }
        return next;
    }

    // The occurrence a job shows in the list: one waiting for the user first, then a snoozed, then the next scheduled, else the latest.
    static Occurrence current(List<Occurrence> newestFirst) {
        Occurrence best = null;
        for (Occurrence occurrence : newestFirst) {
            if (best == null || rank(occurrence.status) > rank(best.status)) {
                best = occurrence;
            }
        }
        return best;
    }

    private static int rank(OccurrenceStatus status) {
        if (status.waitsForUser()) {
            return 3;
        }
        return status == OccurrenceStatus.SNOOZED ? 2 : status == OccurrenceStatus.SCHEDULED ? 1 : 0;
    }
}
