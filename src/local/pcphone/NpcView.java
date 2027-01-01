package local.pcphone;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewConfiguration;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

// The full-screen view of a rigged chat 3D file (a GLB with a skin or animations), drawn live on the graphics chip
// with OpenGL ES 3 (NpcGlRenderer) and animated by NpcPlayer: it starts with the file's idle animation, or without one
// stands still (NpcAnimator.startIndex); a single tap goes on to the next in the ring (the file's animations, the
// built-in test motion NpcTestMotion, the rest pose), crossfading over FADE_SECONDS. The gestures are ModelViewer's
// (ModelTurn: drag turns and tilts, pinch zooms at the pinch point, two fingers pan and bank; a double tap is NpcControls' reset), carried to the GL thread as the view matrix
// (NpcFrame), so they keep working while it plays. It draws continuously while something moves and on demand otherwise.
// The caption shows the frame rate; the app log gets a line every LOG_EVERY_MS. When the chip, the program or an upload
// fails, fallback runs on the main thread and the viewer shows the processor's pictures instead.
final class NpcView extends GLSurfaceView implements NpcTarget {

    static final double FADE_SECONDS = 0.5;
    static final long LOG_EVERY_MS = 5000;
    private static final int EGL_OPENGL_ES3_BIT = 0x40;

    // OpenGL ES 3 is there (the device says so).
    static boolean supported(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return manager != null && manager.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
    }

    // The stored chat 3D file is a GLB with a skin or animations (only its JSON is read).
    static boolean rigged(Context context, String hash) {
        try {
            return GlbReader.moves(ChatModelFiles.file(context, hash));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private final String hash;
    private final String label;
    private final TextView caption;
    private final Runnable fallback;
    private final ModelTurn turn = new ModelTurn();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ScaleGestureDetector pinch;
    private final GestureDetector taps;
    private final int slop;
    private volatile NpcFrame.ModelTurnState state = NpcFrame.ModelTurnState.of(turn);
    private volatile Loaded loaded;
    private volatile String fps = "";
    private volatile String playing = "";
    private volatile boolean failed;
    private volatile boolean closed;
    // The pose of the figure whose page the system closed under it, put back when that figure opens next. Main thread
    // writes, the loading thread takes.
    private static final java.util.concurrent.atomic.AtomicReference<KeptPose> KEPT = new java.util.concurrent.atomic.AtomicReference<>();

    private static final class KeptPose {
        final String hash;
        final Object pose;

        KeptPose(String hash, Object pose) {
            this.hash = hash;
            this.pose = pose;
        }
    }
    // For the user's controls (NpcControls): the newest frame drawn, and who to tell on the main thread.
    volatile NpcScreen screenNow;
    volatile Runnable frameListener;
    private final java.util.concurrent.atomic.AtomicBoolean framePosted = new java.util.concurrent.atomic.AtomicBoolean();
    private float lastX;
    private float lastY;
    private boolean moved;
    private boolean pinched;
    private boolean anchorTwist;

    // What the worker read: the NPC (NpcActor: model, packing, framing, motions, animator) and the first decoded pictures.
    private static final class Loaded {
        final NpcActor actor;
        final GlbModel model;
        final NpcGlMesh mesh;
        final NpcPlayer player;
        final NpcAnimator animator;
        final List<NpcMotion> motions;
        final NpcFrame.Fit fit;
        final Bitmap[] pictures;
        int next;

        Loaded(NpcActor actor, Bitmap[] pictures) {
            this.actor = actor;
            this.model = actor.model;
            this.mesh = actor.mesh;
            this.animator = actor.animator;
            this.player = animator.player;
            this.motions = actor.motions;
            this.fit = actor.fit;
            this.pictures = pictures;
        }
    }

    NpcView(Context context, String hash, String label, TextView caption, Runnable fallback) {
        super(context);
        this.hash = hash;
        this.label = label;
        this.caption = caption;
        this.fallback = fallback;
        this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setEGLContextClientVersion(3);
        setEGLConfigChooser(new Chooser());
        setRenderer(new Frames());
        setRenderMode(RENDERMODE_CONTINUOUSLY);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float x = detector.getFocusX();
                float y = detector.getFocusY();
                turn.zoomAt(detector.getScaleFactor(), x, y, getWidth() / 2f, getHeight() / 2f);
                changed();
                return true;
            }
        });
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            // A double tap is the controls' reset (NpcControls.reset), not a zoom: the pinch zooms.
            @Override
            public boolean onDoubleTap(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent event) {
                Loaded now = loaded;
                if (now != null) {
                    now.animator.submit(NpcView.this::nextMotion);
                }
                wake();
                return true;
            }
        });
        Context app = context.getApplicationContext();
        worker.execute(() -> load(app, hash));
        describe();
    }

    private void load(Context app, String hash) {
        try {
            long started = SystemClock.elapsedRealtime();
            File file = ChatModelFiles.file(app, hash);
            MeshFiles.Result read;
            try (InputStream stream = new BufferedInputStream(new FileInputStream(file), 1 << 16)) {
                read = MeshFiles.read(stream, "model.glb", file.length(), null);
            }
            GlbModel model = read.glb;
            if (model == null || model.rig == null) {
                fail("not a rigged GLB");
                return;
            }
            NpcActor actor = NpcActor.load(app, model, hash);
            NpcAnimator animator = actor.animator;
            List<NpcMotion> motions = actor.motions;
            NpcBody body = animator.body();
            AppLog.info("npc body capsules=" + (body == null ? 0 : body.capsules.size()) + " pairs=" + (body == null ? 0 : body.pairs.size()) + " fit_ms=" + actor.bodyFitMs);
            Bitmap[] pictures = new Bitmap[model.images.size()];
            int maxPx = Math.min(FigureTextureSettings.maxPx, 4096);
            for (int i = 0; i < pictures.length; i++) {
                pictures[i] = FigureTextures.decode(model.images.get(i).bytes, maxPx, false);
            }
            AppLog.info(String.format(Locale.ROOT, "npc gpu loaded vertices=%d triangles=%d nodes=%d palette=%d joints=%d morphs=%d clips=%d buffers_mb=%.1f load_ms=%d",
                model.mesh.vertexCount(), model.mesh.triangleCount(), model.rig.nodeCount(), model.rig.paletteSize(), model.rig.jointCount,
                model.rig.morphs.size(), model.rig.clips.size(), actor.mesh.bytes() / 1048576.0, SystemClock.elapsedRealtime() - started));
            int start = NpcAnimator.startIndex(motions);
            playing = start < 0 ? NpcMotion.REST.name() : motions.get(start).name();
            KeptPose kept = KEPT.getAndSet(null);
            if (kept != null && kept.hash.equals(hash)) {
                animator.resumePose(kept.pose);
                AppLog.info("npc pose put back after the page had closed");
            }
            Loaded ready = new Loaded(actor, pictures);
            ready.next = Math.max(0, start);
            loaded = ready;
            if (closed) {
                loaded = null;
                return;
            }
            NpcAnimCommand.opened(this, hash, label, animator);
            main.post(() -> {
                keepInView();
                describe();
            });
            requestRender();
        } catch (Exception | OutOfMemoryError e) {
            fail("file not read: " + e.getMessage());
        }
    }

    private void fail(String why) {
        if (failed) {
            return;
        }
        failed = true;
        AppLog.info("npc gpu view unavailable: " + why + "; the processor's pictures are shown");
        main.post(fallback);
    }

    // On the GL thread: the next motion in the list, crossfaded.
    private void nextMotion() {
        Loaded now = loaded;
        if (now == null) {
            return;
        }
        now.next = (now.next + 1) % now.motions.size();
        now.player.play(now.motions.get(now.next), true, 1, FADE_SECONDS);
    }

    // The open NPC's animator, null while it loads.
    @Override
    public NpcAnimator animator() {
        Loaded now = loaded;
        return now == null ? null : now.animator;
    }

    // Draws continuously again (a command came in, or something started to move).
    private final Runnable blinkWake = this::wake;

    // Back to the first view (NpcControls.reset in Camera mode): upright, from the front, level, fitted, centred.
    void resetView() {
        turn.reset();
        changed();
    }

    @Override
    public void wake() {
        setRenderMode(RENDERMODE_CONTINUOUSLY);
        requestRender();
    }

    // As an npc command target (NpcTarget): the full-screen viewer, its chat 3D file's SHA-256; Undo, Redo and Reset
    // always act on the pose here.
    @Override
    public String view() {
        return VIEWER;
    }

    @Override
    public String model() {
        return hash;
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public boolean posesOwnEdits() {
        return true;
    }

    // The figure frame (+x its left, +y up, +z its front, 1 = its height, origin between the feet) to glTF: the fitted
    // frame mirrored in x and z (MeshFit turns the front to -z), through the inverse of the fit.
    static float[] figureToGlb(float[] fit) {
        float[] flip = GlbReader.identity();
        flip[0] = -1;
        flip[10] = -1;
        return GlbRig.multiplyNew(GlbRig.invert(fit, 0), flip);
    }

    // The direction towards the viewer, in glTF: NpcFrame's depth axis through the inverse of the fit, unit length.
    static double[] cameraGlb(float[] fit, NpcFrame.ModelTurnState view) {
        double turn = Math.toRadians(-view.azimuth);
        double e = Math.toRadians(view.elevation);
        double[] d = {Math.cos(e) * Math.sin(turn), Math.sin(e), -Math.cos(e) * Math.cos(turn)};
        float[] inverse = GlbRig.invert(fit, 0);
        double[] g = {inverse[0] * d[0] + inverse[4] * d[1] + inverse[8] * d[2], inverse[1] * d[0] + inverse[5] * d[1] + inverse[9] * d[2],
            inverse[2] * d[0] + inverse[6] * d[1] + inverse[10] * d[2]};
        double[] u = NpcTestMotion.unit(g);
        return u == null ? new double[] {0, 0, 1} : u;
    }

    boolean closed() {
        return closed;
    }

    // keepPose: the page went away under the view (not the user's close), so the pose waits for the next opening.
    void close(boolean keepPose) {
        Loaded last = loaded;
        close();
        Object pose = keepPose && last != null ? last.animator.keptPose() : null;
        KEPT.set(pose == null ? null : new KeptPose(hash, pose));
        // The model and its pictures go now, whoever still holds this view.
        loaded = null;
    }

    void close() {
        closed = true;
        NpcAnimCommand.closed(this);
        worker.shutdownNow();
        queueEvent(() -> {
            Frames frames = renderer;
            if (frames != null) {
                frames.release();
            }
        });
        onPause();
    }

    private Frames renderer;

    @Override
    public void setRenderer(Renderer renderer) {
        super.setRenderer(renderer);
        this.renderer = (Frames) renderer;
    }

    private final class Frames implements Renderer {
        private NpcGlRenderer gl;
        private boolean uploaded;
        private int width;
        private int height;
        private long last;
        private long windowStart;
        private int frames;
        private double busyMs;
        private double longestMs;
        private long lastLog;
        private double gpuWaitMs;

        @Override
        public void onSurfaceCreated(GL10 unused, EGLConfig config) {
            gl = new NpcGlRenderer();
            uploaded = false;
            AppLog.info("npc gpu context " + NpcGlRenderer.limits());
        }

        @Override
        public void onSurfaceChanged(GL10 unused, int w, int h) {
            width = w;
            height = h;
            GLES20.glViewport(0, 0, w, h);
        }

        @Override
        public void onDrawFrame(GL10 unused) {
            long now = SystemClock.elapsedRealtimeNanos();
            GLES20.glClearColor(0, 0, 0, 1);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            Loaded model = loaded;
            if (model == null || failed || width == 0) {
                last = now;
                return;
            }
            if (!uploaded) {
                try {
                    long started = SystemClock.elapsedRealtime();
                    gl.upload(model.mesh, model.model.rig.paletteSize(), model.model, pictures(model));
                    uploaded = true;
                    AppLog.info(String.format(Locale.ROOT, "npc gpu upload_ms=%d buffers_mb=%.1f textures_mb=%.1f",
                        SystemClock.elapsedRealtime() - started, gl.bufferBytes / 1048576.0, gl.textureBytes / 1048576.0));
                } catch (RuntimeException | OutOfMemoryError e) {
                    fail(e.getMessage());
                    return;
                }
                last = now;
                windowStart = now;
            }
            double seconds = last == 0 ? 0 : Math.min(0.1, (now - last) / 1e9);
            if (frames > 0) {
                longestMs = Math.max(longestMs, (now - last) / 1e6);
            }
            last = now;
            NpcPlayer player = model.player;
            NpcFrame.ModelTurnState view = state;
            model.animator.view(figureToGlb(model.fit.matrix), cameraGlb(model.fit.matrix, view));
            model.animator.step(seconds);
            float[] mvp = GlbRig.multiplyNew(NpcFrame.view(model.fit.reach, view, width, height), model.fit.matrix);
            float[] lightTurn = NpcFrame.lightTurn(view);
            float[] fitTurn = {
                model.fit.matrix[0], model.fit.matrix[1], model.fit.matrix[2],
                model.fit.matrix[4], model.fit.matrix[5], model.fit.matrix[6],
                model.fit.matrix[8], model.fit.matrix[9], model.fit.matrix[10]
            };
            gl.draw(player.palette(), player.morphWeights(), mvp, times3(lightTurn, fitTurn), !model.model.unlit());
            Runnable listener = frameListener;
            if (listener != null) {
                GlbRig rig = model.model.rig;
                screenNow = new NpcScreen(mvp, width, height, rig.worlds(model.animator.shown(), new float[rig.nodeCount() * 16]));
                if (framePosted.compareAndSet(false, true)) {
                    main.post(() -> {
                        framePosted.set(false);
                        listener.run();
                    });
                }
            }
            frames++;
            busyMs += (SystemClock.elapsedRealtimeNanos() - now) / 1e6;
            if (now - windowStart >= 1_000_000_000L) {
                long finishStart = SystemClock.elapsedRealtimeNanos();
                GLES20.glFinish();
                gpuWaitMs = (SystemClock.elapsedRealtimeNanos() - finishStart) / 1e6;
                double rate = frames * 1e9 / (now - windowStart);
                String text = String.format(Locale.ROOT, "%.0f fps", rate);
                fps = text;
                model.animator.fps(text);
                playing = player.playing();
                long nowMs = SystemClock.elapsedRealtime();
                if (nowMs - lastLog >= LOG_EVERY_MS) {
                    lastLog = nowMs;
                    AppLog.info(String.format(Locale.ROOT, "npc gpu fps=%.1f cpu_ms=%.2f longest_frame_ms=%.1f gpu_wait_ms=%.1f size=%dx%d motion=%s",
                        rate, busyMs / frames, longestMs, gpuWaitMs, width, height, player.playing()));
                }
                frames = 0;
                busyMs = 0;
                longestMs = 0;
                windowStart = now;
                main.post(NpcView.this::describe);
            }
            if (!model.animator.moving()) {
                setRenderMode(RENDERMODE_WHEN_DIRTY);
                // Still, but a blink is due: draw again then.
                double blinkIn = model.animator.secondsToBlink();
                removeCallbacks(blinkWake);
                if (blinkIn >= 0) {
                    postDelayed(blinkWake, (long) (blinkIn * 1000) + 10);
                }
            }
        }

        private NpcGlRenderer.Pictures pictures(Loaded model) {
            return new NpcGlRenderer.Pictures() {
                @Override
                public Bitmap take(int image) {
                    Bitmap ready = model.pictures[image];
                    if (ready != null && !ready.isRecycled()) {
                        model.pictures[image] = null;
                        return ready;
                    }
                    return FigureTextures.decode(model.model.images.get(image).bytes, Math.min(FigureTextureSettings.maxPx, 4096), false);
                }

                @Override
                public int count() {
                    return model.model.images.size();
                }

                @Override
                public int[] wrap(int image) {
                    for (GlbModel.Material material : model.model.materials) {
                        if (material.image == image) {
                            return new int[] {material.wrapS, material.wrapT};
                        }
                    }
                    return new int[] {GlbModel.WRAP_REPEAT, GlbModel.WRAP_REPEAT};
                }
            };
        }

        void release() {
            if (gl != null && uploaded) {
                gl.release();
            }
            uploaded = false;
        }
    }

    // a * b for column-major 3x3 matrices.
    static float[] times3(float[] a, float[] b) {
        float[] m = new float[9];
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                m[column * 3 + row] = a[row] * b[column * 3] + a[3 + row] * b[column * 3 + 1] + a[6 + row] * b[column * 3 + 2];
            }
        }
        return m;
    }

    // A multisampled (4x when the chip offers it) OpenGL ES 3 configuration with a depth buffer.
    private static final class Chooser implements EGLConfigChooser {
        @Override
        public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
            for (int samples : new int[] {4, 0}) {
                int[] attributes = {
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
                    EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                    EGL10.EGL_SAMPLE_BUFFERS, samples > 0 ? 1 : 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE
                };
                EGLConfig[] configs = new EGLConfig[1];
                int[] count = new int[1];
                if (egl.eglChooseConfig(display, attributes, configs, 1, count) && count[0] > 0) {
                    AppLog.info("npc gpu config samples=" + samples);
                    return configs[0];
                }
            }
            throw new IllegalArgumentException("no OpenGL ES 3 configuration with a depth buffer");
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        pinch.onTouchEvent(event);
        if (!pinch.isInProgress()) {
            taps.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                turn.grip();
                lastX = event.getX();
                lastY = event.getY();
                moved = false;
                pinched = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                pinched = true;
                anchorTwist = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() > 1) {
                    twist(event);
                    return true;
                }
                if (pinched) {
                    return true;
                }
                float dx = event.getX() - lastX;
                float dy = event.getY() - lastY;
                if (!moved && Math.hypot(dx, dy) < slop) {
                    return true;
                }
                moved = true;
                turn.drag(dx, dy, getWidth(), getHeight());
                lastX = event.getX();
                lastY = event.getY();
                changed();
                return true;
            default:
                return true;
        }
    }

    private void twist(MotionEvent event) {
        double angle = ModelTurn.pointerAngle(event.getX(0), event.getY(0), event.getX(1), event.getY(1));
        float x = (event.getX(0) + event.getX(1)) / 2f;
        float y = (event.getY(0) + event.getY(1)) / 2f;
        if (anchorTwist) {
            anchorTwist = false;
            turn.twistFrom(angle);
            turn.panFrom(x, y);
        } else {
            turn.twistTo(angle, x, y, getWidth() / 2f, getHeight() / 2f);
            turn.panTo(x, y);
            changed();
        }
    }

    // The view moved: keep the figure on screen, hand the new state to the GL thread and draw.
    private void changed() {
        keepInView();
        describe();
        requestRender();
    }

    private void keepInView() {
        Loaded now = loaded;
        if (now != null && getWidth() > 0 && getHeight() > 0) {
            float[] shown = NpcFrame.shownSize(now.fit.reach, turn.elevation, getWidth(), getHeight(), turn.zoom);
            turn.keepInView(shown[0], shown[1], getWidth(), getHeight());
        }
        state = NpcFrame.ModelTurnState.of(turn);
    }

    private void describe() {
        String where = String.format(Locale.ROOT, "%.0f\u00b0, %+.0f\u00b0 up", turn.azimuth, turn.elevation);
        long bank = Math.round(turn.signedRoll());
        if (bank != 0) {
            where += String.format(Locale.ROOT, ", %+d\u00b0 bank", bank);
        }
        String text = label.isEmpty() ? where : label + "   " + where;
        if (loaded == null) {
            text += "   loading\u2026";
        } else {
            text += "   " + playing + (fps.isEmpty() ? "" : "   " + fps);
        }
        caption.setText(text);
    }
}
