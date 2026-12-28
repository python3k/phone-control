package local.pcphone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.service.notification.StatusBarNotification;

// pcphone notify: an AI's nudge to the user, always urgent (sound, vibration, banner). Each alert carries a group of its
// own: Android bundles an app's notifications without a group into one "ranker" group (GroupHelper, isAppGroup), where
// they lose their banner and icon among the scheduled jobs.
final class AlertNotifier {

    private static final String CHANNEL = "claude_alerts_urgent";
    private static final String OLD_CHANNEL = "claude_alerts";
    private static final String GROUP_PREFIX = "claude-alert-";
    private static final String TAG_PREFIX = "claude-alert\n";
    private static final int ID = 0;

    private AlertNotifier() {
    }

    static String tagOf(String sessionId, String key) {
        return TAG_PREFIX + sessionId + "\n" + key;
    }

    static boolean shown(Context context, String tag) {
        for (StatusBarNotification shown : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (tag.equals(shown.getTag()) && shown.getId() == ID) {
                return true;
            }
        }
        return false;
    }

    static void show(Context context, String sessionId, String sessionName, NotifyRequest request) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        createChannels(manager);
        String tag = tagOf(sessionId, request.key());
        int code = tag.hashCode();
        PendingIntent open = PendingIntent.getActivity(context, code,
            ConversationActivity.viewing(context, sessionId).setData(uniqueData("open", tag)),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent dismiss = PendingIntent.getBroadcast(context, code,
            new Intent(context, AlertDismissReceiver.class).setData(uniqueData("dismiss", tag))
                .putExtra(AlertDismissReceiver.EXTRA_TAG, tag),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(context, CHANNEL)
            .setSmallIcon(StatusIcon.resource(context))
            .setContentTitle(request.title)
            .setContentText(request.text)
            .setStyle(new Notification.BigTextStyle().bigText(request.text))
            .setSubText("from " + sessionName)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setGroup(GROUP_PREFIX + sessionId)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(new Notification.Builder(context, CHANNEL)
                .setSmallIcon(StatusIcon.resource(context))
                .setContentTitle(request.title)
                .setSubText("from " + sessionName)
                .build())
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_view),
                "Open", open).build())
            .addAction(new Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
                "Dismiss", dismiss).build())
            .build();
        manager.notify(tag, ID, notification);
    }

    // Null when Android will show the alert; else why not, for the AI to tell the user.
    static String blocked(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            return "notifications of PC Phone are off in Android's settings";
        }
        createChannels(manager);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return "the channel " + channel.getName() + " is off in Android's settings for PC Phone";
        }
        return null;
    }

    static boolean clear(Context context, String tag) {
        boolean was = shown(context, tag);
        context.getSystemService(NotificationManager.class).cancel(tag, ID);
        return was;
    }

    // The earlier normal channel (build 7a0059e) is gone: deleting it takes it out of Android's settings.
    static void dropOldChannel(Context context) {
        context.getSystemService(NotificationManager.class).deleteNotificationChannel(OLD_CHANNEL);
    }

    private static void createChannels(NotificationManager manager) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Claude urgent alerts", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("An AI session needs you: sound, vibration and a banner");
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    // PendingIntents that differ only in extras are the same one; the data keeps each alert's own.
    private static Uri uniqueData(String what, String tag) {
        return new Uri.Builder().scheme("pcphone-alert").authority(what).appendPath(tag).build();
    }
}
