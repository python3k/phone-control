package local.pcphone;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

final class JobDatabase extends SQLiteOpenHelper {

    private static final String NAME = "scheduled-jobs.db";
    private static final int VERSION = 1;

    JobDatabase(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE job ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
            + "title TEXT NOT NULL, "
            + "target_session TEXT NOT NULL, "
            + "prompt TEXT NOT NULL, "
            + "enabled INTEGER NOT NULL DEFAULT 1, "
            + "created_at INTEGER NOT NULL, "
            + "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE schedule ("
            + "job_id INTEGER PRIMARY KEY REFERENCES job(id) ON DELETE CASCADE, "
            + "kind TEXT NOT NULL CHECK (kind IN ('once', 'daily', 'weekdays', 'monthly', 'cron')), "
            + "at_date TEXT NOT NULL, "
            + "at_time TEXT NOT NULL, "
            + "days_of_week INTEGER NOT NULL DEFAULT 0, "
            + "day_of_month INTEGER NOT NULL DEFAULT 0, "
            + "cron TEXT NOT NULL DEFAULT '', "
            + "time_zone TEXT NOT NULL)");
        db.execSQL("CREATE TABLE occurrence ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
            + "job_id INTEGER NOT NULL REFERENCES job(id) ON DELETE CASCADE, "
            + "due_at INTEGER NOT NULL, "
            + "status TEXT NOT NULL CHECK (status IN ('scheduled', 'due', 'snoozed', 'executed', 'dismissed', 'missed')), "
            + "snoozed_until INTEGER, "
            + "acted_at INTEGER)");
        db.execSQL("CREATE INDEX occurrence_by_job ON occurrence(job_id, due_at)");
        db.execSQL("CREATE INDEX occurrence_by_status ON occurrence(status)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }
}
