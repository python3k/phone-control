package local.pcphone;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

final class SnoozeSheet {

    private final ScheduledJobsActivity activity;
    private final JobViews views;

    SnoozeSheet(ScheduledJobsActivity activity, JobViews views) {
        this.activity = activity;
        this.views = views;
    }

    void show(ScheduledJob job, Occurrence occurrence) {
        Dialog sheet = new Dialog(activity);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(views.dp(20), views.dp(16), views.dp(20), views.dp(24));
        android.graphics.drawable.GradientDrawable top = views.rounded(JobViews.CARD, 16);
        top.setCornerRadii(new float[] {views.dp(16), views.dp(16), views.dp(16), views.dp(16), 0, 0, 0, 0});
        content.setBackground(top);
        content.addView(views.text("Snooze until", 18, JobViews.TEXT));
        long now = System.currentTimeMillis();
        for (SnoozeChoice choice : SnoozeChoice.values()) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(views.dp(56));
            TextView label = views.text(choice.label, 16, JobViews.TEXT);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(views.text(JobTimeText.shown(choice.until(now, occurrence.dueAt, job.rule.zone), job.rule.zone, now), 13, JobViews.HINT));
            row.setOnClickListener(view -> {
                activity.snooze(occurrence, choice);
                sheet.dismiss();
            });
            content.addView(row);
        }
        sheet.setContentView(content);
        sheet.show();
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
