package local.pcphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

// Alarms do not survive a reboot and must be set again after an update or a clock change; a firing missed meanwhile
// turns missed. After a reboot or an update the notifications of jobs still waiting are shown again. Jobs follow the
// phone's current time zone, like a clock alarm, so a zone change plans every coming firing again.
public class JobSystemEventReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = String.valueOf(intent.getAction());
        boolean showWaitingAgain = action.equals(Intent.ACTION_BOOT_COMPLETED) || action.equals(Intent.ACTION_MY_PACKAGE_REPLACED);
        AppLog.info("scheduled jobs: " + action);
        PendingResult pending = goAsync();
        if (action.equals(Intent.ACTION_TIMEZONE_CHANGED)) {
            JobAgenda.apply(context, JobStore::dropAllPlanned, () -> JobAgenda.refresh(context, false, pending::finish));
        } else {
            JobAgenda.refresh(context, showWaitingAgain, pending::finish);
        }
    }
}
