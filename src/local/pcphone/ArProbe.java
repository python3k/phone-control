package local.pcphone;

import android.content.Context;
import android.media.Image;
import android.os.Debug;
import android.os.SystemClock;
import android.view.Surface;

import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Camera;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// Debug-only ARCore feasibility probe: started only by "pcphone arprobe start", hosted by CameraService.
final class ArProbe implements Runnable {

    static final String SESSION_KIND = "plain Session with setCameraTextureName";
    static final long AUTO_STOP_MS = 10 * 60 * 1000;
    private static final long LOG_EVERY_MS = 1000;
    private static final long STOP_WAIT_MS = 3000;
    private static final long AVAILABILITY_WAIT_MS = 3000;
    private static final long AVAILABILITY_POLL_MS = 200;
    private static final long IDLE_SLEEP_MS = 4;
    private static final int DISPLAY_WIDTH = 480;
    private static final int DISPLAY_HEIGHT = 640;
    private static final float BYTES_PER_MB = 1024f * 1024f;

    private static ArProbe current;
    private static volatile ArProbeReading latest = ArProbeReading.never();

    private final Context context;
    private final Runnable onEnded;
    private final Thread thread;
    private final long startedAt = SystemClock.elapsedRealtime();
    private volatile boolean wanted = true;
    private volatile String stopReason = "stopped";
    private long firstTrackingMs = ArProbeReading.NOT_YET;
    private String depthMode = "off";
    private String depthProblemLogged = "";

    private ArProbe(Context context, Runnable onEnded) {
        this.context = context;
        this.onEnded = onEnded;
        this.thread = new Thread(this, "arprobe");
    }

    static synchronized boolean start(Context context, Runnable onEnded) {
        if (current != null && current.thread.isAlive()) {
            return false;
        }
        latest = ArProbeReading.starting();
        current = new ArProbe(context, onEnded);
        AppLog.info("arprobe starting: " + SESSION_KIND + ", auto-stop after " + AUTO_STOP_MS / 60000 + " minutes");
        current.thread.start();
        return true;
    }

    static boolean running() {
        ArProbe probe;
        synchronized (ArProbe.class) {
            probe = current;
        }
        return probe != null && probe.thread.isAlive();
    }

    static void stopAndWait(String reason) {
        ArProbe probe;
        synchronized (ArProbe.class) {
            probe = current;
        }
        if (probe == null || !probe.thread.isAlive()) {
            return;
        }
        probe.stopReason = reason;
        probe.wanted = false;
        if (Thread.currentThread() == probe.thread) {
            return;
        }
        try {
            probe.thread.join(STOP_WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (probe.thread.isAlive()) {
            AppLog.info("arprobe still closing after " + STOP_WAIT_MS + " ms");
        }
    }

    static void refused(String reason) {
        AppLog.info("arprobe refused: " + reason);
        latest = ArProbeReading.never().failed(reason).endedBecause("refused");
    }

    static ArProbeReading latest() {
        return latest;
    }

    @Override
    public void run() {
        OffscreenGl gl = null;
        Session session = null;
        try {
            ArCoreApk.Availability availability = availability();
            AppLog.info("arprobe ARCore availability " + availability);
            if (availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
                fail("ARCore is not ready (" + availability + "); a service cannot ask to install it");
                return;
            }
            gl = OffscreenGl.create();
            int texture = gl.externalTexture();
            session = new Session(context);
            Config config = new Config(session);
            config.setFocusMode(Config.FocusMode.AUTO);
            config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
            if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
                depthMode = "AUTOMATIC";
            }
            session.configure(config);
            session.setCameraTextureName(texture);
            session.setDisplayGeometry(Surface.ROTATION_0, DISPLAY_WIDTH, DISPLAY_HEIGHT);
            AppLog.info("arprobe session configured: GLES " + gl.version() + ", depth " + depthMode + ", focus AUTO, update LATEST_CAMERA_IMAGE");
            session.resume();
            AppLog.info("arprobe session resumed after " + (SystemClock.elapsedRealtime() - startedAt) + " ms");
            loop(session);
        } catch (Throwable problem) {
            fail(problem.getClass().getSimpleName() + ": " + problem.getMessage());
        } finally {
            close(session, gl);
            latest = latest.endedBecause(stopReason);
            AppLog.info("arprobe ended: " + stopReason);
            try {
                onEnded.run();
            } catch (RuntimeException problem) {
                AppLog.info("arprobe end callback failed: " + problem);
            }
        }
    }

    private ArCoreApk.Availability availability() throws InterruptedException {
        ArCoreApk.Availability availability = ArCoreApk.getInstance().checkAvailability(context);
        long giveUpAt = SystemClock.elapsedRealtime() + AVAILABILITY_WAIT_MS;
        while (availability.isTransient() && SystemClock.elapsedRealtime() < giveUpAt) {
            Thread.sleep(AVAILABILITY_POLL_MS);
            availability = ArCoreApk.getInstance().checkAvailability(context);
        }
        return availability;
    }

    private void loop(Session session) throws Exception {
        long lastTimestamp = 0;
        int frames = 0;
        long windowStart = SystemClock.elapsedRealtime();
        long nextLogAt = windowStart + LOG_EVERY_MS;
        while (wanted) {
            long now = SystemClock.elapsedRealtime();
            if (now - startedAt >= AUTO_STOP_MS) {
                stopReason = "auto-stop after " + AUTO_STOP_MS / 60000 + " minutes";
                return;
            }
            Frame frame = session.update();
            boolean fresh = frame.getTimestamp() != lastTimestamp;
            Camera camera = frame.getCamera();
            if (fresh) {
                lastTimestamp = frame.getTimestamp();
                frames++;
                if (firstTrackingMs == ArProbeReading.NOT_YET && camera.getTrackingState() == TrackingState.TRACKING) {
                    firstTrackingMs = now - startedAt;
                    AppLog.info("arprobe first TRACKING after " + firstTrackingMs + " ms");
                }
            }
            if (now >= nextLogAt) {
                latest = reading(frame, camera, frames * 1000f / Math.max(1, now - windowStart), now);
                AppLog.info(latest.logLine());
                frames = 0;
                windowStart = now;
                nextLogAt = now + LOG_EVERY_MS;
            }
            if (!fresh) {
                Thread.sleep(IDLE_SLEEP_MS);
            }
        }
    }

    private ArProbeReading reading(Frame frame, Camera camera, float fps, long now) {
        TrackingState state = camera.getTrackingState();
        float[] position = null;
        float yaw = 0;
        float pitch = 0;
        if (state == TrackingState.TRACKING) {
            Pose pose = camera.getPose();
            position = pose.getTranslation();
            float[] back = pose.getZAxis();
            yaw = (float) Math.toDegrees(Math.atan2(-back[0], back[2]));
            pitch = (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, -back[1]))));
        }
        String depthState = depthMode.equals("off") ? "off" : "not yet";
        int centreMm = 0;
        if (!depthMode.equals("off") && state == TrackingState.TRACKING) {
            try (Image depth = frame.acquireDepthImage16Bits()) {
                centreMm = centreMillimetres(depth);
                depthState = "yes";
            } catch (NotYetAvailableException e) {
                depthState = "not yet";
            } catch (RuntimeException e) {
                depthState = e.getClass().getSimpleName();
                if (!depthProblemLogged.equals(depthState)) {
                    depthProblemLogged = depthState;
                    AppLog.info("arprobe depth image failed: " + e);
                }
            }
        }
        return new ArProbeReading(true, state.name(), camera.getTrackingFailureReason().name(), position, yaw, pitch, fps,
            firstTrackingMs, depthMode, depthState, centreMm, Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB, now - startedAt, "", "");
    }

    private static int centreMillimetres(Image depth) {
        Image.Plane plane = depth.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer().order(ByteOrder.nativeOrder());
        int index = (depth.getHeight() / 2) * plane.getRowStride() + (depth.getWidth() / 2) * plane.getPixelStride();
        return buffer.getShort(index) & 0xFFFF;
    }

    private void fail(String why) {
        AppLog.info("arprobe error: " + why);
        stopReason = "error";
        latest = latest.failed(why);
    }

    private static void close(Session session, OffscreenGl gl) {
        if (session != null) {
            try {
                session.pause();
            } catch (Throwable problem) {
                AppLog.info("arprobe session pause failed: " + problem);
            }
            try {
                session.close();
            } catch (Throwable problem) {
                AppLog.info("arprobe session close failed: " + problem);
            }
        }
        if (gl != null) {
            try {
                gl.release();
            } catch (Throwable problem) {
                AppLog.info("arprobe EGL release failed: " + problem);
            }
        }
    }
}
