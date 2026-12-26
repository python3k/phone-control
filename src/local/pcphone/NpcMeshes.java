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
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// TripoSR builds for TriposrBuilder (pcphone config figure-builder triposr): buildNow queues a cut-out and waits; one
// build runs at a time in the build process (MeshService), only when the system has enough free memory; the finished
// mesh comes back once, its views all around are drawn here (MeshRaster) and the figure goes to the waiting builder,
// which hands it to the stage; nothing of it stays here. The build's plan (MeshPlan) may keep the mesh with the figure
// for the live drawing, and may leave the views until the figure needs them (only the front is drawn then). A
// figure's X, the eraser and the camera closing stop its build (keepOnly, or the builder's cancel). Nothing goes to
// disk. Main thread only, except buildNow() and the status getters.
final class NpcMeshes {

    static final NpcMeshes shared = new NpcMeshes();
    private static final long PROGRESS_POLL_MS = 250;
    private static final long MEMORY_RETRY_MS = 3000;
    private static final long NEXT_BUILD_DELAY_MS = 1500;
    private static final long DEFAULT_LOAD_MS = 3000;
    private static final long DEFAULT_ENCODE_MS = 20000;
    private static final long DEFAULT_ENCODE_WITH_AR_MS = 60000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MeshQueue queue = new MeshQueue();
    private final Map<Long, Bitmap> photos = new HashMap<>();
    private final Map<Long, MeshPlan> plans = new HashMap<>();
    private final Map<Long, NpcFigure> turned = new HashMap<>();
    private volatile Map<Long, NpcFigure> turnedNow = Collections.emptyMap();
    private final Map<Long, CountDownLatch> waiters = new HashMap<>();
    private final Map<Long, String> failures = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final Messenger inbox = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private final Runnable pump = this::pump;
    private Context context;
    private Connection connection;
    private WireBuild current;
    private volatile int waitingNow;
    private volatile String buildingNow = "";
    private volatile long buildingIdNow = -1;
    private volatile int buildingPercentNow;
    private long loadMs = DEFAULT_LOAD_MS;
    private long encodeMs = DEFAULT_ENCODE_MS;
    private long encodeWithArMs = DEFAULT_ENCODE_WITH_AR_MS;

    private static final class WireBuild {
        final long id;
        final boolean withAr;
        final MeshPlan plan;
        byte[] input;
        boolean done;

        WireBuild(long id, boolean withAr, MeshPlan plan) {
            this.id = id;
            this.withAr = withAr;
            this.plan = plan;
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

    // The folder the model is read from, else null (the build then fails with missingText()).
    File modelFolder() {
        return context == null ? null : MeshSettings.modelFolder(context);
    }

    String missingText() {
        return context == null ? "" : MeshSettings.missingText(context);
    }

    // On the builder's worker: queues the cut-out, waits for its views and returns the figure; throws when the build
    // failed or the builder was cancelled (the build is then stopped). The figure is not kept here.
    NpcFigure buildNow(long id, Bitmap photo, FigureBuilder.Progress progress, MeshPlan plan) throws IOException, InterruptedException {
        if (modelFolder() == null) {
            throw new IOException(missingText());
        }
        CountDownLatch finished = new CountDownLatch(1);
        handler.post(() -> {
            waiters.put(id, finished);
            if (!request(id, photo, plan)) {
                failures.put(id, "not queued");
                finished.countDown();
            }
        });
        try {
            while (!finished.await(PROGRESS_POLL_MS, TimeUnit.MILLISECONDS)) {
                if (progress.cancelled()) {
                    throw new InterruptedIOException("cancelled");
                }
                progress.at(buildingIdNow == id ? buildingPercentNow : 0, 100);
            }
            NpcFigure built = turnedNow.get(id);
            if (built == null) {
                String why = failures.get(id);
                throw new IOException(why == null ? "3D build stopped" : why);
            }
            return built;
        } finally {
            handler.post(() -> forget(id));
        }
    }

    // The build's figure went to its builder, or the builder gave up: its queue place, views and waiter go.
    private void forget(long id) {
        waiters.remove(id);
        failures.remove(id);
        boolean running = queue.remove(id);
        photos.remove(id);
        plans.remove(id);
        turned.remove(id);
        if (running) {
            AppLog.info("mesh cancelled id=" + id + " (builder stopped)");
            stopBuild();
            handler.postDelayed(pump, NEXT_BUILD_DELAY_MS);
        }
        publish();
        changed();
    }

    private void finish(long id) {
        CountDownLatch waiter = waiters.remove(id);
        if (waiter != null) {
            waiter.countDown();
        }
    }

    // A new or failed figure is queued; a queued, building or finished one stays as it is. True when it was queued.
    private boolean request(long id, Bitmap photo, MeshPlan plan) {
        if (context == null || photo == null || !queue.request(id)) {
            return false;
        }
        photos.put(id, photo);
        plans.put(id, plan);
        AppLog.info("mesh queued id=" + id);
        changed();
        pump();
        return true;
    }

    // The figures still there; every other figure's build, views and queue place go.
    void keepOnly(Collection<Long> ids) {
        Long stopped = queue.keepOnly(ids);
        boolean any = photos.keySet().retainAll(ids) | turned.keySet().retainAll(ids);
        plans.keySet().retainAll(ids);
        for (Long waiting : new ArrayList<>(waiters.keySet())) {
            if (!ids.contains(waiting)) {
                failures.put(waiting, "figure removed");
                finish(waiting);
            }
        }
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
        MeshPlan plan = plans.get(next.id);
        WireBuild build = new WireBuild(next.id, withAr, plan == null ? MeshPlan.PICTURES_ONLY : plan);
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

    // The views all around, drawn on the worker; the photo stands for the ones near the front. The mesh is dropped,
    // unless the plan keeps it for the live drawing; with the views later only the front view is drawn now, from the mesh,
    // for the figure's contact with the floor (FigureMesh.ground), and the rest when the figure needs them.
    private void drawViews(WireBuild build, Mesh mesh) {
        Bitmap photo = photos.get(build.id);
        progress(build.id, MeshProgress.percent(MeshProgress.Stage.VIEWS, 0), MeshProgress.Stage.VIEWS);
        worker.execute(() -> {
            NpcFigure figure;
            try {
                MeshRaster raster = new MeshRaster(mesh);
                FigureMesh live = null;
                if (build.plan.keepMesh) {
                    MeshRaster.Picture front = raster.draw(0, MeshViews.HEIGHT_PX);
                    live = FigureMesh.of(mesh, true, Bitmap.createBitmap(front.argb, front.width, front.height, Bitmap.Config.ARGB_8888));
                    if (live != null) {
                        live.prepare();
                    }
                }
                if (live != null && build.plan.viewsLater) {
                    FigureMesh kept = live;
                    AppLog.info("npc mesh views skipped id=" + build.id + " views=" + MeshViews.drawnCount() + " triangles=" + live.triangleCount());
                    figure = new NpcFigure(build.id, java.util.Collections.singletonList(new NpcFigure.View(0, photo)), live,
                        () -> aroundViews(new MeshRaster(kept.mesh, true), photo, null), MeshViews.COUNT);
                } else {
                    figure = new NpcFigure(build.id, aroundViews(raster, photo, build), live);
                }
            } catch (RuntimeException | OutOfMemoryError problem) {
                handler.post(() -> failed(build.id, "views not drawn: " + problem.getClass().getSimpleName()));
                return;
            }
            NpcFigure made = figure;
            handler.post(() -> viewsDrawn(build, made));
        });
    }

    // MeshViews' views all around, the photo near the front; with a build, its progress follows each view drawn.
    private List<NpcFigure.View> aroundViews(MeshRaster raster, Bitmap photo, WireBuild build) {
        List<NpcFigure.View> views = new ArrayList<>();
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
            if (build == null) {
                continue;
            }
            int percent = MeshProgress.percent(MeshProgress.Stage.VIEWS, (double) ++drawn / toDraw);
            handler.post(() -> {
                if (build == current) {
                    progress(build.id, percent, MeshProgress.Stage.VIEWS);
                }
            });
        }
        return views;
    }

    private void viewsDrawn(WireBuild build, NpcFigure figure) {
        if (build != current) {
            return;
        }
        current = null;
        if (queue.get(build.id) != null) {
            turned.put(build.id, figure);
            queue.ready(build.id);
            publish();
            AppLog.info("mesh 360 id=" + build.id + " views=" + figure.views().size() + " plan=" + build.plan.describe());
        }
        finish(build.id);
        changed();
        handler.postDelayed(pump, NEXT_BUILD_DELAY_MS);
    }

    private void failed(long id, String why) {
        AppLog.info("mesh failed id=" + id + " why=" + why);
        queue.failed(id, why);
        failures.put(id, why == null ? "failed" : why);
        finish(id);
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
    }

    private void changed() {
        waitingNow = queue.waitingCount();
        MeshQueue.Entry building = queue.building();
        buildingNow = building == null ? "" : building.id + "/" + building.percent;
        buildingIdNow = building == null ? -1 : building.id;
        buildingPercentNow = building == null ? 0 : building.percent;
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
