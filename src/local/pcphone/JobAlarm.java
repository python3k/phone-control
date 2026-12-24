package local.pcphone;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

final class JobAlarm {

    private JobAlarm() {
    }

    // One alarm clock for the earliest scheduled or snoozed occurrence: exact, also in Doze, and shown as the alarm icon.
    static void wakeAt(Context context, long atMs) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent wake = PendingIntent.getBroadcast(context, 0,
            new Intent(context, JobAlarmReceiver.class).setAction(JobAlarmReceiver.ACTION_WAKE),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (atMs < 0) {
            alarms.cancel(wake);
            return;
        }
        PendingIntent show = PendingIntent.getActivity(context, 0, ScheduledJobsActivity.opening(context, -1),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(atMs, show), wake);
        } catch (SecurityException e) {
            AppLog.info("scheduled jobs: exact alarm refused, an inexact one is set: " + e.getMessage());
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, wake);
        }
    }
}
