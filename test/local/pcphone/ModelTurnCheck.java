package local.pcphone;

import java.util.Locale;

// A sideways drag turns the figure level as it is seen, whatever way up it is (user, 2027-01-01): checked with the
// view's own projection (NpcFrame.screen). Plain Java.
public final class ModelTurnCheck {

    private static final int W = 1080;
    private static final int H = 2400;
    private static final double REACH = 0.3;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        // {azimuth, elevation, roll}, the axis that stands upright on the screen
        double[][] starts = {{0, 0, 0, 1}, {40, 20, 0, 1}, {200, -45, 0, 1}, {206, -83, 13, 2}, {0, -83, 0, 2}, {90, 85, 0, 0}, {0, 90, 0, 2}, {0, -90, 20, 2},
            {0, 0, 90, 0}, {30, 0, 270, 2}, {10, 170, 0, 1}, {0, 0, 180, 1}, {0, 10, 13, 1}};
        for (double[] s : starts) {
            for (int way : new int[] {1, -1}) {
                sideways(s, way);
            }
            upDown(s);
        }
        sameEverywhere();
        standingAsBefore();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static ModelTurn at(double[] s) {
        ModelTurn t = new ModelTurn();
        t.azimuth = s[0];
        t.elevation = s[1];
        t.roll = s[2];
        t.grip();
        return t;
    }

    // Where a point of the figure, from its middle, is seen: right, up, towards the viewer.
    private static double[] see(ModelTurn t, double x, double y, double z) {
        NpcFrame.ModelTurnState v = NpcFrame.ModelTurnState.of(t);
        double k = NpcFrame.pixelsPerUnit(REACH, t.elevation, W, H, t.zoom);
        double[] p = NpcFrame.screen(x, 0.5 + y, z, REACH, v, W, H);
        double[] c = NpcFrame.screen(0, 0.5, 0, REACH, v, W, H);
        return new double[] {(p[0] - c[0]) / k, (c[1] - p[1]) / k, p[2] - c[2]};
    }

    private static double[] axis(ModelTurn t, int k) {
        return see(t, k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0);
    }

    private static void sideways(double[] s, int way) {
        String name = String.format(Locale.ROOT, "from %.0f, %.0f, bank %.0f, swiped %s", s[0], s[1], s[2], way > 0 ? "right" : "left");
        ModelTurn t = at(s);
        int k = (int) s[3];
        double startLean = lean(axis(t, k));
        double startDepth = axis(t, k)[2];
        double biggest = 0;
        boolean follows = true;
        for (int i = 0; i < 108; i++) {
            double[][] before = {axis(t, 0), axis(t, 1), axis(t, 2)};
            t.drag(way * 10, 0, W, H);
            double near = 0;
            for (int a = 0; a < 3; a++) {
                double[] now = axis(t, a);
                biggest = Math.max(biggest, Math.hypot(Math.hypot(now[0] - before[a][0], now[1] - before[a][1]), now[2] - before[a][2]));
                // The side near the viewer goes with the finger.
                near += (now[0] - before[a][0]) * before[a][2];
            }
            follows &= near * way > 0;
        }
        double[] end = axis(t, k);
        expect(name + ": the upright line ends upright (" + Math.round(startLean) + " degrees off at first)", lean(end) < 0.01);
        expect(name + ": it leans towards the viewer as much as before", Math.abs(end[2] - startDepth) < 0.01);
        expect(name + ": the near side goes with the finger", follows);
        expect(name + ": no jump", biggest < Math.toRadians(3.34 * 2.1));
    }

    private static double lean(double[] v) {
        double off = Math.abs(Math.toDegrees(Math.atan2(v[0], v[1])));
        return Math.min(off, 180 - off);
    }

    private static void upDown(double[] s) {
        String name = String.format(Locale.ROOT, "from %.0f, %.0f, bank %.0f, swiped down", s[0], s[1], s[2]);
        ModelTurn t = at(s);
        double[][] before = {axis(t, 0), axis(t, 1), axis(t, 2)};
        for (int i = 0; i < 20; i++) {
            t.drag(0, 12, W, H);
        }
        double worst = 0;
        double near = 0;
        for (int a = 0; a < 3; a++) {
            double[] now = axis(t, a);
            worst = Math.max(worst, Math.abs(now[0] - before[a][0]));
            near += (now[1] - before[a][1]) * before[a][2];
        }
        expect(name + ": only tips over, nothing goes sideways", worst < 1e-6);
        expect(name + ": the near side goes down", near < 0);
    }

    // A swipe counts by its length, not by where it starts; there and back shows her as before.
    private static void sameEverywhere() {
        ModelTurn t = at(new double[] {0, -83, 0});
        double[] before = axis(t, 0);
        t.drag(200, 0, W, H);
        t.grip();
        t.drag(-200, 0, W, H);
        double[] after = axis(t, 0);
        expect("there and back: as before", Math.hypot(before[0] - after[0], before[1] - after[1]) < 1e-6);
    }

    private static void standingAsBefore() {
        ModelTurn t = at(new double[] {10, 20, 0});
        t.drag(108, 240, W, H);
        expect("standing: one tenth across is 36 degrees, one tenth down 18, no bank", Math.abs(t.azimuth - 334) < 1e-4 && Math.abs(t.elevation - 38) < 1e-4 && t.roll == 0);
    }

    private static void expect(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }
}
