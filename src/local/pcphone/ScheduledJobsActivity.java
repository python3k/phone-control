package local.pcphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class ScheduledJobsActivity extends Activity {

    static final String EXTRA_JOB_ID = "job_id";

    private enum Screen { LIST, DETAIL, FORM }

    private JobViews views;
    private FrameLayout root;
    private Screen screen = Screen.LIST;
    private long shownJobId = -1;
    private ScheduledJob editing;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (JobAgenda.ACTION_JOB_DELIVERY.equals(intent.getAction())) {
                deliveryAnswered(intent);
            } else if (VoiceService.ACTION_SESSIONS_CHANGED.equals(intent.getAction()) && screen == Screen.FORM) {
                return;
            } else {
                reload();
            }
        }
    };

    static Intent opening(Context context, long jobId) {
        return new Intent(context, ScheduledJobsActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_JOB_ID, jobId);
    }

    static boolean connected(String sessionName) {
        for (SessionDirectory.Session session : VoiceService.sessionsNow) {
            if (session.green && session.name.equals(sessionName)) {
                return true;
            }
        }
        return false;
    }

    static List<String> sessionNames() {
        Set<String> names = new LinkedHashSet<>();
        for (SessionDirectory.Session session : VoiceService.sessionsNow) {
            if (session.green) {
                names.add(session.name);
            }
        }
        for (SessionDirectory.Session session : VoiceService.sessionsNow) {
            names.add(session.name);
        }
        return new ArrayList<>(names);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.info("scheduled jobs screen opened");
        views = new JobViews(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(JobViews.BACKGROUND);
        setContentView(root);
        open(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        open(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(JobAgenda.ACTION_JOBS_CHANGED);
        filter.addAction(JobAgenda.ACTION_JOB_DELIVERY);
        filter.addAction(VoiceService.ACTION_SESSIONS_CHANGED);
        registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED);
        reload();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(changes);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (screen == Screen.FORM && editing != null) {
            showDetail(editing.id);
        } else if (screen != Screen.LIST) {
            showList();
        } else {
            goBack();
        }
    }

    private void open(Intent intent) {
        long jobId = intent == null ? -1 : intent.getLongExtra(EXTRA_JOB_ID, -1);
        if (jobId > 0) {
            showDetail(jobId);
        } else {
            showList();
        }
    }

    private void reload() {
        if (screen == Screen.LIST) {
            showList();
        } else if (screen == Screen.DETAIL) {
            showDetail(shownJobId);
        }
    }

    void showList() {
        screen = Screen.LIST;
        editing = null;
        JobAgenda.load(this, JobAgenda::summaries, summaries -> {
            if (screen == Screen.LIST) {
                show(new JobListScreen(this, views).view(summaries));
            }
        });
    }

    void showDetail(long jobId) {
        screen = Screen.DETAIL;
        shownJobId = jobId;
        editing = null;
        JobAgenda.load(this, store -> {
            ScheduledJob job = store.job(jobId);
            return job == null ? null : JobSummary.of(store, job);
        }, summary -> {
            if (screen != Screen.DETAIL || shownJobId != jobId) {
                return;
            }
            if (summary == null) {
                showList();
            } else {
                show(new JobDetailScreen(this, views).view(summary));
            }
        });
    }

    void showForm(ScheduledJob job) {
        screen = Screen.FORM;
        editing = job;
        show(new JobFormScreen(this, views, job).view());
    }

    void goBack() {
        if (isTaskRoot()) {
            startActivity(new Intent(this, ConversationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
    }

    void setEnabled(ScheduledJob job, boolean enabled) {
        JobAgenda.apply(this, store -> store.setEnabled(job.id, enabled, System.currentTimeMillis()), null);
        Toast.makeText(this, enabled ? "Job on" : "Job off, it will not notify", Toast.LENGTH_SHORT).show();
    }

    // Nothing runs on its own: only this tap sends the prompt, and only to a connected session.
    void execute(ScheduledJob job, Occurrence occurrence) {
        if (!connected(job.targetSession)) {
            askKeepPending(job.targetSession, occurrence.id);
            return;
        }
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_CONFIG)
            .putExtra(VoiceService.EXTRA_CONFIG_LINE, "job-deliver " + occurrence.id));
    }

    void dismiss(Occurrence occurrence) {
        JobAgenda.act(this, occurrence.id, OccurrenceStatus.DISMISSED, 0);
        Toast.makeText(this, "Dismissed", Toast.LENGTH_SHORT).show();
    }

    void snooze(Occurrence occurrence, SnoozeChoice choice) {
        JobAgenda.snooze(this, occurrence.id, choice);
    }

    void save(ScheduledJob job, String title, String session, String prompt, JobRule rule) {
        long now = System.currentTimeMillis();
        JobAgenda.change(this, store -> {
            if (job == null) {
                return store.add(title, session, prompt, rule, now);
            }
            store.update(job.id, title, session, prompt, rule, now);
            return job.id;
        }, id -> runOnUiThread(() -> {
            if (id == null) {
                Toast.makeText(this, "Not saved", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                showDetail(id);
            }
        }));
    }

    void delete(ScheduledJob job) {
        new AlertDialog.Builder(this)
            .setTitle("Delete " + job.title + "?")
            .setMessage("The job and its history are deleted.")
            .setPositiveButton("Delete", (dialog, which) -> JobAgenda.apply(this, store -> store.remove(job.id), () -> runOnUiThread(this::showList)))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void askKeepPending(String session, long occurrenceId) {
        new AlertDialog.Builder(this)
            .setTitle(session + " is not connected")
            .setMessage(session + " is not connected. Keep the job pending?\nIt stays due and is sent only when you tap Execute again.")
            .setPositiveButton("Keep pending", (dialog, which) -> JobAgenda.keepPending(this, occurrenceId))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void deliveryAnswered(Intent intent) {
        String session = String.valueOf(intent.getStringExtra(JobAgenda.EXTRA_SESSION));
        if (intent.getBooleanExtra(JobAgenda.EXTRA_DELIVERED, false)) {
            Toast.makeText(this, "Sent to " + session, Toast.LENGTH_SHORT).show();
        } else {
            askKeepPending(session, intent.getLongExtra(JobAgenda.EXTRA_OCCURRENCE, -1));
        }
    }

    private void show(View page) {
        root.removeAllViews();
        root.addView(page, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }
}
