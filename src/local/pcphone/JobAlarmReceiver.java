package local.pcphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class JobAlarmReceiver extends BroadcastReceiver {

    static final String ACTION_WAKE = "local.pcphone.JOB_WAKE";
    static final String ACTION_SNOOZE = "local.pcphone.JOB_SNOOZE";

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        if (ACTION_SNOOZE.equals(intent.getAction())) {
            long occurrence = intent.getLongExtra(JobAgenda.EXTRA_OCCURRENCE, -1);
            JobAgenda.snooze(context, occurrence, SnoozeChoice.TEN_MINUTES);
            JobAgenda.refresh(context, false, pending::finish);
            return;
        }
        JobAgenda.refresh(context, false, pending::finish);
    }
}
