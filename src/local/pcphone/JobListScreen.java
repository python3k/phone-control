package local.pcphone;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

final class JobListScreen {

    private final ScheduledJobsActivity activity;
    private final JobViews views;

    JobListScreen(ScheduledJobsActivity activity, JobViews views) {
        this.activity = activity;
        this.views = views;
    }

    View view(List<JobSummary> summaries) {
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(views.topBar("Scheduled jobs", view -> activity.goBack(), null));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(views.dp(12), views.dp(4), views.dp(12), views.dp(96));
        long now = System.currentTimeMillis();
        for (JobSummary summary : summaries) {
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gap.setMargins(0, 0, 0, views.dp(10));
            list.addView(row(summary, now), gap);
        }
        if (summaries.isEmpty()) {
            TextView empty = views.text("No scheduled jobs. Tap + to add one.", 15, JobViews.HINT);
            empty.setPadding(views.dp(8), views.dp(24), views.dp(8), 0);
            list.addView(empty);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        FrameLayout frame = new FrameLayout(activity);
        frame.addView(page);
        TextView add = views.text("+", 28, JobViews.TEXT);
        add.setGravity(Gravity.CENTER);
        add.setContentDescription("Add a scheduled job");
        add.setBackground(views.rounded(JobViews.PRIMARY, 28));
        add.setElevation(views.dp(6));
        add.setOnClickListener(view -> activity.showForm(null));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(views.dp(56), views.dp(56), Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, views.dp(20), views.dp(24));
        frame.addView(add, corner);
        return frame;
    }

    private View row(JobSummary summary, long now) {
        ScheduledJob job = summary.job;
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(views.dp(16), views.dp(8), views.dp(8), views.dp(12));
        card.setBackground(views.rounded(JobViews.CARD, 12));
        card.setAlpha(job.enabled ? 1f : 0.55f);
        card.setOnClickListener(view -> activity.showDetail(job.id));

        LinearLayout top = new LinearLayout(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = views.text(job.title, 17, JobViews.TEXT);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch enabled = new Switch(activity);
        enabled.setChecked(job.enabled);
        enabled.setMinimumHeight(views.dp(48));
        enabled.setContentDescription(job.enabled ? "Switch off" : "Switch on");
        enabled.setOnCheckedChangeListener((button, on) -> activity.setEnabled(job, on));
        top.addView(enabled);
        card.addView(top);

        card.addView(views.sessionLine(job.targetSession, ScheduledJobsActivity.connected(job.targetSession), false));
        TextView when = views.text("\uD83D\uDD52 " + nextText(summary, now) + "   \u21BB " + job.rule.inWords(), 13, JobViews.HINT);
        when.setPadding(0, views.dp(6), 0, views.dp(6));
        card.addView(when);

        LinearLayout status = new LinearLayout(activity);
        status.setGravity(Gravity.CENTER_VERTICAL);
        if (summary.current != null) {
            status.addView(views.chip(summary.current, job, now));
        }
        if (summary.lastExecuted != null) {
            TextView last = views.text("last run " + JobTimeText.shown(summary.lastExecuted.actedAt, job.rule.zone, now), 12, JobViews.HINT);
            last.setPadding(views.dp(10), 0, 0, 0);
            status.addView(last);
        }
        card.addView(status);
        return card;
    }

    private static String nextText(JobSummary summary, long now) {
        if (!summary.job.enabled && (summary.current == null || !summary.current.status.waitsForUser())) {
            return "off";
        }
        if (summary.current == null || !summary.current.status.open()) {
            return "no next time";
        }
        return JobTimeText.shown(summary.current.shownAt(), summary.job.rule.zone, now);
    }
}
