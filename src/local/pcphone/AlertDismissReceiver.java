package local.pcphone;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlertDismissReceiver extends BroadcastReceiver {

    static final String EXTRA_TAG = "alert_tag";

    @Override
    public void onReceive(Context context, Intent intent) {
        String tag = intent.getStringExtra(EXTRA_TAG);
        if (tag != null) {
            context.getSystemService(NotificationManager.class).cancel(tag, 0);
        }
    }
}
