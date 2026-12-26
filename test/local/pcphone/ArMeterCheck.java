package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArMeterCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        timingAveragesAndMax();
        timingStartsOverAfterTake();
        cpuTicksFromStat();
        cpuShare();
        rates();
        staleFramesAreSkipped();
        pacedToTheCamera();
        keepsUpWithTheCamera();
        cameraConfigChoice();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void timingAveragesAndMax() {
        ArTiming timing = new ArTiming();
        timing.add(2_000_000);
        timing.add(4_000_000);
        timing.add(9_000_000);
        timing.add(-5);
        ArTiming.Reading reading = timing.take();
        expect("count ignores negative", 3, reading.count);
        expect("average ms", 5.0, reading.averageMs);
        expect("max ms", 9.0, reading.maxMs);
    }

    private static void timingStartsOverAfterTake() {
        ArTiming timing = new ArTiming();
        timing.add(7_000_000);
        timing.take();
        ArTiming.Reading empty = timing.take();
        expect("empty count", 0, empty.count);
        expect("empty average", 0.0, empty.averageMs);
        expect("empty max", 0.0, empty.maxMs);
    }

    private static void cpuTicksFromStat() {
        String line = "1234 (local.pc phone) S 1 2 3 4 5 6 7 8 9 10 250 75 0 0 20 0 30 0 100 2000 300";
        expect("utime + stime after a name with a space", 325L, ProcessCpu.ticks(line));
        expect("name with a bracket", 11L, ProcessCpu.ticks("9 (a) b) R 1 2 3 4 5 6 7 8 9 10 6 5 0"));
        expect("short line", -1L, ProcessCpu.ticks("1 (x) S 1 2"));
        expect("no name", -1L, ProcessCpu.ticks("garbage"));
        expect("null", -1L, ProcessCpu.ticks(null));
    }

    private static void cpuShare() {
        expect("one core busy", 100.0, ProcessCpu.percentOfOneCore(1000, 100, 10_000_000_000L));
        expect("two and a half cores", 250.0, ProcessCpu.percentOfOneCore(2500, 100, 10_000_000_000L));
        expect("idle", 0.0, ProcessCpu.percentOfOneCore(0, 100, 10_000_000_000L));
        expect("no wall time", 0.0, ProcessCpu.percentOfOneCore(10, 100, 0));
        expect("unknown ticks", 0.0, ProcessCpu.percentOfOneCore(-1, 100, 1_000_000_000L));
    }

    private static void rates() {
        expect("frames per second", 15.0, ProcessCpu.perSecond(150, 10_000_000_000L));
        expect("no wall time", 0.0, ProcessCpu.perSecond(5, 0));
        expect("rounded", 12.3, ArMeter.rounded(12.34));
    }

    private static void staleFramesAreSkipped() {
        ArPace pace = new ArPace();
        expect("no timestamp yet is not a frame", false, pace.fresh(0, 0));
        expect("a first timestamp is a frame", true, pace.fresh(1_000_000_000L, 0));
        expect("the same timestamp again is skipped", false, pace.fresh(1_000_000_000L, 5_000_000L));
        expect("and again", false, pace.fresh(1_000_000_000L, 9_000_000L));
        expect("a new timestamp is processed", true, pace.fresh(1_033_333_333L, 33_000_000L));
        int processed = 0;
        long timestamp = 2_000_000_000L;
        for (int call = 0; call < 120; call++) {
            if (call % 4 == 0) {
                timestamp += 33_333_333L;
            }
            if (pace.fresh(timestamp, call * 8_000_000L)) {
                processed++;
            }
        }
        expect("120 update calls over 30 camera frames process 30", 30, processed);
    }

    private static void pacedToTheCamera() {
        ArPace pace = new ArPace();
        long t = 1_000_000_000L;
        for (int i = 0; i < 20; i++) {
            pace.fresh(t + i * 33_333_333L, i * 33_333_333L);
        }
        expect("interval learned from the timestamps (ms)", 33L, pace.intervalNs() / 1_000_000L);
        long seen = 19 * 33_333_333L;
        expect("right after a frame: sleep until just before the next", 33L, pace.sleepMs(seen + 1_000L));
        expect("after work of 20 ms: the rest", 13L, pace.sleepMs(seen + 20_000_000L));
        expect("stale and late: at least the minimum", ArPace.MIN_SLEEP_MS, pace.sleepMs(seen + 40_000_000L));
        expect("never longer than one interval", true, pace.sleepMs(seen - 100_000_000L) <= 33L);
        ArPace odd = new ArPace();
        odd.fresh(1_000L, 0);
        odd.fresh(1_000L + 500_000_000L, 0);
        expect("a long gap is capped", true, odd.intervalNs() <= ArPace.MAX_INTERVAL_NS);
        String vision = read("src/local/pcphone/ArVision.java");
        String loop = vision.substring(vision.indexOf("private void loop(Session session)"), vision.indexOf("private void runTasks("));
        expect("freshness decided by the camera timestamp", true, loop.contains("boolean fresh = pace.fresh(frame.getTimestamp(), System.nanoTime());"));
        expect("only new frames are processed and counted", true, loop.contains("if (fresh) {\n                ArMeter.frameNew();"));
        expect("picture and publish only inside a new frame", true, loop.indexOf("publish(frame, camera, tracking)") > loop.indexOf("if (fresh) {"));
        expect("the loop sleeps until the next frame", true, loop.contains("Thread.sleep(pace.sleepMs(System.nanoTime()));"));
        expect("no fixed idle sleep", false, vision.contains("IDLE_SLEEP_MS"));
        String meter = read("src/local/pcphone/ArMeter.java");
        expect("frames= in the perf line", true, meter.contains("updates=%.1f frames=%.1f"));
        expect("ar_frame_fps in npc status", true, read("src/local/pcphone/NpcCommand.java").contains(".put(\"ar_frame_fps\", ArMeter.rounded(ArMeter.frameFps))"));
    }

    private static void keepsUpWithTheCamera() {
        expect("30 fps camera, light work: 30 frames a second", true, simulatedFps(33_333_333L, 4_000_000L, 0, 0) >= 29.5);
        expect("30 fps camera, work of 3 to 13 ms and late wake-ups: no lock at 15 or 10", true, simulatedFps(33_333_333L, 3_000_000L, 0, 10_000_000L) >= 29.0);
        expect("30 fps camera, a 50 ms hitch every second: no slide to 10", true, simulatedFps(33_333_333L, 4_000_000L, 30, 0) >= 28.0);
        expect("30 fps camera, a 50 ms hitch every 5 frames: still well above 10", true, simulatedFps(33_333_333L, 4_000_000L, 5, 0) >= 22.0);
        expect("30 fps camera, work of 40 ms a frame: at least every other frame", true, simulatedFps(33_333_333L, 40_000_000L, 0, 0) >= 14.5);
        expect("15 fps camera: 15 frames a second", true, simulatedFps(66_666_666L, 4_000_000L, 0, 0) >= 14.5);
        ArPace slow = new ArPace();
        long t = 0;
        for (int i = 0; i < 10; i++) {
            slow.fresh(1_000_000_000L + i * 100_000_000L, t);
            t += 100_000_000L;
        }
        for (int i = 0; i < 40; i++) {
            slow.fresh(2_000_000_000L + i * 33_333_333L, t);
            t += 33_333_333L;
        }
        expect("a camera that speeds up is followed (ms)", 33L, slow.intervalNs() / 1_000_000L);
    }

    private static void cameraConfigChoice() {
        expect("30 fps beats a wider texture at 15", true, ArCameraChoice.better(30, 30, 640, 15, 15, 1920, true));
        expect("a range down to 10 loses to a steady 30", false, ArCameraChoice.better(10, 30, 1920, 30, 30, 640, true));
        expect("a steady 30 beats a range down to 10", true, ArCameraChoice.better(30, 30, 640, 10, 30, 1920, true));
        expect("same rate: the wider texture for the GL picture", true, ArCameraChoice.better(30, 30, 1920, 30, 30, 1280, true));
        expect("same rate: no switch for texture on the processor path", false, ArCameraChoice.better(30, 30, 1920, 30, 30, 1280, false));
        expect("config described for the log", "image 640x480 texture 1920x1440 fps 30-30 depth DO_NOT_USE",
            ArCameraChoice.describe(640, 480, 1920, 1440, 30, 30, "DO_NOT_USE"));
        String vision = read("src/local/pcphone/ArVision.java");
        expect("chosen config logged at start", true, vision.contains("AppLog.debug(\"ar camera config \" + describe(session.getCameraConfig()));"));
        expect("supported configs logged", true, vision.contains("AppLog.debug(\"ar camera supported: camera \""));
        expect("no config above 30 fps", true, vision.contains("each.getFpsRange().getUpper() > ArCameraChoice.MAX_FPS"));
        expect("both picture paths choose a config", true, vision.contains("chooseCameraConfig(session, renderer != null);"));
    }

    // The AR loop against a camera with LATEST_CAMERA_IMAGE: update returns the newest frame, work runs only on a
    // fresh one, then the loop sleeps as ArPace says. Every hitchEvery-th fresh frame takes 50 ms more; work and
    // wake-ups vary by up to jitterNs.
    private static double simulatedFps(long cameraNs, long workNs, int hitchEvery, long jitterNs) {
        ArPace pace = new ArPace();
        java.util.Random random = new java.util.Random(1);
        long now = 5_000_000L;
        long end = 10_000_000_000L;
        int fresh = 0;
        while (now < end) {
            long timestamp = (now / cameraNs) * cameraNs + 1_000L;
            if (pace.fresh(timestamp, now)) {
                fresh++;
                now += workNs + (long) (random.nextDouble() * jitterNs) + (hitchEvery > 0 && fresh % hitchEvery == 0 ? 50_000_000L : 0);
            }
            now += pace.sleepMs(now) * 1_000_000L + 300_000L + (long) (random.nextDouble() * jitterNs / 4);
        }
        return fresh / 10.0;
    }

    private static void wiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        expect("update timed around session.update", true, vision.contains("Frame frame = session.update();\n            ArMeter.update.add("));
        expect("meter started with the loop", true, vision.contains("ArMeter.start();"));
        expect("perf line beside the heap line", true, vision.contains("AppLog.debug(ArMeter.line());"));
        expect("pane draw timed", true, read("src/local/pcphone/DrawingLayer.java").contains("ArMeter.draw.add("));
        expect("shown frames counted", true, read("src/local/pcphone/ConversationActivity.java").contains("ArMeter.frameShown();"));
        String status = read("src/local/pcphone/NpcCommand.java");
        for (String field : new String[] {"ar_fps", "ar_update_fps", "ar_cpu_pct", "ar_ms_update", "ar_ms_picture", "ar_ms_draw"}) {
            expect("status " + field, true, status.contains("\"" + field + "\""));
        }
        String meter = read("src/local/pcphone/ArMeter.java");
        expect("reads the process's own stat", true, meter.contains("/proc/self/stat"));
        expect("clock ticks from sysconf", true, meter.contains("_SC_CLK_TCK"));
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
