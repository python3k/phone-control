package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Random;

public final class ArShakeCheck {

    private static int checks;
    private static int failures;
    private static final ArCameraModel MODEL = ArCameraModel.fromPixels(500, 500, 320, 240, 640, 480);
    private static final long FRAME_NS = 33_333_333L;
    private static final float[] WINDOW = {0, 0, 1, 1};
    private static final int[] TURNS = {0, 90, 180, 270};
    private static final float PANE_WIDTH = 1080;
    private static final float PANE_HEIGHT = 1440;

    public static void main(String[] args) {
        projectionMatchesTheSteadyShift();
        pureShakeIsCut();
        perfectSteadyCutsAll();
        slowPanIsNotShake();
        panWithShakeCountsOnlyTheShake();
        offShowsTheRawShake();
        gapsAndLostTrackingStartOver();
        lineFormat();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static double[] yawPitch(double yaw, double pitch) {
        double[] aroundY = {0, Math.sin(yaw / 2), 0, Math.cos(yaw / 2)};
        double[] aroundX = {Math.sin(pitch / 2), 0, 0, Math.cos(pitch / 2)};
        return ArSteady.multiply(aroundY, aroundX);
    }

    // The raw motion of one frame is the axis of the new camera in the previous one's picture, as ArSteady.shift says:
    // a pure turn of a known size gives the same root mean square in pixels.
    private static void projectionMatchesTheSteadyShift() {
        for (int turn : TURNS) {
            ArShake shake = new ArShake();
            shake.scale(PANE_WIDTH, PANE_HEIGHT);
            double[] a = yawPitch(0.2, 0.1);
            double[] b = yawPitch(0.21, 0.095);
            double[] c = yawPitch(0.2, 0.1);
            double[] ab = ArSteady.shift(b, a, MODEL, turn);
            double[] bc = ArSteady.shift(c, b, MODEL, turn);
            shake.add(a[0], a[1], a[2], a[3], 0, 0, MODEL, turn, 1_000L);
            shake.add(b[0], b[1], b[2], b[3], 0, 0, MODEL, turn, 1_000L + FRAME_NS);
            shake.add(c[0], c[1], c[2], c[3], 0, 0, MODEL, turn, 1_000L + 2 * FRAME_NS);
            double alpha = (FRAME_NS / 1e9) / (ArShake.TREND_S + FRAME_NS / 1e9);
            double restAcross = (1 - alpha) * (bc[0] - ab[0]);
            double restDown = (1 - alpha) * (bc[1] - ab[1]);
            double wanted = Math.hypot(restAcross * PANE_WIDTH, restDown * PANE_HEIGHT);
            ArShake.Reading reading = shake.take();
            expect("turn " + turn + ": one measured frame after the trend's seed", 1, reading.count);
            near("turn " + turn + ": raw from the same projection as the steady shift", wanted, reading.rawPx, 1e-6);
            near("turn " + turn + ": off, steady is raw", reading.rawPx, reading.steadyPx, 0);
        }
    }

    private static ArShake.Reading run(double yawRate, double shakeRad, boolean steadyOn, int frames, long seed) {
        ArShake shake = new ArShake();
        shake.scale(PANE_WIDTH, PANE_HEIGHT);
        ArSteady steady = new ArSteady();
        Random random = new Random(seed);
        for (int at = 0; at < frames; at++) {
            double t = at * FRAME_NS / 1e9;
            double[] real = yawPitch(0.3 + yawRate * t + (random.nextDouble() * 2 - 1) * shakeRad, -0.1 + (random.nextDouble() * 2 - 1) * shakeRad);
            long nanos = at * FRAME_NS + 1;
            float across = 0;
            float down = 0;
            if (steadyOn) {
                float[] applied = ArSteady.steady(ArSteady.shift(real, steady.update(real, nanos), MODEL, 90), WINDOW);
                across = applied[0];
                down = applied[1];
            }
            shake.add(real[0], real[1], real[2], real[3], across, down, MODEL, 90, nanos);
            if (at == 30) {
                shake.take();
            }
        }
        return shake.take();
    }

    // Hand shake, half a degree of random jitter at 30 fps around a still direction, through the real steady filter.
    private static void pureShakeIsCut() {
        ArShake.Reading reading = run(0, Math.toRadians(0.5), true, 330, 7);
        expect("shake: raw is several pixels (" + reading.rawPx + ")", true, reading.rawPx > 5);
        expect("shake: most of it is cut (" + reading.cutPercent + "%)", true, reading.cutPercent > 70);
        expect("shake: steady below raw", true, reading.steadyPx < reading.rawPx);
        expect("shake: frames counted after the warm-up", 299, reading.count);
        double marginPx = ArSteady.MARGIN * Math.max(PANE_WIDTH, PANE_HEIGHT);
        expect("shake: the largest shift stays within the margin (" + reading.shiftMaxPx + " px)", true, reading.shiftMaxPx <= marginPx + 1e-6);
        expect("shake: the shift is used", true, reading.shiftMaxPx > 0);
    }

    // A stabilizer that holds one direction: what is shown does not move at all.
    private static void perfectSteadyCutsAll() {
        ArShake shake = new ArShake();
        shake.scale(PANE_WIDTH, PANE_HEIGHT);
        double[] held = yawPitch(0.3, -0.1);
        Random random = new Random(3);
        double jitter = Math.toRadians(0.5);
        for (int at = 0; at < 200; at++) {
            double[] real = yawPitch(0.3 + (random.nextDouble() * 2 - 1) * jitter, -0.1 + (random.nextDouble() * 2 - 1) * jitter);
            double[] shift = ArSteady.shift(real, held, MODEL, 0);
            shake.add(real[0], real[1], real[2], real[3], shift[0], shift[1], MODEL, 0, at * FRAME_NS + 1);
        }
        ArShake.Reading reading = shake.take();
        expect("held direction: almost everything cut (" + reading.cutPercent + "%)", true, reading.cutPercent > 99);
    }

    private static void slowPanIsNotShake() {
        for (double rate : new double[] {0.1, 0.3, 1.0}) {
            ArShake.Reading off = run(rate, 0, false, 330, 1);
            expect("pan " + rate + " rad/s without shake: raw near zero (" + off.rawPx + " px)", true, off.rawPx < 0.05);
        }
    }

    private static void panWithShakeCountsOnlyTheShake() {
        ArShake.Reading still = run(0, Math.toRadians(0.5), false, 330, 11);
        ArShake.Reading panning = run(0.3, Math.toRadians(0.5), false, 330, 11);
        expect("pan with shake: raw is the shake's (" + panning.rawPx + " vs " + still.rawPx + ")", true,
            Math.abs(panning.rawPx - still.rawPx) < 0.1 * still.rawPx);
    }

    private static void offShowsTheRawShake() {
        ArShake.Reading off = run(0, Math.toRadians(0.5), false, 330, 7);
        ArShake.Reading on = run(0, Math.toRadians(0.5), true, 330, 7);
        near("off: steady equals raw", off.rawPx, off.steadyPx, 0);
        near("off: nothing cut", 0, off.cutPercent, 0);
        near("off: no shift", 0, off.shiftMaxPx, 0);
        near("on and off see the same raw shake", off.rawPx, on.rawPx, 1e-9);
    }

    private static void gapsAndLostTrackingStartOver() {
        ArShake shake = new ArShake();
        shake.scale(PANE_WIDTH, PANE_HEIGHT);
        double[] a = yawPitch(0, 0);
        double[] b = yawPitch(0.5, 0);
        shake.add(a[0], a[1], a[2], a[3], 0, 0, MODEL, 0, 1_000L);
        shake.add(a[0], a[1], a[2], a[3], 0, 0, MODEL, 0, 1_000L + FRAME_NS);
        shake.forget();
        shake.add(b[0], b[1], b[2], b[3], 0, 0, MODEL, 0, 1_000L + 2 * FRAME_NS);
        shake.add(b[0], b[1], b[2], b[3], 0, 0, MODEL, 0, 1_000L + 3 * FRAME_NS);
        shake.add(a[0], a[1], a[2], a[3], 0, 0, MODEL, 0, 1_000L + 3 * FRAME_NS + ArShake.GAP_NS + 1);
        shake.add(a[0], a[1], a[2], a[3], 0, 0, MODEL, 0, 1_000L + 4 * FRAME_NS + ArShake.GAP_NS + 1);
        ArShake.Reading reading = shake.take();
        expect("no frames measured across lost tracking or a gap", 0, reading.count);
        near("so no shake", 0, reading.rawPx, 0);
        expect("no frames, no line (CPU drawing)", null, ArShake.line(reading));
        ArShake.Reading empty = new ArShake().take();
        expect("a new meter has nothing", 0, empty.count);
    }

    private static void lineFormat() {
        String line = ArShake.line(new ArShake.Reading(12.34, 3.08, 41.27, 102.96, 298));
        expect("line", "ar steady shake raw=12.3 px steady=3.1 px cut=75% shift max=41.3 px limit=103.0 px n=298", line);
        expect("cut with no raw shake is 0", 0.0, new ArShake.Reading(0, 0, 0, 0, 5).cutPercent);
        limitIsTheRoomOfTheLargestShift();
    }

    // The limit is the room on the axis of the largest shift (in pixels of that axis), taken at that frame.
    private static void limitIsTheRoomOfTheLargestShift() {
        ArShake shake = new ArShake();
        shake.scale(PANE_WIDTH, PANE_HEIGHT);
        double[] a = yawPitch(0.2, 0.1);
        shake.add(a[0], a[1], a[2], a[3], 0.01, 0.02, 0.06, 0.25, MODEL, 90, 1_000L);
        shake.add(a[0], a[1], a[2], a[3], 0.05, -0.01, 0.06, 0.25, MODEL, 90, 1_000L + FRAME_NS);
        shake.add(a[0], a[1], a[2], a[3], -0.03, 0.01, 0.07, 0.25, MODEL, 90, 1_000L + 2 * FRAME_NS);
        ArShake.Reading across = shake.take();
        near("largest shift across", 0.05 * PANE_WIDTH, across.shiftMaxPx, 1e-3);
        near("limit is the across room at that frame", 0.06 * PANE_WIDTH, across.limitPx, 1e-3);
        shake.add(a[0], a[1], a[2], a[3], 0.01, 0.2, 0.06, 0.25, MODEL, 90, 1_000L + 3 * FRAME_NS);
        ArShake.Reading down = shake.take();
        near("largest shift down", 0.2 * PANE_HEIGHT, down.shiftMaxPx, 1e-3);
        near("limit is the down room", 0.25 * PANE_HEIGHT, down.limitPx, 1e-3);
        near("a new interval starts without a limit", 0, shake.take().limitPx, 0);
    }

    private static void wiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        String draw = body(vision, "private void drawGpu(");
        expect("measured on every GL frame after the draw", true,
            draw.indexOf("measureShake(cameraPose, model, tracking, frame.getTimestamp());") > draw.indexOf("renderer.draw("));
        String measure = body(vision, "private void measureShake(");
        expect("lost tracking starts over", true, measure.contains("ArMeter.shake.forget();"));
        expect("the applied shift, none while off", true, measure.contains("steadyNow == null ? 0 : steadyNow[0]"));
        expect("with the room the shift had", true, measure.contains("steadyRoom[0], steadyRoom[1], model, shownTurn, timestampNs"));
        expect("not only while steadying", false, measure.contains("steadying"));
        expect("CPU path not measured", false, body(vision, "private void publish(").contains("shake"));
        expect("line beside the perf line", true, vision.contains("String steadyLine = ArMeter.steadyLine();"));
        String meter = read("src/local/pcphone/ArMeter.java");
        expect("reset with the meter", true, meter.contains("shake.reset();"));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("scale from the drawn pane, the chat pane first", true, renderer.contains("ArMeter.shake.scale(lastFitWidth, lastFitHeight);"));
        String status = read("src/local/pcphone/NpcCommand.java");
        expect("status ar_shake_raw_px", true, status.contains(".put(\"ar_shake_raw_px\", ArMeter.rounded(ArMeter.shakeRawPx))"));
        expect("status ar_shake_steady_px", true, status.contains(".put(\"ar_shake_steady_px\", ArMeter.rounded(ArMeter.shakeSteadyPx))"));
        String add = body(read("src/local/pcphone/ArShake.java"), "synchronized void add(");
        expect("adding allocates nothing", false, add.contains("new "));
    }

    private static String body(String source, String start) {
        int from = source.indexOf(start);
        if (from < 0) {
            return "";
        }
        int open = source.indexOf('{', from);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(from, at + 1);
                }
            }
        }
        return source.substring(from);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void near(String name, double wanted, double actual, double tolerance) {
        checks++;
        if (Math.abs(wanted - actual) > tolerance) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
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
