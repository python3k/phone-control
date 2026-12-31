package local.pcphone;

import java.util.Locale;

// The whole body moved by the AI or the user (user, 2026-12-31: npc root, and Pose mode's hips handle): lowered (a
// share of its height), shifted (sideways x and forward z, shares of its height), tilted (forward and to its left,
// degrees, about its hips) and turned (to its left, degrees, about the vertical), all in the figure frame, on top of
// what the clip does, each fading to its target over a fade time. Applied to the hips (NpcRootMover). The feet that
// stand stay planted meanwhile (NpcContacts: the root's first move plants them). One job: the root's offsets.
// Plain Java.
final class NpcRootControl {

    static final int LOWER = 0;
    static final int SHIFT_X = 1;
    static final int SHIFT_Z = 2;
    static final int TILT_FORWARD = 3;
    static final int TILT_SIDE = 4;
    static final int TURN = 5;
    static final int COUNT = 6;
    static final double MAX_LOWER = 0.9;
    static final double MAX_SHIFT = 3;

    private final double[] target = new double[COUNT];
    private final double[] shown = new double[COUNT];
    private double fade;

    // Any offset set (or still fading back to none).
    boolean active() {
        for (int i = 0; i < COUNT; i++) {
            if (Math.abs(target[i]) > 1e-9 || Math.abs(shown[i]) > 1e-9) {
                return true;
            }
        }
        return false;
    }

    double[] target() {
        return target.clone();
    }

    // Sets one offset (or several, from start on) towards which the shown ones move over fade seconds.
    void set(int which, double value, double fadeSeconds) {
        target[which] = clamp(which, value);
        fade = fadeSeconds;
    }

    void setAll(double[] values, double fadeSeconds) {
        for (int i = 0; i < COUNT; i++) {
            target[i] = clamp(i, values[i]);
        }
        fade = fadeSeconds;
    }

    // At once, no fade (a drag of the hips handle, a sequence's sample).
    void jump(double[] values) {
        setAll(values, 0);
        System.arraycopy(target, 0, shown, 0, COUNT);
    }

    void advance(double dt) {
        double k = fade <= 0 ? 1 : Math.min(1, dt / fade);
        for (int i = 0; i < COUNT; i++) {
            shown[i] += (target[i] - shown[i]) * k;
            if (Math.abs(target[i] - shown[i]) < 1e-6) {
                shown[i] = target[i];
            }
        }
    }

    boolean fading() {
        for (int i = 0; i < COUNT; i++) {
            if (shown[i] != target[i]) {
                return true;
            }
        }
        return false;
    }

    // The shown offsets moved into the pose's hips.
    void apply(NpcPose pose, int hips, NpcFigureAxes axes) {
        if (hips < 0 || !active()) {
            return;
        }
        double[] turn = NpcPose.axisAngle(axes.y, Math.toRadians(shown[TURN]));
        double[] forward = NpcPose.axisAngle(axes.x, Math.toRadians(shown[TILT_FORWARD]));
        double[] side = NpcPose.axisAngle(new double[] {-axes.z[0], -axes.z[1], -axes.z[2]}, Math.toRadians(shown[TILT_SIDE]));
        double[] rotation = NpcPose.multiply(turn, NpcPose.multiply(forward, side));
        NpcRootMover.move(pose, hips, axes.offset(shown[SHIFT_X], -shown[LOWER], shown[SHIFT_Z]), rotation);
    }

    String json() {
        return String.format(Locale.ROOT, "{\"lower\":%.3f,\"shift\":[%.3f,%.3f],\"tilt\":[%.1f,%.1f],\"turn\":%.1f}", target[LOWER], target[SHIFT_X],
            target[SHIFT_Z], target[TILT_FORWARD], target[TILT_SIDE], target[TURN]);
    }

    private static double clamp(int which, double value) {
        switch (which) {
            case LOWER:
                return Math.max(-0.2, Math.min(MAX_LOWER, value));
            case SHIFT_X:
            case SHIFT_Z:
                return Math.max(-MAX_SHIFT, Math.min(MAX_SHIFT, value));
            default:
                double d = value % 360;
                return d > 180 ? d - 360 : d < -180 ? d + 360 : d;
        }
    }
}
