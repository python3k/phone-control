package local.pcphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

// Alarms do not survive a reboot and must be set again after an update or a clock change; a firing missed meanwhile
// turns missed. After a reboot or an update the notifications of jobs still waiting are shown again.
public class JobSystemEventReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = String.valueOf(intent.getAction());
        boolean showWaitingAgain = action.equals(Intent.ACTION_BOOT_COMPLETED) || action.equals(Intent.ACTION_MY_PACKAGE_REPLACED);
        AppLog.info("scheduled jobs: " + action);
        PendingResult pending = goAsync();
        JobAgenda.refresh(context, showWaitingAgain, pending::finish);
    }
}
