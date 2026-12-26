package local.pcphone;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.system.ErrnoException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The figures' 3D builds (mockup T1, with the user's later change): a tap on a thumbnail's 360 circle queues that
// figure; one build runs at a time in the build process (MeshService), only when the system has enough free memory;
// the finished mesh comes back once, its views all around are drawn here (MeshRaster) and the mesh is dropped. Then
// the figure keeps both its flat cut-out and its views, so the column's 360 button switches every figure between the
// 3D view (the view nearest the camera's angle) and the flat one at once, with no work. A figure's X, the eraser and
// the camera closing take its build (stopped if running), its views and its place in the queue. Nothing goes to disk.
// Main thread only, except shown() and the status getters.
final class NpcMeshes {

    static final NpcMeshes shared = new NpcMeshes();
    static final String VIEW_3D = "3d";
    static final String VIEW_2D = "2d";
    private static final long MEMORY_RETRY_MS = 3000;
    private static final long NEXT_BUILD_DELAY_MS = 1500;
    private static final long DEFAULT_LOAD_MS = 3000;
    private static final long DEFAULT_ENCODE_MS = 20000;
    private static final long DEFAULT_ENCODE_WITH_AR_MS = 60000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MeshQueue queue = new MeshQueue();
    private final Map<Long, Bitmap> photos = new HashMap<>();
    private final Map<Long, NpcFigure> turned = new HashMap<>();
    private volatile Map<Long, NpcFigure> turnedNow = Collections.emptyMap();
    private final List<Runnable> listeners = new ArrayList<>();
    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private final Runnable pump = this::pump;
    private Context context;
    private Connection connection;
    private WireBuild current;
    private volatile boolean view3d = true;
    private volatile int readyNow;
    private volatile int waitingNow;
    private volatile String buildingNow = "";
    private long loadMs = DEFAULT_LOAD_MS;
    private long encodeMs = DEFAULT_ENCODE_MS;
    private long encodeWithArMs = DEFAULT_ENCODE_WITH_AR_MS;

    private static final class WireBuild {
        final long id;
        final boolean withAr;
        byte[] input;
        boolean done;

        WireBuild(long id, boolean withAr) {
            this.id = id;
            this.withAr = withAr;
        }
    }

    private NpcMeshes() {
    }

    void start(Context appContext) {
        if (context == null) {
            context = appContext.getApplicationContext();
        }
    }

    void listen(Runnable listener) {
        listeners.add(listener);
    }

    void unlisten(Runnable listener) {
        listeners.remove(listener);
    }

    // The folder the model is read from, else null (the 360 circles then only explain where to put it).
    File modelFolder() {
        return context == null ? null : MeshSettings.modelFolder(context);
    }

    String missingText() {
        return context == null ? "" : MeshSettings.missingText(context);
    }

    // A tap on a thumbnail's 360 circle: a new or failed figure is queued; a queued, building or finished one stays as
    // it is. True when it was queued.
    boolean request(long id, Bitmap photo) {
        if (context == null || photo == null || !queue.request(id)) {
            return false;
        }
        photos.put(id, photo);
        AppLog.info("mesh queued id=" + id);
        changed();
        pump();
        return true;
    }

    MeshQueue.Entry entry(long id) {
        return queue.get(id);
    }

    // The figures still there; every other figure's build, views and queue place go.
    void keepOnly(Collection<Long> ids) {
        Long stopped = queue.keepOnly(ids);
        boolean any = photos.keySet().retainAll(ids) | turned.keySet().retainAll(ids);
        if (stopped != null) {
            AppLog.info("mesh cancelled id=" + stopped + " (figure removed)");
            stopBuild();
            handler.postDelayed(pump, NEXT_BUILD_DELAY_MS);
            any = true;
        }
        if (any) {
            publish();
            handler.post(this::changed);
        }
    }

    // The column's 360 button: every figure with 3D between its views and its flat cut-out. Only while one has 3D.
    boolean toggleView() {
        if (turned.isEmpty()) {
            return false;
        }
        view3d = !view3d;
        AppLog.info("mesh view " + viewCode());
        changed();
        return true;
    }

    boolean view3d() {
        return view3d;
    }

    String viewCode() {
        return view3d ? VIEW_3D : VIEW_2D;
    }

    // For the AR drawing (any thread): the figure as it shows now, its 3D views or its flat cut-out.
    NpcFigure shown(long id, NpcFigure flat) {
        return MeshViews.shown(view3d, turnedNow.get(id), flat);
    }

    int readyCount() {
        return readyNow;
    }

    int waitingCount() {
        return waitingNow;
    }

    // "id/percent" of the build running, else empty.
    String buildingText() {
        return buildingNow;
    }

    private void pump() {
        handler.removeCallbacks(pump);
        if (context == null || current != null) {
            return;
        }
        MeshQueue.Entry next = queue.next();
        if (next == null) {
            return;
        }
        long available = availableMb();
        long needed = MeshSettings.minMb(context);
        if (!MeshMemoryGate.mayStart(available, needed)) {
            if (next.state != MeshQueue.State.WAITING_MEMORY) {
                AppLog.info("mesh waiting for memory id=" + next.id + " avail_mb=" + available + " needed_mb=" + needed);
                queue.waitForMemory(next.id);
                changed();
            }
            handler.postDelayed(pump, MEMORY_RETRY_MS);
            return;
        }
        File folder = modelFolder();
        Bitmap photo = photos.get(next.id);
        if (folder == null || photo == null) {
            failed(next.id, folder == null ? "model not found" : "no picture");
            return;
        }
        boolean withAr = CameraService.arRunning();
        int grid = MeshSettings.gridFor(MeshSettings.grid(context), withAr);
        int threads = MeshSettings.threads(context);
        queue.start(next.id);
        WireBuild build = new WireBuild(next.id, withAr);
        current = build;
        AppLog.info("mesh start id=" + next.id + " grid=" + grid + " threads=" + threads + " avail_mb=" + available);
        changed();
        worker.execute(() -> {
            int width = photo.getWidth();
            int height = photo.getHeight();
            int[] pixels = new int[width * height];
            photo.getPixels(pixels, 0, width, 0, 0, width, height);
            byte[] input = TriposrInput.fromCutout(pixels, width, height);
            handler.post(() -> connect(build, input, grid, threads, folder));
        });
    }

    private void connect(WireBuild build, byte[] input, int grid, int threads, File folder) {
        if (build != current) {
            return;
        }
        if (input == null) {
            failed(build.id, "empty picture");
            return;
        }
        if (!MeshMemory.supported()) {
            failed(build.id, "needs Android 8.1 or later (shared memory)");
            return;
        }
        build.input = input;
        Intent intent = new Intent(context, MeshService.class);
        Connection link = new Connection(build, grid, threads, folder);
        try {
            context.startForegroundService(intent);
            if (!context.bindService(intent, link, Context.BIND_AUTO_CREATE)) {
                failed(build.id, "build process not started");
                return;
            }
        } catch (RuntimeException refused) {
            failed(build.id, "build process refused: " + refused.getClass().getSimpleName());
            return;
        }
        connection = link;
    }

    private final class Connection implements ServiceConnection {
        final WireBuild build;
        final int grid;
        final int threads;
        final File folder;
        Messenger service;

        Connection(WireBuild build, int grid, int threads, File folder) {
            this.build = build;
            this.grid = grid;
            this.threads = threads;
            this.folder = folder;
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (service != null || build != current) {
                return;
            }
            service = new Messenger(binder);
            byte[] input = build.input;
            build.input = null;
            SharedMemory picture = null;
            try {
                picture = MeshMemory.write("pcphone-mesh-picture", input.length, to -> MeshWire.putInput(to, input));
                Bundle order = new Bundle();
                order.putLong(MeshWire.ID, build.id);
                order.putInt(MeshWire.GRID, grid);
                order.putInt(MeshWire.THREADS, threads);
                order.putString(MeshWire.FOLDER, folder.getAbsolutePath());
                order.putLong(MeshWire.LOAD_MS, loadMs);
                order.putLong(MeshWire.ENCODE_MS, build.withAr ? encodeWithArMs : encodeMs);
                order.putParcelable(MeshWire.MEMORY, picture);
                order.putInt(MeshWire.BYTES, input.length);
                sendTo(service, MeshWire.BUILD, order);
            } catch (RemoteException notSent) {
                failed(build.id, sendFailure(notSent));
            } catch (ErrnoException | RuntimeException noMemory) {
                failed(build.id, "shared memory: " + noMemory.getClass().getSimpleName() + ": " + noMemory.getMessage());
            } finally {
                MeshMemory.close(picture);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (build == current && !build.done) {
                failed(build.id, "build process ended");
            }
        }
    }

    private void sendTo(Messenger service, int what, Bundle data) throws RemoteException {
        Message message = Message.obtain(null, what);
        message.setData(data);
        message.replyTo = inbox;
        service.send(message);
    }

    // "build process gone" only when the process died; any other refusal (a too large transaction) by its class.
    static String sendFailure(RemoteException problem) {
        return problem instanceof DeadObjectException ? "build process gone"
            : "mesh send failed: " + problem.getClass().getSimpleName() + ": " + problem.getMessage();
    }

    private boolean receive(Message message) {
        Bundle data = message.getData();
        SharedMemory memory = message.what == MeshWire.DONE ? MeshMemory.from(data) : null;
        try {
            take(message.what, data, memory);
        } finally {
            MeshMemory.close(memory);
        }
        return true;
    }

    // One message from the build process; memory (DONE's mesh) is closed by the caller.
    private void take(int what, Bundle data, SharedMemory memory) {
        WireBuild build = current;
        if (build == null || data.getLong(MeshWire.ID, -1) != build.id || build.done) {
            return;
        }
        if (what == MeshWire.PROGRESS) {
            MeshProgress.Stage stage = MeshProgress.Stage.named(data.getString(MeshWire.STAGE));
            int percent = data.getInt(MeshWire.PERCENT);
            progress(build.id, percent, stage);
        } else if (what == MeshWire.DONE) {
            Mesh mesh;
            try {
                if (memory == null) {
                    throw new IllegalStateException("no mesh");
                }
                mesh = MeshMemory.read(memory, MeshWire::takeMesh);
            } catch (ErrnoException | RuntimeException unreadable) {
                failed(build.id, "mesh not read: " + unreadable.getClass().getSimpleName() + ": " + unreadable.getMessage());
                return;
            }
            build.done = true;
            remember(build.withAr, data.getLong(MeshWire.LOAD_MS), data.getLong(MeshWire.ENCODE_MS));
            AppLog.info(String.format(Locale.ROOT, "mesh done id=%d s=%.1f verts=%d peak_mb=%d", build.id,
                data.getDouble(MeshWire.SECONDS), mesh.vertexCount(), data.getLong(MeshWire.PEAK_MB)));
            unbind();
            drawViews(build, mesh);
        } else if (what == MeshWire.FAILED) {
            AppLog.info("mesh build process peak_mb=" + data.getLong(MeshWire.PEAK_MB));
            failed(build.id, data.getString(MeshWire.WHY));
        }
    }

    private void progress(long id, int percent, MeshProgress.Stage stage) {
        MeshQueue.Entry entry = queue.get(id);
        int before = entry == null ? -1 : entry.percent;
        if (queue.progress(id, percent, stage)) {
            AppLog.info("mesh stage id=" + id + " name=" + stage.name().toLowerCase(Locale.ROOT) + " pct=" + percent);
        }
        if (entry != null && entry.percent != before) {
            changed();
        }
    }

    // The views all around, drawn on the worker; the photo stands for the ones near the front. The mesh is dropped.
    private void drawViews(WireBuild build, Mesh mesh) {
        Bitmap photo = photos.get(build.id);
        progress(build.id, MeshProgress.percent(MeshProgress.Stage.VIEWS, 0), MeshProgress.Stage.VIEWS);
        worker.execute(() -> {
            List<NpcFigure.View> views = new ArrayList<>();
            try {
                MeshRaster raster = new MeshRaster(mesh);
                int drawn = 0;
                int toDraw = MeshViews.drawnCount();
                for (int i = 0; i < MeshViews.COUNT; i++) {
                    double angle = MeshViews.angle(i);
                    if (MeshViews.showsPhoto(angle)) {
                        views.add(new NpcFigure.View(angle, photo));
                        continue;
                    }
                    MeshRaster.Picture picture = raster.draw(angle, MeshViews.HEIGHT_PX);
                    views.add(new NpcFigure.View(angle, Bitmap.createBitmap(picture.argb, picture.width, picture.height, Bitmap.Config.ARGB_8888)));
                    int percent = MeshProgress.percent(MeshProgress.Stage.VIEWS, (double) ++drawn / toDraw);
                    handler.post(() -> {
                        if (build == current) {
                            progress(build.id, percent, MeshProgress.Stage.VIEWS);
                        }
                    });
                }
            } catch (RuntimeException | OutOfMemoryError problem) {
                handler.post(() -> failed(build.id, "views not drawn: " + problem.getClass().getSimpleName()));
                return;
            }
            handler.post(() -> viewsDrawn(build, views));
        });
    }

    private void viewsDrawn(WireBuild build, List<NpcFigure.View> views) {
        if (build != current) {
            return;
        }
        current = null;
        if (queue.get(build.id) != null) {
            turned.put(build.id, new NpcFigure(build.id, views));
            queue.ready(build.id);
            publish();
            AppLog.info("mesh 360 id=" + build.id + " views=" + views.size());
        }
        changed();
        handler.postDelayed(pump, NEXT_BUILD_DELAY_MS);
    }

    private void failed(long id, String why) {
        AppLog.info("mesh failed id=" + id + " why=" + why);
        queue.failed(id, why);
        if (current != null && current.id == id) {
            current.done = true;
            current = null;
            unbind();
        }
        changed();
        handler.postDelayed(pump, NEXT_BUILD_DELAY_MS);
    }

    private void stopBuild() {
        Connection link = connection;
        if (link != null && link.service != null) {
            try {
                sendTo(link.service, MeshWire.CANCEL, new Bundle());
            } catch (RemoteException notSent) {
                AppLog.info("mesh cancel not sent: " + sendFailure(notSent));
            }
        }
        if (current != null) {
            current.done = true;
        }
        current = null;
        unbind();
    }

    private void unbind() {
        Connection link = connection;
        connection = null;
        if (link == null) {
            return;
        }
        try {
            context.unbindService(link);
        } catch (IllegalArgumentException notBound) {
            AppLog.info("mesh unbind: " + notBound.getMessage());
        }
    }

    private void remember(boolean withAr, long load, long encode) {
        if (load > 0) {
            loadMs = load;
        }
        if (encode > 0) {
            if (withAr) {
                encodeWithArMs = encode;
            } else {
                encodeMs = encode;
            }
        }
    }

    private void publish() {
        turnedNow = Collections.unmodifiableMap(new HashMap<>(turned));
        if (turned.isEmpty() && !view3d) {
            view3d = true;
        }
    }

    private void changed() {
        readyNow = turned.size();
        waitingNow = queue.waitingCount();
        MeshQueue.Entry building = queue.building();
        buildingNow = building == null ? "" : building.id + "/" + building.percent;
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    private long availableMb() {
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(memory);
        return memory.availMem / (1024 * 1024);
    }
}
