package local.pcphone;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

final class JobStore {

    private static final String JOB_COLUMNS = "j.id, j.title, j.target_session, j.prompt, j.enabled, j.created_at, j.updated_at, "
        + "s.kind, s.at_date, s.at_time, s.days_of_week, s.day_of_month, s.cron, s.time_zone";
    private static final String JOB_QUERY = "SELECT " + JOB_COLUMNS + " FROM job j JOIN schedule s ON s.job_id = j.id";
    private static final String OCCURRENCE_COLUMNS = "id, job_id, due_at, status, snoozed_until, acted_at";
    private static final String SCHEDULED = OccurrenceStatus.SCHEDULED.code;
    private static JobStore shared;

    private final JobDatabase database;

    private JobStore(Context context) {
        database = new JobDatabase(context);
    }

    static synchronized JobStore of(Context context) {
        if (shared == null) {
            shared = new JobStore(context);
        }
        return shared;
    }

    List<ScheduledJob> jobs() {
        List<ScheduledJob> jobs = new ArrayList<>();
        try (Cursor cursor = read().rawQuery(JOB_QUERY + " ORDER BY j.id", null)) {
            while (cursor.moveToNext()) {
                jobs.add(job(cursor));
            }
        }
        return jobs;
    }

    ScheduledJob job(long id) {
        try (Cursor cursor = read().rawQuery(JOB_QUERY + " WHERE j.id = ?", args(id))) {
            return cursor.moveToFirst() ? job(cursor) : null;
        }
    }

    long add(String title, String targetSession, String prompt, JobRule rule, long now) {
        SQLiteDatabase db = write();
        db.beginTransaction();
        try {
            ContentValues job = jobValues(title, targetSession, prompt);
            job.put("enabled", 1);
            job.put("created_at", now);
            job.put("updated_at", now);
            long id = db.insertOrThrow("job", null, job);
            db.insertOrThrow("schedule", null, scheduleValues(id, rule));
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    // An edit reaches only occurrences still to come: the planned one is dropped and planned again from the new rule.
    void update(long id, String title, String targetSession, String prompt, JobRule rule, long now) {
        SQLiteDatabase db = write();
        db.beginTransaction();
        try {
            ContentValues job = jobValues(title, targetSession, prompt);
            job.put("updated_at", now);
            db.update("job", job, "id = ?", args(id));
            db.replaceOrThrow("schedule", null, scheduleValues(id, rule));
            dropPlanned(db, id);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void setEnabled(long id, boolean enabled, long now) {
        SQLiteDatabase db = write();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("enabled", enabled ? 1 : 0);
            values.put("updated_at", now);
            db.update("job", values, "id = ?", args(id));
            if (!enabled) {
                dropPlanned(db, id);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    boolean remove(long id) {
        return write().delete("job", "id = ?", args(id)) > 0;
    }

    List<Occurrence> occurrences(long jobId) {
        return occurrences("job_id = ?", args(jobId));
    }

    List<Occurrence> openOccurrences() {
        return occurrences("status IN ('scheduled', 'due', 'snoozed', 'missed')", null);
    }

    Occurrence occurrence(long id) {
        List<Occurrence> found = occurrences("id = ?", args(id));
        return found.isEmpty() ? null : found.get(0);
    }

    long addOccurrence(long jobId, long dueAt) {
        ContentValues values = new ContentValues();
        values.put("job_id", jobId);
        values.put("due_at", dueAt);
        values.put("status", SCHEDULED);
        return write().insertOrThrow("occurrence", null, values);
    }

    void save(Occurrence occurrence) {
        ContentValues values = new ContentValues();
        values.put("status", occurrence.status.code);
        if (occurrence.snoozedUntil > 0) {
            values.put("snoozed_until", occurrence.snoozedUntil);
        } else {
            values.putNull("snoozed_until");
        }
        if (occurrence.actedAt > 0) {
            values.put("acted_at", occurrence.actedAt);
        } else {
            values.putNull("acted_at");
        }
        write().update("occurrence", values, "id = ?", args(occurrence.id));
    }

    private List<Occurrence> occurrences(String where, String[] whereArgs) {
        List<Occurrence> found = new ArrayList<>();
        try (Cursor cursor = read().rawQuery("SELECT " + OCCURRENCE_COLUMNS + " FROM occurrence WHERE " + where
            + " ORDER BY due_at DESC, id DESC", whereArgs)) {
            while (cursor.moveToNext()) {
                found.add(new Occurrence(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2),
                    OccurrenceStatus.fromCode(cursor.getString(3)), cursor.isNull(4) ? 0 : cursor.getLong(4),
                    cursor.isNull(5) ? 0 : cursor.getLong(5)));
            }
        }
        return found;
    }

    void dropAllPlanned() {
        write().delete("occurrence", "status = ?", new String[] {SCHEDULED});
    }

    private static void dropPlanned(SQLiteDatabase db, long jobId) {
        db.delete("occurrence", "job_id = ? AND status = ?", new String[] {String.valueOf(jobId), SCHEDULED});
    }

    private static ScheduledJob job(Cursor cursor) {
        JobRule rule = new JobRule(ScheduleKind.fromCode(cursor.getString(7)), LocalDate.parse(cursor.getString(8)),
            LocalTime.parse(cursor.getString(9)), cursor.getInt(10), cursor.getInt(11), cursor.getString(12),
            ZoneId.systemDefault());
        return new ScheduledJob(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
            cursor.getInt(4) != 0, cursor.getLong(5), cursor.getLong(6), rule);
    }

    private static ContentValues jobValues(String title, String targetSession, String prompt) {
        ContentValues values = new ContentValues();
        values.put("title", title.trim());
        values.put("target_session", targetSession.trim());
        values.put("prompt", prompt.trim());
        return values;
    }

    private static ContentValues scheduleValues(long jobId, JobRule rule) {
        ContentValues values = new ContentValues();
        values.put("job_id", jobId);
        values.put("kind", rule.kind.code);
        values.put("at_date", rule.atDate.toString());
        values.put("at_time", JobTimeText.clock(rule.atTime));
        values.put("days_of_week", rule.daysOfWeek);
        values.put("day_of_month", rule.dayOfMonth);
        values.put("cron", rule.cron);
        values.put("time_zone", rule.zone.getId());
        return values;
    }

    private static String[] args(long id) {
        return new String[] {String.valueOf(id)};
    }

    private SQLiteDatabase read() {
        return database.getReadableDatabase();
    }

    private SQLiteDatabase write() {
        return database.getWritableDatabase();
    }
}
