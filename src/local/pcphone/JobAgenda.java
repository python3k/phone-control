package local.pcphone;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

// Every change to jobs goes through this one worker, so the database, the alarm and the notifications never race.
final class JobAgenda {

    static final String ACTION_JOBS_CHANGED = "local.pcphone.JOBS_CHANGED";
    static final String ACTION_JOB_DELIVERY = "local.pcphone.JOB_DELIVERY";
    static final String EXTRA_OCCURRENCE = "occurrence";
    static final String EXTRA_DELIVERED = "delivered";
    static final String EXTRA_SESSION = "session";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private JobAgenda() {
    }

    static <T> void load(Context context, Function<JobStore, T> read, Consumer<T> onMain) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            T result = read.apply(JobStore.of(app));
            MAIN.post(() -> onMain.accept(result));
        });
    }

    static void apply(Context context, Consumer<JobStore> write, Runnable done) {
        change(context, store -> {
            write.accept(store);
            return null;
        }, ignored -> {
            if (done != null) {
                done.run();
            }
        });
    }

    // done gets the write's result on the worker, after the alarm and the notifications follow the change.
    static <T> void change(Context context, Function<JobStore, T> write, Consumer<T> done) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            T result = null;
            try {
                result = write.apply(JobStore.of(app));
                refreshNow(app, false);
            } catch (RuntimeException e) {
                AppLog.info("scheduled jobs: change failed: " + e.getMessage());
            } finally {
                done.accept(result);
            }
        });
    }

    static void refresh(Context context, boolean notifyWaitingAgain, Runnable done) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                refreshNow(app, notifyWaitingAgain);
            } catch (RuntimeException e) {
                AppLog.info("scheduled jobs: refresh failed: " + e.getMessage());
            } finally {
                if (done != null) {
                    done.run();
                }
            }
        });
    }

    static void act(Context context, long occurrenceId, OccurrenceStatus next, long snoozedUntil) {
        apply(context, store -> actNow(context, store, occurrenceId, next, snoozedUntil), null);
    }

    static void snooze(Context context, long occurrenceId, SnoozeChoice choice) {
        apply(context, store -> {
            Occurrence occurrence = store.occurrence(occurrenceId);
            ScheduledJob job = occurrence == null ? null : store.job(occurrence.jobId);
            if (job != null) {
                long until = choice.until(System.currentTimeMillis(), occurrence.dueAt, job.rule.zone);
                actNow(context, store, occurrenceId, OccurrenceStatus.SNOOZED, until);
            }
        }, null);
    }

    // The user chose to keep a job whose session is offline: it waits as due, and nothing is sent when the session returns.
    static void keepPending(Context context, long occurrenceId) {
        apply(context, store -> {
            Occurrence occurrence = store.occurrence(occurrenceId);
            if (occurrence != null && occurrence.status.mayBecome(OccurrenceStatus.DUE)) {
                store.save(occurrence.with(OccurrenceStatus.DUE, 0, 0));
            }
        }, null);
    }

    static void reportDelivery(Context context, long occurrenceId, boolean delivered, String session) {
        context.sendBroadcast(new Intent(ACTION_JOB_DELIVERY).setPackage(context.getPackageName())
            .putExtra(EXTRA_OCCURRENCE, occurrenceId).putExtra(EXTRA_DELIVERED, delivered).putExtra(EXTRA_SESSION, session));
    }

    private static void actNow(Context context, JobStore store, long occurrenceId, OccurrenceStatus next, long snoozedUntil) {
        Occurrence occurrence = store.occurrence(occurrenceId);
        if (occurrence == null || !occurrence.status.mayBecome(next)) {
            return;
        }
        long now = System.currentTimeMillis();
        store.save(occurrence.with(next, next == OccurrenceStatus.SNOOZED ? snoozedUntil : 0, now));
        JobNotifier.cancel(context, occurrenceId);
        AppLog.info("scheduled job occurrence " + occurrenceId + " " + occurrence.status.code + " -> " + next.code);
    }

    private static void refreshNow(Context context, boolean notifyWaitingAgain) {
        JobStore store = JobStore.of(context);
        long now = System.currentTimeMillis();
        for (Occurrence occurrence : store.openOccurrences()) {
            OccurrenceStatus arrived = OccurrencePlan.arrival(occurrence, now);
            ScheduledJob job = store.job(occurrence.jobId);
            if (arrived != null) {
                Occurrence changed = occurrence.with(arrived, 0, 0);
                store.save(changed);
                AppLog.info("scheduled job occurrence " + occurrence.id + " is " + arrived.code);
                if (job != null && job.enabled) {
                    JobNotifier.notify(context, job, changed, now);
                }
            } else if (notifyWaitingAgain && occurrence.status.waitsForUser() && job != null && job.enabled) {
                JobNotifier.notify(context, job, occurrence, now);
            }
        }
        for (ScheduledJob job : store.jobs()) {
            long next = OccurrencePlan.nextToPlan(job, store.occurrences(job.id), now);
            if (next > 0) {
                store.addOccurrence(job.id, next);
            }
        }
        JobAlarm.wakeAt(context, OccurrencePlan.nextWake(new ArrayList<>(store.openOccurrences())));
        context.sendBroadcast(new Intent(ACTION_JOBS_CHANGED).setPackage(context.getPackageName()));
    }

    static List<JobSummary> summaries(JobStore store) {
        List<JobSummary> summaries = new ArrayList<>();
        for (ScheduledJob job : store.jobs()) {
            summaries.add(JobSummary.of(store, job));
        }
        return summaries;
    }
}
