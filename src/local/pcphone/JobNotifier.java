package local.pcphone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;

final class JobNotifier {

    private static final String CHANNEL_ID = "scheduled_jobs";
    private static final String TAG = "scheduled-job";

    private JobNotifier() {
    }

    static void notify(Context context, ScheduledJob job, Occurrence occurrence, long now) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Scheduled jobs", NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(channel);
        int code = (int) occurrence.id;
        PendingIntent open = PendingIntent.getActivity(context, code, ScheduledJobsActivity.opening(context, job.id),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent snooze = PendingIntent.getBroadcast(context, code, new Intent(context, JobAlarmReceiver.class)
                .setAction(JobAlarmReceiver.ACTION_SNOOZE).putExtra(JobAgenda.EXTRA_OCCURRENCE, occurrence.id),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String when = JobTimeText.shown(occurrence.dueAt, job.rule.zone, now);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(StatusIcon.resource(context))
            .setContentTitle("Scheduled job: " + job.title)
            .setContentText(job.firstLineOfPrompt())
            .setSubText(job.targetSession + " \u00B7 " + (occurrence.status == OccurrenceStatus.MISSED ? "missed, was due " : "") + when)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_lock_idle_alarm),
                "Snooze 10 min", snooze).build())
            .build();
        manager.notify(TAG, code, notification);
    }

    static void cancel(Context context, long occurrenceId) {
        context.getSystemService(NotificationManager.class).cancel(TAG, (int) occurrenceId);
    }
}
