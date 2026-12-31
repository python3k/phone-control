package local.pcphone;

import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

// AR performance over each log interval: frames shown in the chat pane, session updates, the time per frame of the
// update, the CPU picture path, the pane's Canvas overlay draw and the GL draw into the panes, and the process's CPU
// share. Counting is lock-light and
// allocation-free; the reading is made once per interval on the AR thread.
final class ArMeter {

    static final ArTiming update = new ArTiming();
    static final ArTiming picture = new ArTiming();
    static final ArTiming draw = new ArTiming();
    static final ArTiming gl = new ArTiming();
    static final ArTiming occl = new ArTiming();
    static final ArTiming mesh = new ArTiming();
    static volatile int meshTriangles;
    static final ArTiming splat = new ArTiming();
    static final ArTiming splatSort = new ArTiming();
    static volatile int splatCount;
    // Animated NPCs (ArNpcMotion's steps on the AR thread, ArGlRenderer's skinned draw calls).
    static final ArTiming npcStep = new ArTiming();
    static final ArTiming npcDraw = new ArTiming();
    static volatile int npcCount;
    static volatile double npcStepMs;
    static volatile double npcDrawMs;
    static final ArShake shake = new ArShake();
    private static final AtomicInteger shown = new AtomicInteger();
    private static final AtomicInteger frames = new AtomicInteger();

    static volatile double shownFps;
    static volatile double updateFps;
    static volatile double frameFps;
    static volatile double cpuPercent;
    static volatile double updateMs;
    static volatile double pictureMs;
    static volatile double drawMs;
    static volatile double glMs;
    static volatile double occlMs;
    static volatile double shakeRawPx;
    static volatile double shakeSteadyPx;

    private static long fromNanos;
    private static long fromTicks = -1;

    private ArMeter() {
    }

    static void frameShown() {
        shown.incrementAndGet();
    }

    // A session.update that brought a camera frame with a new timestamp.
    static void frameNew() {
        frames.incrementAndGet();
    }

    static void start() {
        update.take();
        picture.take();
        draw.take();
        gl.take();
        occl.take();
        mesh.take();
        splat.take();
        splatSort.take();
        npcStep.take();
        npcDraw.take();
        shake.reset();
        shown.set(0);
        frames.set(0);
        fromNanos = System.nanoTime();
        fromTicks = ProcessCpu.ticks(statLine());
    }

    // One log line for the interval since start() or the previous line.
    static String line() {
        long now = System.nanoTime();
        long ticks = ProcessCpu.ticks(statLine());
        long wall = now - fromNanos;
        ArTiming.Reading updates = update.take();
        ArTiming.Reading pictures = picture.take();
        ArTiming.Reading draws = draw.take();
        ArTiming.Reading glDraws = gl.take();
        ArTiming.Reading occlusions = occl.take();
        shownFps = ProcessCpu.perSecond(shown.getAndSet(0), wall);
        updateFps = ProcessCpu.perSecond(updates.count, wall);
        frameFps = ProcessCpu.perSecond(frames.getAndSet(0), wall);
        cpuPercent = ticks < 0 || fromTicks < 0 ? 0 : ProcessCpu.percentOfOneCore(ticks - fromTicks, Os.sysconf(OsConstants._SC_CLK_TCK), wall);
        updateMs = updates.averageMs;
        pictureMs = pictures.averageMs;
        drawMs = draws.averageMs;
        glMs = glDraws.averageMs;
        occlMs = occlusions.averageMs;
        fromNanos = now;
        fromTicks = ticks;
        return String.format(Locale.ROOT, "ar perf fps shown=%.1f updates=%.1f frames=%.1f ms avg/max update=%.1f/%.1f picture=%.1f/%.1f (n=%d) draw=%.1f/%.1f (n=%d) gl=%.1f/%.1f (n=%d) occl=%.1f/%.1f (n=%d) cpu=%.0f%% of one core (%d cores)",
            shownFps, updateFps, frameFps, updates.averageMs, updates.maxMs, pictures.averageMs, pictures.maxMs, pictures.count,
            draws.averageMs, draws.maxMs, draws.count, glDraws.averageMs, glDraws.maxMs, glDraws.count,
            occlusions.averageMs, occlusions.maxMs, occlusions.count, cpuPercent, Runtime.getRuntime().availableProcessors());
    }

    // The live meshes' line for the same interval: frames with a mesh drawn, the triangles of the latest such frame and
    // the time of their draw calls per frame (on the AR thread; the chip's own work shows in gl and the fps); null when
    // no mesh was drawn.
    static String meshLine() {
        ArTiming.Reading draws = mesh.take();
        if (draws.count == 0) {
            return null;
        }
        return String.format(Locale.ROOT, "ar mesh frames=%d triangles=%d ms avg/max draw=%.2f/%.2f", draws.count, meshTriangles,
            draws.averageMs, draws.maxMs);
    }

    // The live splats' line for the same interval: frames with splats drawn, the splats of the latest such frame, the
    // time of their draw calls per frame (AR thread) and of the sorts (sort worker); null when no splat was drawn.
    static String splatLine() {
        ArTiming.Reading draws = splat.take();
        ArTiming.Reading sorts = splatSort.take();
        if (draws.count == 0) {
            return null;
        }
        return String.format(Locale.ROOT, "ar splat frames=%d splats=%d ms avg/max draw=%.2f/%.2f sort=%.2f/%.2f (n=%d)", draws.count, splatCount,
            draws.averageMs, draws.maxMs, sorts.averageMs, sorts.maxMs, sorts.count);
    }

    // The animated NPCs' line for the same interval: frames with one stepped, how many the latest such frame had, the
    // time of their steps (animator: clips, layers, IK, limits, collisions, correctives) and of their skinned draw calls
    // per frame (AR thread; the chip's own work shows in gl and the fps, repeated here from line(), which runs first, so
    // the budget can be read without debug logging); null when none was animated.
    static String npcLine() {
        ArTiming.Reading steps = npcStep.take();
        ArTiming.Reading draws = npcDraw.take();
        if (steps.count == 0) {
            npcStepMs = 0;
            npcDrawMs = 0;
            return null;
        }
        npcStepMs = steps.averageMs;
        npcDrawMs = draws.averageMs;
        return String.format(Locale.ROOT, "ar npc frames=%d animated=%d ms avg/max step=%.2f/%.2f draw=%.2f/%.2f (n=%d) fps shown=%.1f frames=%.1f gl_ms=%.1f cpu=%.0f%%",
            steps.count, npcCount, steps.averageMs, steps.maxMs, draws.averageMs, draws.maxMs, draws.count, shownFps, frameFps, glMs, cpuPercent);
    }

    // The steady picture's shake line for the same interval, or null with CPU drawing (no GL frame measured).
    static String steadyLine() {
        ArShake.Reading reading = shake.take();
        shakeRawPx = reading.rawPx;
        shakeSteadyPx = reading.steadyPx;
        return ArShake.line(reading);
    }

    static double rounded(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static String statLine() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/stat"))) {
            return reader.readLine();
        } catch (IOException e) {
            return null;
        }
    }
}
