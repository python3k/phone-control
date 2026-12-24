package local.pcphone;

import java.util.List;

final class JobSummary {

    final ScheduledJob job;
    final List<Occurrence> history;
    final Occurrence current;
    final Occurrence lastExecuted;

    JobSummary(ScheduledJob job, List<Occurrence> newestFirst) {
        this.job = job;
        this.history = newestFirst;
        current = OccurrencePlan.current(newestFirst);
        Occurrence executed = null;
        for (Occurrence occurrence : newestFirst) {
            if (executed == null && occurrence.status == OccurrenceStatus.EXECUTED) {
                executed = occurrence;
            }
        }
        lastExecuted = executed;
    }

    static JobSummary of(JobStore store, ScheduledJob job) {
        return new JobSummary(job, store.occurrences(job.id));
    }
}
