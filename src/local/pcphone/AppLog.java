package local.pcphone;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

final class AppLog {

    private static final String TAG = "PcPhone";
    private static final int LIVE_LINES = 1000;
    private static final long MAX_FILE_BYTES = 5_000_000;
    private static final long CRASH_WRITE_WAIT_MS = 1000;
    private static final String TIME_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS Z";
    private static final AppLogLines LIVE = new AppLogLines(LIVE_LINES);
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private static volatile File folder;
    // Diagnostic "D" lines (measurements such as ar perf); off drops them before logcat and the kept lines.
    static final String DEBUG_LINES_KEY = "debug_log";
    static final boolean DEBUG_LINES_DEFAULT = true;
    private static volatile boolean debugLines = DEBUG_LINES_DEFAULT;

    private AppLog() {
    }

    static synchronized void open(Context context) {
        if (folder != null) {
            return;
        }
        folder = context.getFilesDir();
        debugLines = context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).getBoolean(DEBUG_LINES_KEY, DEBUG_LINES_DEFAULT);
        info("process started pid=" + Process.myPid() + " build=" + BuildVersion.of(context));
        logHowTheLastProcessEnded(context);
        logCrashes();
    }

    static void debugLines(boolean on) {
        debugLines = on;
    }

    static boolean debugLinesOn() {
        return debugLines;
    }

    static void debug(String text) {
        if (!debugLines) {
            return;
        }
        Log.d(TAG, text);
        keep("D", text);
    }

    static void info(String text) {
        Log.i(TAG, text);
        keep("I", text);
    }

    static void event(String direction, JSONObject event) {
        String text = LoggableEvent.describe(event);
        if (text != null) {
            info(direction + " " + text);
        }
    }

    static AppLogLines.Batch liveAfter(long number) {
        return LIVE.after(number);
    }

    static void readSaved(SavedTextReader reader) {
        WRITER.execute(() -> {
            try {
                reader.accept(textOf(older()) + textOf(current()), null);
            } catch (IOException | OutOfMemoryError e) {
                reader.accept(null, String.valueOf(e.getMessage()));
            }
        });
    }

    interface SavedTextReader {

        void accept(String text, String error);
    }

    private static void keep(String severity, String text) {
        Date now = new Date();
        WRITER.execute(() -> {
            String line = new SimpleDateFormat(TIME_PATTERN, Locale.ROOT).format(now) + " " + severity + " " + text.replace('\n', ' ');
            LIVE.add(line);
            try {
                append(line);
            } catch (IOException e) {
                Log.w(TAG, "could not write the log file: " + e.getMessage());
            }
        });
    }

    private static void append(String line) throws IOException {
        if (folder == null) {
            return;
        }
        if (current().length() > MAX_FILE_BYTES && !current().renameTo(older())) {
            throw new IOException("could not start a new file");
        }
        try (FileOutputStream output = new FileOutputStream(current(), true)) {
            output.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String textOf(File file) throws IOException {
        return file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
    }

    private static File current() {
        return new File(folder, "app-log.txt");
    }

    private static File older() {
        return new File(folder, "app-log-older.txt");
    }

    private static void logHowTheLastProcessEnded(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return;
        }
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(null, 0, 1)) {
            String time = new SimpleDateFormat(TIME_PATTERN, Locale.ROOT).format(new Date(exit.getTimestamp()));
            info("last process ended at=" + time + " pid=" + exit.getPid() + " reason_code=" + exit.getReason() + " status=" + exit.getStatus() + " description=" + exit.getDescription());
        }
    }

    private static void logCrashes() {
        Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, crash) -> {
            info("crash, the process is about to end thread=" + thread.getName() + " " + Log.getStackTraceString(crash));
            waitUntilWritten();
            if (next != null) {
                next.uncaughtException(thread, crash);
            }
        });
    }

    private static void waitUntilWritten() {
        CountDownLatch written = new CountDownLatch(1);
        WRITER.execute(written::countDown);
        try {
            written.await(CRASH_WRITE_WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
