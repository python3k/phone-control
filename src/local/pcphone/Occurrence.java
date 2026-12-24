package local.pcphone;

final class Occurrence {

    final long id;
    final long jobId;
    final long dueAt;
    final OccurrenceStatus status;
    final long snoozedUntil;
    final long actedAt;

    Occurrence(long id, long jobId, long dueAt, OccurrenceStatus status, long snoozedUntil, long actedAt) {
        this.id = id;
        this.jobId = jobId;
        this.dueAt = dueAt;
        this.status = status;
        this.snoozedUntil = snoozedUntil;
        this.actedAt = actedAt;
    }

    Occurrence with(OccurrenceStatus next, long nextSnoozedUntil, long nextActedAt) {
        return new Occurrence(id, jobId, dueAt, next, nextSnoozedUntil, nextActedAt);
    }

    long wakeAt() {
        return status == OccurrenceStatus.SNOOZED ? snoozedUntil : status == OccurrenceStatus.SCHEDULED ? dueAt : -1;
    }

    long shownAt() {
        return status == OccurrenceStatus.SNOOZED ? snoozedUntil : dueAt;
    }
}
