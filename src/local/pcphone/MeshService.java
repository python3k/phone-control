package local.pcphone;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;

// The 3D build in a process of its own (":mesh"), a short foreground service with a progress notification: if the
// system runs short of memory its low-memory killer takes this process, not the camera and AR in the app's. One build
// per process: the app sends BUILD with the picture in one shared memory region (MeshMemory); this replies with progress,
// then DONE with the mesh in one shared memory region, or FAILED, and then ends its own process, so the model's memory is surely given back. It stops early (FAILED, then
// the process ends) when the system's free memory falls below the abort floor, on a critical trim signal, at the short
// service's time limit and on CANCEL.
public final class MeshService extends Service {

    static final String PROCESS_SUFFIX = ":mesh";
    private static final String CHANNEL_ID = "pcphone_mesh";
    private static final int NOTIFICATION_ID = 7;
    private static final int SHORT_SERVICE_TYPE = 2048;
    private static final long WATCH_MS = 500;
    private static final long NOTIFY_EVERY_MS = 1000;
    private static final long END_DELAY_MS = 300;
    private static final String TAG = "PcPhone";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private Messenger client;
    private volatile long buildId = -1;
    private volatile boolean ended;
    private volatile MeshProgress.Stage stage = MeshProgress.Stage.LOAD;
    private volatile double gridFraction;
    private volatile long stageStartedAt;
    private long loadExpectedMs;
    private long encodeExpectedMs;
    private long lastNotified;
    private int lastPercent = -1;
    private long loadMs;
    private long encodeMs;

    // True in the build process: the app's own start-up (log file, jobs) is skipped there.
    static boolean inBuildProcess(Context context) {
        return processName(context).endsWith(PROCESS_SUFFIX);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "PC Phone 3D figures", NotificationManager.IMPORTANCE_LOW));
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification(0, MeshProgress.Stage.LOAD), SHORT_SERVICE_TYPE);
            } else {
                startForeground(NOTIFICATION_ID, notification(0, MeshProgress.Stage.LOAD));
            }
        } catch (RuntimeException refused) {
            Log.i(TAG, "mesh service not in the foreground: " + refused.getMessage());
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return inbox.getBinder();
    }

    // The app went (or let go): nothing would take the result.
    @Override
    public boolean onUnbind(Intent intent) {
        end();
        return false;
    }

    @Override
    public void onTrimMemory(int level) {
        if (buildId >= 0 && MeshMemoryGate.mustAbortOnTrim(level)) {
            fail("memory low (trim " + level + ")");
        } else if (buildId >= 0) {
            Log.i(TAG, "mesh trim " + level + " ignored, " + availableMb() + " MB free");
        }
    }

    @Override
    public void onTimeout(int startId) {
        fail("time limit of a short service");
    }

    private boolean receive(Message message) {
        Bundle data = message.getData();
        if (message.what == MeshWire.BUILD) {
            SharedMemory memory = MeshMemory.from(data);
            byte[] input = null;
            String unreadable = null;
            try {
                if (buildId >= 0) {
                    return true;
                }
                input = memory == null ? null : MeshMemory.read(memory, from -> MeshWire.takeInput(from, data.getInt(MeshWire.BYTES)));
            } catch (ErrnoException | RuntimeException problem) {
                unreadable = "picture not read: " + problem.getClass().getSimpleName() + ": " + problem.getMessage();
            } finally {
                MeshMemory.close(memory);
            }
            client = message.replyTo;
            start(data, input, unreadable);
        } else if (message.what == MeshWire.CANCEL) {
            end();
        }
        return true;
    }

    private void start(Bundle data, byte[] input, String unreadable) {
        buildId = data.getLong(MeshWire.ID);
        if (unreadable != null) {
            fail(unreadable);
            return;
        }
        int grid = data.getInt(MeshWire.GRID);
        int threads = data.getInt(MeshWire.THREADS);
        File folder = new File(data.getString(MeshWire.FOLDER));
        loadExpectedMs = data.getLong(MeshWire.LOAD_MS);
        encodeExpectedMs = data.getLong(MeshWire.ENCODE_MS);
        HandlerThread watcher = new HandlerThread("mesh-watch");
        watcher.start();
        Handler watch = new Handler(watcher.getLooper());
        long startedAt = SystemClock.elapsedRealtime();
        stageStartedAt = startedAt;
        watch.post(new Runnable() {
            @Override
            public void run() {
                if (ended) {
                    watcher.quitSafely();
                    return;
                }
                long available = availableMb();
                if (MeshMemoryGate.mustAbort(available)) {
                    fail("memory low (" + available + " MB free)");
                    return;
                }
                report();
                watch.postDelayed(this, WATCH_MS);
            }
        });
        Thread worker = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            try {
                if (input == null || input.length != TriposrInput.SIZE * TriposrInput.SIZE * 3) {
                    throw new IllegalStateException("no picture");
                }
                Mesh mesh = new TriposrModel(folder, threads).build(input, grid, this::stage);
                sendMesh(mesh, (SystemClock.elapsedRealtime() - startedAt) / 1000.0);
            } catch (Exception | OutOfMemoryError problem) {
                fail(problem.getClass().getSimpleName() + ": " + problem.getMessage());
            }
        }, "mesh-build");
        worker.start();
    }

    private void stage(MeshProgress.Stage now, double fraction) {
        long time = SystemClock.elapsedRealtime();
        if (now != stage) {
            if (stage == MeshProgress.Stage.LOAD) {
                loadMs = time - stageStartedAt;
            } else if (stage == MeshProgress.Stage.ENCODE) {
                encodeMs = time - stageStartedAt;
            }
            stage = now;
            stageStartedAt = time;
        }
        gridFraction = fraction;
        report();
    }

    private synchronized void report() {
        MeshProgress.Stage now = stage;
        long elapsed = SystemClock.elapsedRealtime() - stageStartedAt;
        double fraction = now == MeshProgress.Stage.LOAD ? MeshProgress.timed(elapsed, loadExpectedMs)
            : now == MeshProgress.Stage.ENCODE ? MeshProgress.timed(elapsed, encodeExpectedMs) : gridFraction;
        int percent = MeshProgress.percent(now, fraction);
        if (percent == lastPercent || ended) {
            return;
        }
        lastPercent = percent;
        Bundle data = new Bundle();
        data.putLong(MeshWire.ID, buildId);
        data.putInt(MeshWire.PERCENT, percent);
        data.putString(MeshWire.STAGE, now.name());
        send(MeshWire.PROGRESS, data);
        long time = SystemClock.elapsedRealtime();
        if (time - lastNotified >= NOTIFY_EVERY_MS) {
            lastNotified = time;
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification(percent, now));
        }
    }

    private void sendMesh(Mesh mesh, double seconds) {
        synchronized (this) {
            if (ended) {
                return;
            }
            ended = true;
        }
        SharedMemory memory = null;
        try {
            memory = MeshMemory.write("pcphone-mesh-result", MeshWire.meshBytes(mesh), to -> MeshWire.putMesh(to, mesh));
            Bundle done = new Bundle();
            done.putLong(MeshWire.ID, buildId);
            done.putDouble(MeshWire.SECONDS, seconds);
            done.putLong(MeshWire.PEAK_MB, peakMb());
            done.putLong(MeshWire.LOAD_MS, loadMs);
            done.putLong(MeshWire.ENCODE_MS, encodeMs);
            done.putParcelable(MeshWire.MEMORY, memory);
            send(MeshWire.DONE, done);
        } catch (ErrnoException | RuntimeException | OutOfMemoryError noMemory) {
            Bundle failed = new Bundle();
            failed.putLong(MeshWire.ID, buildId);
            failed.putString(MeshWire.WHY, "shared memory: " + noMemory.getClass().getSimpleName() + ": " + noMemory.getMessage());
            failed.putLong(MeshWire.PEAK_MB, peakMb());
            send(MeshWire.FAILED, failed);
        } finally {
            MeshMemory.close(memory);
        }
        main.post(this::end);
    }

    private void fail(String why) {
        synchronized (this) {
            if (ended) {
                return;
            }
            Bundle data = new Bundle();
            data.putLong(MeshWire.ID, buildId);
            data.putString(MeshWire.WHY, why);
            data.putLong(MeshWire.PEAK_MB, peakMb());
            send(MeshWire.FAILED, data);
            ended = true;
        }
        main.post(this::end);
    }

    private void send(int what, Bundle data) {
        Messenger to = client;
        if (to == null) {
            return;
        }
        Message message = Message.obtain(null, what);
        message.setData(data);
        try {
            to.send(message);
        } catch (RemoteException notSent) {
            Log.i(TAG, notSent instanceof DeadObjectException ? "mesh client gone"
                : "mesh send failed: " + notSent.getClass().getSimpleName() + ": " + notSent.getMessage());
        }
    }

    // The notification goes, then the whole process, with the model's memory.
    private void end() {
        ended = true;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        main.postDelayed(() -> Process.killProcess(Process.myPid()), END_DELAY_MS);
    }

    private Notification notification(int percent, MeshProgress.Stage now) {
        return new Notification.Builder(this, CHANNEL_ID).setSmallIcon(StatusIcon.resource(this))
            .setContentTitle("Building a 3D figure").setContentText(MeshProgress.label(percent, now))
            .setProgress(100, percent, false).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private long availableMb() {
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(memory);
        return memory.availMem / (1024 * 1024);
    }

    // The process's highest resident memory so far (VmHWM), MB; -1 when unknown.
    private static long peakMb() {
        try (BufferedReader status = new BufferedReader(new FileReader("/proc/self/status"))) {
            for (String line = status.readLine(); line != null; line = status.readLine()) {
                if (line.startsWith("VmHWM:")) {
                    return Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
                }
            }
        } catch (IOException | NumberFormatException e) {
            return -1;
        }
        return -1;
    }

    static String processName(Context context) {
        if (Build.VERSION.SDK_INT >= 28) {
            return android.app.Application.getProcessName();
        }
        try (BufferedReader line = new BufferedReader(new FileReader("/proc/self/cmdline"))) {
            String name = line.readLine();
            return name == null ? "" : name.trim().replace("\u0000", "");
        } catch (IOException e) {
            return context.getPackageName();
        }
    }
}
