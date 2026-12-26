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

    private static void wiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        expect("update timed around session.update", true, vision.contains("Frame frame = session.update();\n            ArMeter.update.add("));
        expect("meter started with the loop", true, vision.contains("ArMeter.start();"));
        expect("perf line beside the heap line", true, vision.contains("AppLog.info(ArMeter.line());"));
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
