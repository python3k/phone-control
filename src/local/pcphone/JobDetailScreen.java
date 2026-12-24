package local.pcphone;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class JobDetailScreen {

    private static final int HISTORY_SHOWN = 20;

    private final ScheduledJobsActivity activity;
    private final JobViews views;

    JobDetailScreen(ScheduledJobsActivity activity, JobViews views) {
        this.activity = activity;
        this.views = views;
    }

    View view(JobSummary summary) {
        ScheduledJob job = summary.job;
        Occurrence current = summary.current;
        long now = System.currentTimeMillis();
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(views.topBar(job.title, view -> activity.showList(), views.iconButton("\u270E", "Edit", view -> activity.showForm(job))));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(views.dp(16), views.dp(4), views.dp(16), views.dp(32));
        if (current != null) {
            LinearLayout chipLine = new LinearLayout(activity);
            chipLine.addView(views.chip(current, job, now));
            body.addView(chipLine);
        }
        body.addView(views.label("Target session"));
        body.addView(views.sessionLine(job.targetSession, ScheduledJobsActivity.connected(job.targetSession), true));
        body.addView(views.label("Prompt"));
        body.addView(views.box(job.prompt));
        body.addView(views.label("Schedule"));
        body.addView(views.box(scheduleText(summary, now)));
        if (current != null && current.status.open()) {
            body.addView(actions(job, current));
        } else {
            TextView none = views.text(job.enabled ? "Nothing pending. The schedule has no next time." : "The job is off.", 14, JobViews.HINT);
            none.setPadding(0, views.dp(16), 0, 0);
            body.addView(none);
        }
        if (!summary.history.isEmpty()) {
            body.addView(views.label("History"));
            for (int i = 0; i < Math.min(HISTORY_SHOWN, summary.history.size()); i++) {
                Occurrence occurrence = summary.history.get(i);
                TextView line = views.text(JobTimeText.shown(occurrence.dueAt, job.rule.zone, now) + "   " + occurrence.status.code, 14, JobViews.TEXT);
                line.setPadding(0, views.dp(4), 0, views.dp(4));
                body.addView(line);
            }
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    private View actions(ScheduledJob job, Occurrence current) {
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, views.dp(20), 0, 0);
        row.addView(views.button("\u25B6 Execute", JobViews.PRIMARY, view -> activity.execute(job, current)), views.weighted(0));
        row.addView(views.button("Snooze", JobViews.CARD_LINE, view -> new SnoozeSheet(activity, views).show(job, current)), views.weighted(8));
        row.addView(views.button("Dismiss", JobViews.CARD_LINE, view -> activity.dismiss(current)), views.weighted(8));
        return row;
    }

    private static String scheduleText(JobSummary summary, long now) {
        ScheduledJob job = summary.job;
        StringBuilder text = new StringBuilder(job.rule.inWords());
        Occurrence current = summary.current;
        if (current != null && current.status.open()) {
            text.append("\nDue: ").append(JobTimeText.shown(current.dueAt, job.rule.zone, now));
            if (current.status == OccurrenceStatus.SNOOZED) {
                text.append("\nSnoozed until: ").append(JobTimeText.shown(current.snoozedUntil, job.rule.zone, now));
            }
        }
        if (summary.lastExecuted != null) {
            text.append("\nLast run: ").append(JobTimeText.shown(summary.lastExecuted.actedAt, job.rule.zone, now));
        }
        text.append("\nCreated: ").append(JobTimeText.shown(job.createdAt, job.rule.zone, now));
        if (!job.rule.zone.equals(java.time.ZoneId.systemDefault())) {
            text.append("\nTime zone: ").append(job.rule.zone.getId());
        }
        return text.toString();
    }
}
