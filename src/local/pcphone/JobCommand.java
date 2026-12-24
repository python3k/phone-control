package local.pcphone;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

// pcphone job: the client sends "job " and a base64 JSON object {op, id, title, session, prompt, at, repeat, time, days, day, cron}.
final class JobCommand {

    private static final int HISTORY_SHOWN = 20;
    private static final List<String> OPS = Arrays.asList("add", "edit", "remove", "on", "off");

    private final Context context;
    private final Consumer<JSONObject> reply;

    JobCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context;
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.startsWith("job ");
    }

    void run(String line) {
        JSONObject request;
        try {
            request = new JSONObject(new String(Base64.decode(line.substring("job ".length()).trim(), Base64.DEFAULT), StandardCharsets.UTF_8));
        } catch (JSONException | IllegalArgumentException e) {
            reply.accept(failure("the job request could not be read"));
            return;
        }
        String op = request.optString("op");
        long id = request.optLong("id", -1);
        Map<String, String> options = options(request);
        if (op.equals("list") || op.equals("show")) {
            JobAgenda.load(context, store -> answer(store, op, id), reply);
            return;
        }
        JobAgenda.change(context, store -> perform(store, op, id, options), result -> {
            if (result == null) {
                reply.accept(failure("the job could not be saved"));
            } else if (result.optBoolean("ok") && result.has("id") && !op.equals("remove")) {
                JobAgenda.load(context, store -> answer(store, op, result.optLong("id")), reply);
            } else {
                reply.accept(result);
            }
        });
    }

    private static JSONObject perform(JobStore store, String op, long id, Map<String, String> options) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        if (!OPS.contains(op)) {
            return failure("job commands are add, list, show, edit, remove, on, off");
        }
        try {
            if (op.equals("add")) {
                JobRule rule = JobRuleInput.build(null, options, zone, LocalDate.now(zone));
                String problem = firstProblem(ScheduledJob.problem(options.get("title"), options.get("session"), options.get("prompt")), rule.problemAt(now));
                if (problem != null) {
                    return failure(problem);
                }
                return ok(op, store.add(options.get("title"), options.get("session"), options.get("prompt"), rule, now));
            }
            ScheduledJob job = store.job(id);
            if (job == null) {
                return failure("there is no job " + id + ", see pcphone job list");
            }
            if (op.equals("edit")) {
                JobRule rule = JobRuleInput.touchesSchedule(options) ? JobRuleInput.build(job.rule, options, zone, LocalDate.now(zone)) : job.rule;
                String title = options.containsKey("title") ? options.get("title") : job.title;
                String session = options.containsKey("session") ? options.get("session") : job.targetSession;
                String prompt = options.containsKey("prompt") ? options.get("prompt") : job.prompt;
                String problem = firstProblem(ScheduledJob.problem(title, session, prompt), JobRuleInput.touchesSchedule(options) ? rule.problemAt(now) : null);
                if (problem != null) {
                    return failure(problem);
                }
                store.update(id, title, session, prompt, rule, now);
            } else if (op.equals("on") || op.equals("off")) {
                store.setEnabled(id, op.equals("on"), now);
            } else {
                store.remove(id);
            }
            return ok(op, id);
        } catch (IllegalArgumentException e) {
            return failure(e.getMessage());
        }
    }

    private static JSONObject answer(JobStore store, String op, long id) {
        try {
            if (op.equals("list")) {
                JSONArray jobs = new JSONArray();
                for (JobSummary summary : JobAgenda.summaries(store)) {
                    jobs.put(describe(summary, false));
                }
                return new JSONObject().put("event", "jobs").put("ok", true).put("jobs", jobs);
            }
            ScheduledJob job = store.job(id);
            if (job == null) {
                return failure("there is no job " + id + ", see pcphone job list");
            }
            return new JSONObject().put("event", "job").put("ok", true).put("op", op).put("job", describe(JobSummary.of(store, job), true));
        } catch (JSONException e) {
            return failure(e.getMessage());
        }
    }

    private static JSONObject describe(JobSummary summary, boolean withHistory) throws JSONException {
        ScheduledJob job = summary.job;
        JobRule rule = job.rule;
        JSONObject schedule = new JSONObject().put("kind", rule.kind.code).put("words", rule.inWords())
            .put("at_date", rule.atDate.toString()).put("at_time", JobTimeText.clock(rule.atTime)).put("time_zone", rule.zone.getId());
        if (rule.kind == ScheduleKind.WEEKDAYS) {
            schedule.put("days", WeekDays.inWords(rule.daysOfWeek));
        }
        if (rule.kind == ScheduleKind.MONTHLY) {
            schedule.put("day_of_month", rule.dayOfMonth);
        }
        if (rule.kind == ScheduleKind.CRON) {
            schedule.put("cron", rule.cron);
        }
        JSONObject json = new JSONObject().put("id", job.id).put("title", job.title).put("session", job.targetSession)
            .put("enabled", job.enabled).put("schedule", schedule)
            .put("prompt", withHistory ? job.prompt : job.firstLineOfPrompt());
        if (summary.current != null) {
            json.put("current", occurrence(summary.current, rule.zone));
        }
        if (withHistory) {
            JSONArray history = new JSONArray();
            List<Occurrence> all = summary.history;
            for (int i = 0; i < Math.min(HISTORY_SHOWN, all.size()); i++) {
                history.put(occurrence(all.get(i), rule.zone));
            }
            json.put("occurrences", history);
        }
        return json;
    }

    private static JSONObject occurrence(Occurrence occurrence, ZoneId zone) throws JSONException {
        JSONObject json = new JSONObject().put("id", occurrence.id).put("status", occurrence.status.code)
            .put("due_at", JobTimeText.entered(occurrence.dueAt, zone));
        if (occurrence.status == OccurrenceStatus.SNOOZED) {
            json.put("snoozed_until", JobTimeText.entered(occurrence.snoozedUntil, zone));
        }
        return json;
    }

    private static Map<String, String> options(JSONObject request) {
        Map<String, String> options = new HashMap<>();
        Iterator<String> keys = request.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!key.equals("op") && !key.equals("id") && !request.isNull(key)) {
                options.put(key, request.optString(key));
            }
        }
        return options;
    }

    private static String firstProblem(String first, String second) {
        return first != null ? first : second;
    }

    private static JSONObject ok(String op, long id) {
        try {
            return new JSONObject().put("event", "job").put("ok", true).put("op", op).put("id", id);
        } catch (JSONException e) {
            return failure(e.getMessage());
        }
    }

    private static JSONObject failure(String message) {
        try {
            return new JSONObject().put("event", "job").put("ok", false).put("message", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
