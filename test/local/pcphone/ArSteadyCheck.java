package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Random;

public final class ArSteadyCheck {

    private static int checks;
    private static int failures;
    private static final double CLOSE = 1e-4;
    private static final int[] TURNS = {0, 90, 180, 270};
    private static final ArCameraModel MODEL = ArCameraModel.fromPixels(500, 500, 320, 240, 640, 480);
    private static final long FRAME_NS = 33_333_333L;
    private static final ArDepthCrop WIDE_TEXTURE = ArDepthCrop.fromImageCornersInTexture(new float[] {0, -1f / 6, 1, -1f / 6, 0, 7f / 6, 1, 7f / 6});

    public static void main(String[] args) {
        quaternionBasics();
        firstSampleAndGapsTakeTheRealOrientation();
        shakeIsSmoothed();
        pansAndJumpsBypassQuickly();
        handShakeIsCutAtTenAndThirtyFps();
        pansFollowInsideTheMargin();
        shiftFollowsTheRotationForEveryTurn();
        steadiedWorldPointStaysPut();
        cropMarginCoversThePane();
        roomFollowsThePane();
        chatPaneCutsMoreThanTheFixedLimit();
        pansFollowInsideTheChatPaneRoom();
        tapPlaceDrawRoundTrip();
        settingsAndWiring();
        cameraTwoStabilization();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static double[] yawPitch(double yaw, double pitch) {
        double[] aroundY = {0, Math.sin(yaw / 2), 0, Math.cos(yaw / 2)};
        double[] aroundX = {Math.sin(pitch / 2), 0, 0, Math.cos(pitch / 2)};
        return ArSteady.multiply(aroundY, aroundX);
    }

    private static void quaternionBasics() {
        double[] a = yawPitch(0.2, 0.1);
        double[] b = yawPitch(-0.3, 0.05);
        double[] start = ArSteady.slerp(a, b, 0);
        double[] end = ArSteady.slerp(a, b, 1);
        near("slerp at 0", 0, ArSteady.angle(a, start));
        near("slerp at 1", 0, ArSteady.angle(b, end));
        near("slerp half way halves the angle", ArSteady.angle(a, b) / 2, ArSteady.angle(a, ArSteady.slerp(a, b, 0.5)));
        near("q and -q are the same turn", 0, ArSteady.angle(a, new double[] {-a[0], -a[1], -a[2], -a[3]}));
        double[] left = ArSteady.rotate(yawPitch(Math.PI / 2, 0), new double[] {0, 0, -1});
        near("a quarter turn left looks down -x, x", -1, left[0]);
        near("a quarter turn left looks down -x, z", 0, left[2]);
        near("alpha at a 1 Hz cutoff and 30 fps", 1 - Math.exp(-2 * Math.PI / 30.0), ArSteady.alpha(1, 1 / 30.0));
        near("alpha does not depend on the step: three steps make one", 1 - Math.pow(1 - ArSteady.alpha(1, 1 / 30.0), 3), ArSteady.alpha(1, 0.1));
    }

    private static void firstSampleAndGapsTakeTheRealOrientation() {
        ArSteady steady = new ArSteady();
        double[] first = yawPitch(0.4, -0.2);
        near("first sample is taken as it is", 0, ArSteady.angle(first, steady.update(first, 1_000_000_000L)));
        double[] later = yawPitch(0.41, -0.2);
        steady.update(later, 1_000_000_000L + FRAME_NS);
        double[] afterGap = yawPitch(1.2, 0.3);
        near("after a gap over " + ArSteady.RESET_AFTER_S + " s it starts again", 0,
            ArSteady.angle(afterGap, steady.update(afterGap, 1_000_000_000L + FRAME_NS + 700_000_000L)));
        steady.reset();
        double[] afterReset = yawPitch(-0.7, 0);
        near("after reset it starts again", 0, ArSteady.angle(afterReset, steady.update(afterReset, 3_000_000_000L)));
    }

    // Hand shake: half a degree of random jitter at 30 fps around a still direction.
    private static void shakeIsSmoothed() {
        ArSteady steady = new ArSteady();
        Random random = new Random(7);
        double jitter = Math.toRadians(0.5);
        double realMoves = 0;
        double smoothMoves = 0;
        double[] lastReal = null;
        double[] lastSmooth = null;
        double worstOff = 0;
        for (int at = 0; at < 300; at++) {
            double[] real = yawPitch(0.3 + (random.nextDouble() * 2 - 1) * jitter, -0.1 + (random.nextDouble() * 2 - 1) * jitter);
            double[] smooth = steady.update(real, at * FRAME_NS + 1);
            if (lastReal != null && at > 30) {
                realMoves += ArSteady.angle(lastReal, real);
                smoothMoves += ArSteady.angle(lastSmooth, smooth);
                worstOff = Math.max(worstOff, ArSteady.angle(smooth, yawPitch(0.3, -0.1)));
            }
            lastReal = real;
            lastSmooth = smooth;
        }
        expect("shake: the smoothed picture moves under a fifth as much (" + smoothMoves / realMoves + ")", true, smoothMoves < realMoves / 5);
        expect("shake: the smoothed direction stays near the held one", true, worstOff < jitter);
    }

    private static void pansAndJumpsBypassQuickly() {
        for (double speed : new double[] {0.5, 1.0, 3.0}) {
            ArSteady steady = new ArSteady();
            double worstLag = 0;
            double lastLag = 0;
            for (int at = 0; at < 90; at++) {
                double[] real = yawPitch(speed * at / 30.0, 0);
                double[] smooth = steady.update(real, at * FRAME_NS + 1);
                lastLag = ArSteady.angle(real, smooth);
                worstLag = Math.max(worstLag, lastLag);
            }
            expect("pan at " + speed + " rad/s: the lag never passes the limit", true, worstLag <= ArSteady.MAX_LAG_RAD + 1e-9);
            expect("pan at " + speed + " rad/s: the lag stays within the crop", true, MODEL.fx * Math.tan(lastLag) <= ArSteady.MARGIN + 1e-9);
        }
        ArSteady steady = new ArSteady();
        for (int at = 0; at < 30; at++) {
            steady.update(yawPitch(0, 0), at * FRAME_NS + 1);
        }
        double[] jumped = yawPitch(Math.toRadians(30), 0);
        double lag = ArSteady.angle(jumped, steady.update(jumped, 30 * FRAME_NS + 1));
        expect("a sudden 30 degree turn is followed within the limit at once", true, lag <= ArSteady.MAX_LAG_RAD + 1e-9);
    }

    // Hand motion per axis (yaw, pitch): two sways, a tremor of 8 to 12 Hz and a slow wander, each with a random phase.
    private static final class Hand {
        private final double[][] hz = new double[2][4];
        private final double[][] rad = new double[2][4];
        private final double[][] phase = new double[2][4];

        Hand(Random random, double swayLowHz, double swayHighHz, double swayDeg, double tremorDeg, double wanderDeg) {
            for (int axis = 0; axis < 2; axis++) {
                for (int k = 0; k < 4; k++) {
                    double low = k < 2 ? swayLowHz : k == 2 ? 8 : 0.2;
                    double high = k < 2 ? swayHighHz : k == 2 ? 12 : 0.8;
                    double deg = k < 2 ? swayDeg / Math.sqrt(2) : k == 2 ? tremorDeg : wanderDeg;
                    hz[axis][k] = low + (high - low) * random.nextDouble();
                    rad[axis][k] = Math.toRadians(deg) * (0.5 + 0.5 * random.nextDouble());
                    phase[axis][k] = 2 * Math.PI * random.nextDouble();
                }
            }
        }

        double at(int axis, double t) {
            double sum = 0;
            for (int k = 0; k < 4; k++) {
                sum += rad[axis][k] * Math.sin(2 * Math.PI * hz[axis][k] * t + phase[axis][k]);
            }
            return sum;
        }
    }

    private interface Smoother {
        double[] update(double[] real, long nanos);
    }

    // The filter before this tuning (one-euro on the rotation, 0.5 Hz plus 3 Hz per rad/s of the averaged turn speed,
    // at most 0.06 rad behind), to show it reproduces the phone's measured cut of about 30%.
    private static final class OneEuro implements Smoother {
        private double[] smooth;
        private double[] last;
        private double speed;
        private long lastNanos;

        public double[] update(double[] real, long nanos) {
            double dt = (nanos - lastNanos) / 1e9;
            lastNanos = nanos;
            if (smooth == null) {
                smooth = real;
                last = real;
                return real;
            }
            speed += oldAlpha(1.0, dt) * (ArSteady.angle(last, real) / dt - speed);
            smooth = ArSteady.slerp(smooth, real, oldAlpha(0.5 + 3.0 * speed, dt));
            double lag = ArSteady.angle(smooth, real);
            if (lag > 0.06) {
                smooth = ArSteady.slerp(smooth, real, 1 - 0.06 / lag);
            }
            last = real;
            return smooth;
        }

        private static double oldAlpha(double hz, double dt) {
            return 1 / (1 + 1 / (2 * Math.PI * hz * dt));
        }
    }

    // The mean ArShake cut over 12 hands of 12 s each, frames every 1/fps with 20% jitter, steady on through the margin.
    private static double cut(boolean tuned, double fps, double swayLowHz, double swayHighHz, double swayDeg, double tremorDeg, double wanderDeg) {
        double raw = 0;
        double shown = 0;
        for (int seed = 1; seed <= 12; seed++) {
            Random random = new Random(seed);
            Hand hand = new Hand(random, swayLowHz, swayHighHz, swayDeg, tremorDeg, wanderDeg);
            ArShake shake = new ArShake();
            shake.scale(1080, 1440);
            ArSteady steady = new ArSteady();
            Smoother smoother = tuned ? steady::update : new OneEuro();
            double t = 0;
            for (int frame = 0; t < 12; frame++) {
                t += (0.8 + 0.4 * random.nextDouble()) / fps;
                long nanos = (long) (t * 1e9);
                double[] real = yawPitch(0.3 + hand.at(0, t), -0.1 + hand.at(1, t));
                float[] applied = ArSteady.steady(ArSteady.shift(real, smoother.update(real, nanos), MODEL, 90), null);
                shake.add(real[0], real[1], real[2], real[3], applied[0], applied[1], MODEL, 90, nanos);
                if (frame == 2 * (int) fps) {
                    shake.take();
                }
            }
            ArShake.Reading reading = shake.take();
            raw += reading.rawPx;
            shown += reading.steadyPx;
        }
        return 100 * (1 - shown / raw);
    }

    // Realistic hand shake: the asked band (sway 1 to 4 Hz of 0.5 to 1 degree twice, tremor 0.1 to 0.3 degree) and a
    // loosely held phone like the one measured (sway 0.7 to 1.5 Hz of 1 to 2 degrees twice, tremor 0.1 to 0.2 degree,
    // wander 0.2 to 0.8 Hz of 0.5 to 1 degree). The old filter's cut on the loose hold is about the phone's 30%.
    private static void handShakeIsCutAtTenAndThirtyFps() {
        double[] tuned = new double[2];
        for (int i = 0; i < 2; i++) {
            double fps = i == 0 ? 10 : 30;
            double band = cut(true, fps, 1, 4, 1.5, 0.3, 0);
            double loose = cut(true, fps, 0.7, 1.5, 3, 0.2, 1);
            double oldLoose = cut(false, fps, 0.7, 1.5, 3, 0.2, 1);
            double oldBand = cut(false, fps, 1, 4, 1.5, 0.3, 0);
            tuned[i] = loose;
            expect(fps + " fps: the old filter cuts the loose hold about as on the phone (" + Math.round(oldLoose) + "%)", true, oldLoose > 20 && oldLoose < 45);
            expect(fps + " fps: band shake cut at least 90% (" + Math.round(band) + "%, old " + Math.round(oldBand) + "%)", true, band >= 90);
            expect(fps + " fps: loose hold cut at least 65% (" + Math.round(loose) + "%)", true, loose >= 65);
            expect(fps + " fps: loose hold cut over twice as much as before", true, 100 - loose < (100 - oldLoose) / 2);
        }
        expect("10 and 30 fps cut alike (" + Math.round(tuned[0]) + "% and " + Math.round(tuned[1]) + "%)", true, Math.abs(tuned[0] - tuned[1]) < 10);
    }

    // Pans of 0.1 to 1 rad/s for 2 s, still and with a loose hold's shake, at 10 and 30 fps: the shift never leaves the
    // margin, the lag sits at its limit (the picture moving one to one) for at most 0.3 s, and after the pan the
    // smoothed direction comes back to the real one within 3 s.
    private static void pansFollowInsideTheMargin() {
        for (double fps : new double[] {10, 30}) {
            for (double rate : new double[] {0.1, 0.3, 1.0}) {
                for (double swayDeg : new double[] {0, 3}) {
                    Random random = new Random(5);
                    Hand hand = new Hand(random, 0.7, 1.5, swayDeg, swayDeg == 0 ? 0 : 0.2, 0);
                    ArSteady steady = new ArSteady();
                    double t = 0;
                    double worstShift = 0;
                    double atLimit = 0;
                    double back = -1;
                    while (t < 8) {
                        double dt = (0.8 + 0.4 * random.nextDouble()) / fps;
                        t += dt;
                        double yaw = 0.3 + rate * Math.max(0, Math.min(t, 3) - 1);
                        double[] real = yawPitch(yaw + hand.at(0, t), -0.1 + hand.at(1, t));
                        double[] smooth = steady.update(real, (long) (t * 1e9));
                        double[] shift = ArSteady.shift(real, smooth, MODEL, 90);
                        worstShift = Math.max(worstShift, Math.max(Math.abs(shift[0]), Math.abs(shift[1])));
                        double room = Math.tan(ArSteady.MAX_LAG_RAD);
                        if (ArSteady.lagShare(smooth, real, room, room) >= 0.98) {
                            atLimit += dt;
                        }
                        double calm = ArSteady.angle(yawPitch(yaw, -0.1), smooth);
                        if (swayDeg == 0 && t > 3 && back < 0 && calm < 0.25 * ArSteady.MAX_LAG_RAD) {
                            back = t - 3;
                        }
                    }
                    String name = "pan " + rate + " rad/s at " + fps + " fps" + (swayDeg == 0 ? "" : " with shake");
                    expect(name + ": the shift stays inside the margin (" + worstShift + ")", true, worstShift <= ArSteady.MARGIN);
                    expect(name + ": at the lag limit at most 0.3 s (" + atLimit + " s)", true, atLimit <= 0.3);
                    if (swayDeg == 0) {
                        expect(name + ": back on the real direction within 3 s (" + back + " s)", true, back >= 0 && back <= 3);
                    }
                }
            }
        }
    }

    private static void shiftFollowsTheRotationForEveryTurn() {
        double[] still = yawPitch(0.2, 0.1);
        for (int turn : TURNS) {
            double[] none = ArSteady.shift(still, still, MODEL, turn);
            near("turn " + turn + " no difference, no shift across", 0, none[0]);
            near("turn " + turn + " no difference, no shift down", 0, none[1]);
            double angle = Math.toRadians(1);
            double[] real = ArSteady.multiply(still, yawPitch(-angle, 0));
            double[] shift = ArSteady.shift(real, still, MODEL, turn);
            double[] moved = ArMath.sensorToUpright(MODEL.cx + MODEL.fx * Math.tan(angle), MODEL.cy, turn);
            double[] centre = ArMath.sensorToUpright(MODEL.cx, MODEL.cy, turn);
            near("turn " + turn + " yawed right: shift across", moved[0] - centre[0], shift[0]);
            near("turn " + turn + " yawed right: shift down", moved[1] - centre[1], shift[1]);
        }
        double[] shift = ArSteady.shift(ArSteady.multiply(still, yawPitch(-0.01, 0)), still, MODEL, 0);
        expect("yawed right, the picture is drawn further right (sensor turn 0)", true, shift[0] > 0);
    }

    // A world point drawn through the steadied fit lands where it would without the shake (to first order).
    private static void steadiedWorldPointStaysPut() {
        double[] still = yawPitch(0, 0);
        int turn = 90;
        int[] picture = GlGeometry.uprightSize(640, 480, turn);
        float[] window = {0f, 0f, 1f, 1f};
        double[][] worldPoints = {{0, 0, -3}, {0.6, 0.4, -3}};
        for (double[] w : worldPoints) {
            float[] world = {(float) w[0], (float) w[1], (float) w[2]};
            float[] calm = screenOf(world, still, still, turn, picture, window);
            double[] shaken = ArSteady.multiply(still, yawPitch(Math.toRadians(0.8), Math.toRadians(-0.6)));
            float[] steadied = screenOf(world, shaken, still, turn, picture, window);
            float[] unsteadied = screenOf(world, shaken, shaken, turn, picture, window);
            double error = Math.hypot(steadied[0] - calm[0], steadied[1] - calm[1]);
            double without = Math.hypot(unsteadied[0] - calm[0], unsteadied[1] - calm[1]);
            expect("point " + w[0] + "," + w[1] + ": steadied it moves under a tenth of the shake (" + error + " of " + without + " px)", true, error < without / 10);
        }
    }

    private static float[] screenOf(float[] world, double[] real, double[] smooth, int turn, int[] picture, float[] window) {
        float[] pose = poseOf(real);
        double[] sensor = ArMath.project(world, MODEL, pose);
        double[] upright = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
        float[] steady = ArSteady.steady(ArSteady.shift(real, smooth, MODEL, turn), window);
        PictureFit fit = PictureFit.shown(1080, 1440, 0, picture[0], picture[1], window, 1f, steady);
        return new float[] {fit.x((float) upright[0]), fit.y((float) upright[1])};
    }

    private static float[] poseOf(double[] q) {
        double[] x = ArSteady.rotate(q, new double[] {1, 0, 0});
        double[] y = ArSteady.rotate(q, new double[] {0, 1, 0});
        double[] z = ArSteady.rotate(q, new double[] {0, 0, 1});
        return new float[] {(float) x[0], (float) x[1], (float) x[2], 0, (float) y[0], (float) y[1], (float) y[2], 0,
            (float) z[0], (float) z[1], (float) z[2], 0, 0, 0, 0, 1};
    }

    private static void cropMarginCoversThePane() {
        near("crop zoom from the margin", 1 / (1 - 2 * ArSteady.MARGIN), ArSteady.CROP_ZOOM);
        expect("margin about 5 to 10 percent a side", true, ArSteady.MARGIN >= 0.05 && ArSteady.MARGIN <= 0.10);
        float[][] windows = {{0f, 0f, 1f, 1f}, {0f, 0.125f, 1f, 0.875f}, {0.125f, 0f, 0.875f, 1f}};
        int[][] views = {{1080, 1440}, {2400, 1080}, {1080, 2400}};
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            for (float[] window : windows) {
                float[] clamped = ArSteady.steady(new double[] {1, -1}, window);
                near("turn " + turn + " shift cut to the margin across", ArSteady.MARGIN * (window[2] - window[0]), clamped[0]);
                near("turn " + turn + " shift cut to the margin down", -ArSteady.MARGIN * (window[3] - window[1]), clamped[1]);
                for (int[] view : views) {
                    for (double[] corner : new double[][] {{1, 1}, {-1, -1}, {1, -1}, {-1, 1}}) {
                        float[] steady = ArSteady.steady(corner, window);
                        PictureFit fit = PictureFit.shown(view[0], view[1], 0, picture[0], picture[1], window, 1f, steady);
                        boolean covers = fit.x(window[0]) <= 0.5f && fit.y(window[1]) <= 0.5f && fit.x(window[2]) >= view[0] - 0.5f && fit.y(window[3]) >= view[1] - 0.5f;
                        expect("turn " + turn + " view " + view[0] + "x" + view[1] + " window " + window[1] + " shift " + corner[0] + "," + corner[1] + ": no edge shows", true, covers);
                    }
                }
            }
        }
    }

    private static final float[] PORTRAIT_WINDOW = {0.125f, 0f, 0.875f, 1f};
    private static final float[] LANDSCAPE_WINDOW = {0f, 0.125f, 1f, 0.875f};

    private static float[] windowFor(int turn) {
        return turn % 180 == 90 ? PORTRAIT_WINDOW : LANDSCAPE_WINDOW;
    }

    private static int[] viewFor(int turn, int across, int down) {
        return turn % 180 == 90 ? new int[] {across, down} : new int[] {down, across};
    }

    private static boolean covers(PictureFit fit, float[] window, int[] view) {
        return fit.x(window[0]) <= 0.5f && fit.y(window[1]) <= 0.5f && fit.x(window[2]) >= view[0] - 0.5f && fit.y(window[3]) >= view[1] - 0.5f;
    }

    // The room is how far the drawn window reaches past the pane: the phone's chat pane (1080 wide, half the page high)
    // and full screen, every turn (the 640x480 image and 1920x1080 texture share the window ARCore gives), digital zoom.
    private static void roomFollowsThePane() {
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            float[] window = windowFor(turn);
            boolean sideways = turn % 180 == 90;
            int[] chat = viewFor(turn, 1080, 1136);
            double[] chatRoom = ArSteady.room(chat[0], chat[1], picture[0], picture[1], window, 1f);
            double tight = 0.75 * ArSteady.MARGIN / (1 - 2 * ArSteady.MARGIN) * (1 - 2 * ArSteady.MARGIN);
            near("turn " + turn + " chat pane: the tight way MARGIN of the window", tight, sideways ? chatRoom[0] : chatRoom[1]);
            expect("turn " + turn + " chat pane: the pane cuts the window the other way, over three times the room (" + (sideways ? chatRoom[1] : chatRoom[0]) + ")", true,
                (sideways ? chatRoom[1] : chatRoom[0]) > 3 * ArSteady.MARGIN);
            PictureFit chatFit = PictureFit.shown(chat[0], chat[1], 0, picture[0], picture[1], window, 1f, new float[] {0, 0, (float) ArSteady.CROP_ZOOM});
            double acrossPx = (sideways ? chatRoom[0] * chatFit.width : chatRoom[1] * chatFit.height);
            near("turn " + turn + " chat pane: about 103 px the tight way", 102.857, acrossPx);
            int[] full = viewFor(turn, 1080, 2400);
            double[] fullRoom = ArSteady.room(full[0], full[1], picture[0], picture[1], window, 1f);
            near("turn " + turn + " full screen: the long way MARGIN of the window", ArSteady.MARGIN, sideways ? fullRoom[1] : fullRoom[0]);
            expect("turn " + turn + " full screen: the short way more than the fixed limit", true, (sideways ? fullRoom[0] : fullRoom[1]) > 0.75 * ArSteady.MARGIN + 0.01);
            double[] zoomed = ArSteady.room(chat[0], chat[1], picture[0], picture[1], window, 2f);
            double zoomedTight = 0.75 * (1 - 1 / (2 * ArSteady.CROP_ZOOM)) / 2;
            near("turn " + turn + " chat pane zoomed 2x: the tight way grows with the zoom", zoomedTight, sideways ? zoomed[0] : zoomed[1]);
            double[] tan = ArSteady.tanRoom(chatRoom, MODEL, turn);
            near("turn " + turn + ": sensor x room from " + (sideways ? "down" : "across"), (sideways ? chatRoom[1] : chatRoom[0]) / MODEL.fx, tan[0]);
            near("turn " + turn + ": sensor y room from " + (sideways ? "across" : "down"), (sideways ? chatRoom[0] : chatRoom[1]) / MODEL.fy, tan[1]);
            for (int[] view : new int[][] {chat, full, {1080, 1080}, {700, 1500}}) {
                for (float zoom : new float[] {1f, 1.1f, 2f}) {
                    double[] room = ArSteady.room(view[0], view[1], picture[0], picture[1], window, zoom);
                    for (double[] corner : new double[][] {{1, 1}, {-1, -1}, {1, -1}, {-1, 1}}) {
                        String name = "turn " + turn + " view " + view[0] + "x" + view[1] + " zoom " + zoom + " shift " + corner[0] + "," + corner[1];
                        float[] steady = ArSteady.steadyWithin(corner, room);
                        expect(name + ": the shift is cut to the room", true, Math.abs(steady[0]) <= room[0] + 1e-6 && Math.abs(steady[1]) <= room[1] + 1e-6);
                        expect(name + ": no edge shows", true, covers(PictureFit.shown(view[0], view[1], 0, picture[0], picture[1], window, zoom, steady), window, view));
                        float[] past = {(float) (corner[0] * (room[0] + 0.002)), (float) (corner[1] * (room[1] + 0.002)), (float) ArSteady.CROP_ZOOM};
                        expect(name + ": the room is all there is (a bit past it an edge shows)", false,
                            covers(PictureFit.shown(view[0], view[1], 0, picture[0], picture[1], window, zoom, past), window, view));
                    }
                }
            }
        }
        double[] a = {0.06, 0.3};
        double[] b = {0.1, 0.08};
        double[] tighter = ArSteady.tighter(ArSteady.tighter(null, a), b);
        near("the tightest pane decides across", 0.06, tighter[0]);
        near("the tightest pane decides down", 0.08, tighter[1]);
        near("no pane: MARGIN of the window across", 0.75 * ArSteady.MARGIN, ArSteady.defaultRoom(PORTRAIT_WINDOW)[0]);
        near("no pane: MARGIN of the window down", ArSteady.MARGIN, ArSteady.defaultRoom(PORTRAIT_WINDOW)[1]);
    }

    // A loose hold (also slowly drifting or with body sway) in the chat pane, as ArShake measures it: the fixed limit
    // (the filter's 0.075 rad, the shift cut to MARGIN of the window) against the room the pane leaves. Every frame the
    // shift stays in the room and no edge shows.
    private static double[] paneCut(boolean roomAware, double fps, int turn, int[] view, float zoom, double drift, double bodyDeg) {
        int[] picture = GlGeometry.uprightSize(640, 480, turn);
        float[] window = windowFor(turn);
        double[] room = ArSteady.room(view[0], view[1], picture[0], picture[1], window, zoom);
        double[] tan = ArSteady.tanRoom(room, MODEL, turn);
        PictureFit still = PictureFit.shown(view[0], view[1], 0, picture[0], picture[1], window, zoom, new float[] {0, 0, (float) ArSteady.CROP_ZOOM});
        double raw = 0;
        double shown = 0;
        boolean inside = true;
        for (int seed = 1; seed <= 12; seed++) {
            Random random = new Random(seed);
            Hand hand = new Hand(random, 0.7, 1.5, 3, 0.2, 1);
            ArShake shake = new ArShake();
            shake.scale(still.width, still.height);
            ArSteady steady = new ArSteady();
            double t = 0;
            for (int frame = 0; t < 12; frame++) {
                t += (0.8 + 0.4 * random.nextDouble()) / fps;
                long nanos = (long) (t * 1e9);
                double body = Math.toRadians(bodyDeg) * Math.sin(2 * Math.PI * 0.15 * t + seed);
                double[] real = yawPitch(0.3 + hand.at(0, t) + 0.5 * body, -0.1 + hand.at(1, t) + drift * t + body);
                float[] applied = roomAware
                    ? ArSteady.steadyWithin(ArSteady.shift(real, steady.update(real, nanos, tan[0], tan[1]), MODEL, turn), room)
                    : ArSteady.steady(ArSteady.shift(real, steady.update(real, nanos), MODEL, turn), window);
                if (roomAware && frame % 7 == 0) {
                    inside &= Math.abs(applied[0]) <= room[0] + 1e-6 && Math.abs(applied[1]) <= room[1] + 1e-6
                        && covers(PictureFit.shown(view[0], view[1], 0, picture[0], picture[1], window, zoom, applied), window, view);
                }
                shake.add(real[0], real[1], real[2], real[3], applied[0], applied[1], room[0], room[1], MODEL, turn, nanos);
                if (frame == 2 * (int) fps) {
                    shake.take();
                }
            }
            ArShake.Reading reading = shake.take();
            raw += reading.rawPx;
            shown += reading.steadyPx;
        }
        return new double[] {100 * (1 - shown / raw), inside ? 1 : 0};
    }

    private static void chatPaneCutsMoreThanTheFixedLimit() {
        double[][] holds = {{0, 0}, {0.04, 0}, {0, 6}};
        String[] names = {"loose hold", "loose hold drifting 0.04 rad/s", "loose hold with body sway"};
        for (int turn : new int[] {90, 0}) {
            int[] chat = viewFor(turn, 1080, 1136);
            double fixedSum = 0;
            double roomSum = 0;
            double zoomedSum = 0;
            for (double fps : new double[] {10, 30}) {
                for (int i = 0; i < holds.length; i++) {
                    double fixed = paneCut(false, fps, turn, chat, 1f, holds[i][0], holds[i][1])[0];
                    double[] aware = paneCut(true, fps, turn, chat, 1f, holds[i][0], holds[i][1]);
                    double zoomed = paneCut(true, fps, turn, chat, 1.1f, holds[i][0], holds[i][1])[0];
                    String name = "turn " + turn + " chat pane " + fps + " fps " + names[i];
                    expect(name + ": the shift never leaves the room, no edge", 1.0, aware[1]);
                    expect(name + ": not worse than the fixed limit (" + Math.round(aware[0]) + "% against " + Math.round(fixed) + "%)", true, aware[0] >= fixed - 0.5);
                    fixedSum += fixed;
                    roomSum += aware[0];
                    zoomedSum += zoomed;
                }
            }
            int cases = 2 * holds.length;
            System.out.println(String.format(java.util.Locale.ROOT, "turn %d chat pane mean cut: fixed limit %.1f%%, room %.1f%%, room zoomed 1.1x %.1f%%",
                turn, fixedSum / cases, roomSum / cases, zoomedSum / cases));
            expect("turn " + turn + " chat pane: the room cuts more on average", true, roomSum > fixedSum + cases);
            expect("turn " + turn + " chat pane zoomed 1.1x: the room it adds cuts clearly more", true, zoomedSum > fixedSum + 5 * cases);
        }
    }

    // Pans in the chat pane with a loose hold's shake: the shift stays in the room, the lag sits at the filter's limit
    // for at most 0.3 s, the shift is at the edge (the picture moving one to one) no longer than with the fixed limit,
    // and after a still pan the smoothed direction is back within 3 s.
    private static void pansFollowInsideTheChatPaneRoom() {
        int turn = 90;
        int[] picture = GlGeometry.uprightSize(640, 480, turn);
        double[] room = ArSteady.room(1080, 1136, picture[0], picture[1], PORTRAIT_WINDOW, 1f);
        double[] tan = ArSteady.tanRoom(room, MODEL, turn);
        double cap = Math.tan(ArSteady.MAX_ROOM_RAD);
        double limitX = Math.min(cap, ArSteady.ROOM_OVERSHOOT * tan[0]);
        double limitY = Math.min(cap, ArSteady.ROOM_OVERSHOOT * tan[1]);
        for (double fps : new double[] {10, 30}) {
            for (double rate : new double[] {0.1, 0.3, 1.0}) {
                for (boolean across : new boolean[] {true, false}) {
                    for (double swayDeg : new double[] {0, 3}) {
                        double[] edge = new double[2];
                        double atLimit = 0;
                        double back = -1;
                        boolean inside = true;
                        for (int mode = 0; mode < 2; mode++) {
                            boolean roomAware = mode == 1;
                            Random random = new Random(5);
                            Hand hand = new Hand(random, 0.7, 1.5, swayDeg, swayDeg == 0 ? 0 : 0.2, 0);
                            ArSteady steady = new ArSteady();
                            double t = 0;
                            while (t < 8) {
                                double dt = (0.8 + 0.4 * random.nextDouble()) / fps;
                                t += dt;
                                double pan = rate * Math.max(0, Math.min(t, 3) - 1);
                                double yaw = 0.3 + (across ? 0 : pan);
                                double pitch = -0.1 + (across ? pan : 0);
                                double[] real = yawPitch(yaw + hand.at(0, t), pitch + hand.at(1, t));
                                double[] smooth = roomAware ? steady.update(real, (long) (t * 1e9), tan[0], tan[1]) : steady.update(real, (long) (t * 1e9));
                                double[] shift = ArSteady.shift(real, smooth, MODEL, turn);
                                float[] applied = roomAware ? ArSteady.steadyWithin(shift, room) : ArSteady.steady(shift, PORTRAIT_WINDOW);
                                double[] limit = roomAware ? room : ArSteady.defaultRoom(PORTRAIT_WINDOW);
                                if (Math.abs(applied[0]) >= 0.999 * limit[0] || Math.abs(applied[1]) >= 0.999 * limit[1]) {
                                    edge[mode] += dt;
                                }
                                if (!roomAware) {
                                    continue;
                                }
                                inside &= Math.abs(applied[0]) <= room[0] + 1e-6 && Math.abs(applied[1]) <= room[1] + 1e-6;
                                if (ArSteady.lagShare(smooth, real, limitX, limitY) >= 0.98) {
                                    atLimit += dt;
                                }
                                if (swayDeg == 0 && t > 3 && back < 0 && ArSteady.angle(yawPitch(yaw, pitch), smooth) < 0.25 * Math.atan(Math.min(tan[0], tan[1]))) {
                                    back = t - 3;
                                }
                            }
                        }
                        String name = "chat pane pan " + (across ? "across " : "down ") + rate + " rad/s at " + fps + " fps" + (swayDeg == 0 ? "" : " with shake");
                        expect(name + ": the shift stays in the room", true, inside);
                        expect(name + ": at the filter's limit at most 0.3 s (" + atLimit + " s)", true, atLimit <= 0.3);
                        expect(name + ": at the edge no longer than with the fixed limit (" + edge[1] + " s against " + edge[0] + " s)", true, edge[1] <= edge[0] + 0.15);
                        if (swayDeg == 0) {
                            expect(name + ": back on the real direction within 3 s (" + back + " s)", true, back >= 0 && back <= 3);
                        }
                    }
                }
            }
        }
    }

    // A tap at a screen point, through the steadied fit, places a world point that is drawn at the same screen point;
    // its depth image share is the tapped sensor point inside the 16:9 texture's crop.
    private static void tapPlaceDrawRoundTrip() {
        float[] window = {0f, 0.125f, 1f, 0.875f};
        double[] real = yawPitch(0.25, -0.15);
        double[] smooth = yawPitch(0.255, -0.147);
        float[] pose = poseOf(real);
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            for (float zoom : new float[] {1f, 2f}) {
                float[] steady = ArSteady.steady(ArSteady.shift(real, smooth, MODEL, turn), window);
                PictureFit fit = PictureFit.shown(1080, 2000, 0, picture[0], picture[1], window, zoom, steady);
                float tapX = 700;
                float tapY = 1300;
                double[] sensor = ArMath.uprightToSensor(fit.across(tapX), fit.down(tapY), turn);
                float[] feet = ArMath.unproject(sensor[0], sensor[1], 2.0, MODEL, pose);
                double[] back = ArMath.project(feet, MODEL, pose);
                double[] upright = ArMath.sensorToUpright(back[0], back[1], turn);
                String name = "turn " + turn + " zoom " + zoom;
                near(name + " drawn at the tap x", tapX, fit.x((float) upright[0]));
                near(name + " drawn at the tap y", tapY, fit.y((float) upright[1]));
                float[] depthUv = ArOcclusion.depthUv(new float[] {tapX, tapY}, fit, turn, WIDE_TEXTURE);
                near(name + " depth share x", sensor[0], depthUv[0]);
                near(name + " depth share y", (sensor[1] - 0.125) / 0.75, depthUv[1]);
            }
        }
        PreviewFrame frame = PreviewFrame.drawnByGpu(480, 640, 90, window, new float[] {0.01f, -0.02f, (float) ArSteady.CROP_ZOOM});
        PictureFit paneFit = frame.fitIn(1080, 1440, 0, 1.5f);
        PictureFit glFit = PictureFit.shown(1080, 1440, 0, 480, 640, window, 1.5f, new float[] {0.01f, -0.02f, (float) ArSteady.CROP_ZOOM});
        near("pane and GL use one steadied fit, left", glFit.left, paneFit.left);
        near("pane and GL use one steadied fit, top", glFit.top, paneFit.top);
        near("pane and GL use one steadied fit, width", glFit.width, paneFit.width);
        expect("a new shift is not a new shape (draw shapes stay)", true,
            frame.sameShape(PreviewFrame.drawnByGpu(480, 640, 90, window, new float[] {-0.03f, 0.02f, (float) ArSteady.CROP_ZOOM})));
        PictureFit plain = PictureFit.shown(1080, 1440, 0, 480, 640, window, 1f);
        PictureFit none = PictureFit.shown(1080, 1440, 0, 480, 640, window, 1f, null);
        near("off: the fit is unchanged", plain.left, none.left);
        near("off: the fit is unchanged, width", plain.width, none.width);
    }

    private static void settingsAndWiring() {
        expect("default on", true, ArDrawSettings.STEADY_DEFAULT);
        expect("stored key", "ar_steady", ArDrawSettings.STEADY_KEY);
        expect("processor drawing never steadies", false, ArDrawSettings.steadies(false, true));
        expect("graphics chip with the switch steadies", true, ArDrawSettings.steadies(true, true));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config command", true, voice.contains("} else if (trimmed.startsWith(\"config ar-steady \")) {"));
        expect("config tells the camera", true, body(voice, "private void setArSteady(").contains("CameraService.arDrawChanged();"));
        expect("status ar_steady", true, voice.contains("builder.put(\"ar_steady\", ArDrawSettings.steadyOn(this));"));
        expect("camera passes the switch on at once", true, body(read("src/local/pcphone/CameraService.java"), "static void arDrawChanged()").contains("vision.steady(ArDrawSettings.steadyOn(service));"));
        expect("npc status fields", true, read("src/local/pcphone/NpcCommand.java").contains("\"ar_steadying\""));
        String settings = read("src/local/pcphone/SettingsActivity.java");
        expect("switch title", true, settings.contains("\"Steady picture in AR\""));
        expect("small print says graphics chip only", true, settings.contains("AR_STEADY_NOTE = \"Only while AR is drawn with the graphics chip."));
        expect("switch row with default on", true, settings.contains("noteSwitchRow(AR_STEADY_TITLE, stored.getBoolean(ArDrawSettings.STEADY_KEY, ArDrawSettings.STEADY_DEFAULT), \"config ar-steady \", AR_STEADY_NOTE)"));
        String vision = read("src/local/pcphone/ArVision.java");
        String steadyFor = body(vision, "private float[] steadyFor(");
        expect("steady only with GL and the switch", true, steadyFor.contains("ArDrawSettings.steadies(gpu, steadyWanted)"));
        expect("not tracking: crop kept, no shift", true, steadyFor.contains("ArSteady.steadyWithin(new double[] {0, 0}, steadyRoom)"));
        expect("smoothed from ARCore's rotation", true, steadyFor.contains("steadyFilter.update(real, timestampNs, tanRoom[0], tanRoom[1])") && steadyFor.contains("pose.qx(), pose.qy(), pose.qz(), pose.qw()"));
        expect("room measured on every frame, on or off", true, steadyFor.indexOf("steadyRoom = shownRoom();") < steadyFor.indexOf("if (!on)"));
        expect("filter room from the panes' room", true, steadyFor.contains("ArSteady.tanRoom(steadyRoom, model, shownTurn)"));
        expect("shift cut to the panes' room", true, steadyFor.contains("ArSteady.steadyWithin(ArSteady.shift(real, smooth, model, shownTurn), steadyRoom)"));
        String shownRoom = body(vision, "private double[] shownRoom(");
        expect("room from every drawn pane, its size and zoom", true, shownRoom.contains("ArSteady.room(screen.width, screen.height, size[0], size[1], window, screen.zoom)") && shownRoom.contains("screen.drawable()"));
        expect("the tightest pane decides", true, shownRoom.contains("ArSteady.tighter("));
        expect("no pane: MARGIN of the window", true, shownRoom.contains("ArSteady.defaultRoom(window)"));
        String draw = body(vision, "private void drawGpu(");
        expect("GL draws with the steady picture", true, draw.contains("renderer.draw(figures, tracking, size[0], size[1], window, shownTurn, steadyNow, pose, model);"));
        expect("panes get the same steady picture", true, body(vision, "private void publishGpu(").contains("steadyNow"));
        expect("CPU picture path unsteadied", false, body(vision, "private void publish(").contains("steady"));
        expect("GL off ends the steady picture", true, body(vision, "private void gpuOff(").contains("steadyNow = null;"));
        expect("pane fit is the steadied fit", true, body(read("src/local/pcphone/PreviewFrame.java"), "static final class Gpu ").contains("window, zoom, steady)"));
        expect("GL fit is the steadied fit", true, read("src/local/pcphone/ArGlRenderer.java").contains("PictureFit.shown(width, height, 0, pictureWidth, pictureHeight, shown, screen.zoom, steady)"));
        expect("client usage", true, read("client/pcphone.js").contains("ar-steady on|off") && read("client/pcphone.js").contains("camera-steady on|off"));
        String readme = read("README.md");
        expect("README steady picture", true, readme.contains("Steady picture in AR") && readme.contains("`pcphone config ar-steady on|off`") && readme.contains("`pcphone config camera-steady on|off`"));
    }

    private static void cameraTwoStabilization() {
        expect("API 33 with preview stabilization listed", CameraSteady.PREVIEW, CameraSteady.videoMode(33, new int[] {0, 1, 2}));
        expect("API 34 with preview stabilization listed", CameraSteady.PREVIEW, CameraSteady.videoMode(34, new int[] {0, 2}));
        expect("API 32 falls back to video stabilization", CameraSteady.VIDEO, CameraSteady.videoMode(32, new int[] {0, 1, 2}));
        expect("only video stabilization listed", CameraSteady.VIDEO, CameraSteady.videoMode(34, new int[] {0, 1}));
        expect("nothing listed", CameraSteady.OFF, CameraSteady.videoMode(34, new int[] {0}));
        expect("no list", CameraSteady.OFF, CameraSteady.videoMode(34, null));
        expect("optical when no digital mode", CameraSteady.OPTICAL_ON, CameraSteady.opticalMode(CameraSteady.OFF, new int[] {0, 1}));
        expect("no optical with a digital mode (Android advises not both)", CameraSteady.OPTICAL_OFF, CameraSteady.opticalMode(CameraSteady.PREVIEW, new int[] {0, 1}));
        expect("no optical lens", CameraSteady.OPTICAL_OFF, CameraSteady.opticalMode(CameraSteady.OFF, new int[] {0}));
        expect("described preview", "preview", CameraSteady.describe(CameraSteady.PREVIEW, CameraSteady.OPTICAL_OFF));
        expect("described optical", "optical", CameraSteady.describe(CameraSteady.OFF, CameraSteady.OPTICAL_ON));
        expect("described off", "off", CameraSteady.describe(CameraSteady.OFF, CameraSteady.OPTICAL_OFF));
        expect("constant: preview stabilization is mode 2", 2, CameraSteady.PREVIEW);
        expect("default on", true, CameraSteady.DEFAULT);
        String live = read("src/local/pcphone/LiveCamera.java");
        expect("chosen when the camera opens", true, body(live, "private void openBackCamera(").contains("steady = CameraSteady.of(characteristics, CameraSteady.on(context));"));
        expect("logged with what the camera offers", true, body(live, "private void openBackCamera(").contains("\"camera stabilization \" + steady.describe()"));
        expect("preview request stabilized", true, body(live, "private CaptureRequest.Builder previewRequest()").contains("steady.applyTo(preview);"));
        expect("still request stabilized alike (same field of view)", true, body(live, "private void requestStill()").contains("steady.applyTo(still);"));
        String steady = read("src/local/pcphone/CameraSteady.java");
        expect("request keys", true, steady.contains("CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, video") && steady.contains("CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, optical"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config camera-steady", true, voice.contains("} else if (trimmed.startsWith(\"config camera-steady \")) {"));
        expect("status shows what was applied", true, voice.contains("builder.put(\"camera_stabilization\", CameraSteady.applied);"));
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (!(Math.abs(wanted - actual) <= CLOSE * Math.max(1, Math.abs(wanted)))) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, at + 1);
                }
            }
        }
        return source.substring(start);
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
