package local.pcphone;

import java.util.ArrayList;
import java.util.List;

// The toes of each foot as one group (user, 2026-12-31): one shared bend at the ball of the foot, up to MAX_UP_DEG up
// (the toes stay on the floor while the heel comes up, as in a crouch or a step) and MAX_DOWN_DEG down, kept within each
// toe joint's limits. Automatic while the body is posed on the floor (NpcFreePose acting): when the ball of the foot is
// on the floor and the toes would point into it, they bend up until they lie along it (fully within a ball's height of
// its rest height, less and less up to twice that, so the target itself never jumps); otherwise they ease back to the
// clip. The bend follows its target as a critically damped spring (time constant SMOOTH_S): no jump in the angle nor in
// its speed. The group is the toes' role
// (NpcRoles.toes) and its siblings on the foot (rigs with one bone per toe). One job: the toe group. Plain Java.
final class NpcToeGroup {

    static final double MAX_UP_DEG = 65;
    static final double MAX_DOWN_DEG = 30;
    static final double SMOOTH_S = 0.08;

    private final GlbRig rig;
    private final int[] foot = new int[2];
    private final int[][] group = new int[2][];
    // The bone whose direction counts as the toes' (the role's) and its tip (its child, -1: along the foot).
    private final int[] lead = new int[2];
    private final int[] tip = new int[2];
    // [side][toe]: the bend-up axis in the toe's own rest frame.
    private final double[][][] axis = new double[2][][];
    private final double[] ballHeight = new double[2];
    // How far the toes point down at rest (degrees): the bend counts from there.
    private final double[] restPitch = new double[2];
    private final double[] target = new double[2];
    private final double[] shown = new double[2];
    private final double[] speed = new double[2];
    private final float[] world;

    NpcToeGroup(GlbRig rig) {
        this.rig = rig;
        this.world = new float[rig.nodeCount() * 16];
        NpcRoles roles = NpcRoles.of(rig);
        NpcPose rest = new NpcPose(rig);
        float[] w = rig.worlds(rest, new float[rig.nodeCount() * 16]);
        double[] up = roles.humanoid() ? new NpcRestFrame(rig, roles).up : new double[] {0, 1, 0};
        for (int s = 0; s < 2; s++) {
            int toes = roles.toes[s];
            foot[s] = roles.foot[s];
            lead[s] = toes;
            tip[s] = -1;
            if (toes < 0 || foot[s] < 0 || rig.parents[toes] != foot[s]) {
                group[s] = new int[0];
                axis[s] = new double[0][];
                continue;
            }
            List<Integer> members = new ArrayList<>();
            for (int n = 0; n < rig.nodeCount(); n++) {
                if (rig.parents[n] == foot[s] && (n == toes || rig.names[n].toLowerCase(java.util.Locale.ROOT).contains("toe"))) {
                    members.add(n);
                }
            }
            for (int n = 0; n < rig.nodeCount(); n++) {
                if (rig.parents[n] == toes) {
                    tip[s] = n;
                }
            }
            group[s] = new int[members.size()];
            axis[s] = new double[members.size()][];
            double[] d = direction(w, s);
            double[] bendUp = NpcTestMotion.unit(NpcTestMotion.cross(d, up));
            for (int i = 0; i < group[s].length; i++) {
                group[s][i] = members.get(i);
                axis[s][i] = bendUp == null ? null : NpcPose.rotate(NpcPose.conjugate(rest.worldRotation(group[s][i])), bendUp);
            }
            ballHeight[s] = 0;
        }
    }

    // The toes' direction now: from the ball to the toe's tip, or along the foot past the ball.
    private double[] direction(float[] w, int s) {
        double[] ball = NpcIk.position(w, lead[s]);
        double[] d = tip[s] >= 0 ? NpcIk.minus(NpcIk.position(w, tip[s]), ball) : NpcIk.minus(ball, NpcIk.position(w, foot[s]));
        double[] u = NpcTestMotion.unit(d);
        return u == null ? new double[] {0, 0, 1} : u;
    }

    boolean any() {
        return group[0].length > 0 || group[1].length > 0;
    }

    // How high the ball of each foot stands above the floor at rest (the floor's contact level), once the axes are known.
    void rest(NpcFigureAxes axes) {
        float[] w = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        for (int s = 0; s < 2; s++) {
            if (group[s].length > 0) {
                ballHeight[s] = axes.height(NpcIk.position(w, lead[s]));
                restPitch[s] = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -NpcIk.dot(direction(w, s), axes.y)))));
            }
        }
    }

    // The shown bend moved towards its target.
    void advance(double dt) {
        double omega = 1 / SMOOTH_S;
        for (int s = 0; s < 2; s++) {
            double h = Math.min(dt, 0.05);
            speed[s] += (omega * omega * (target[s] - shown[s]) - 2 * omega * speed[s]) * h;
            shown[s] += speed[s] * h;
            if (Math.abs(target[s] - shown[s]) < 0.01 && Math.abs(speed[s]) < 0.1) {
                shown[s] = target[s];
                speed[s] = 0;
            }
        }
    }

    boolean moving() {
        return shown[0] != target[0] || shown[1] != target[1] || speed[0] != 0 || speed[1] != 0;
    }

    // The bend wanted now (on, while the body is posed on the floor) and the shown bend put on the toes.
    void apply(NpcPose pose, NpcLimits limits, boolean[] locked, NpcFigureAxes axes, boolean on) {
        for (int s = 0; s < 2; s++) {
            if (group[s].length == 0) {
                continue;
            }
            target[s] = 0;
            if (on) {
                rig.worldsAlong(pose, tip[s] >= 0 ? tip[s] : lead[s], world);
                double height = axes.height(NpcIk.position(world, lead[s]));
                double slack = Math.max(0.01 * axes.scale, ballHeight[s]);
                double near = Math.max(0, Math.min(1, 2 - (height - ballHeight[s]) / slack));
                double down = -NpcIk.dot(direction(world, s), axes.y);
                double flat = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, down)))) - restPitch[s];
                target[s] = near * Math.max(0, Math.min(MAX_UP_DEG, flat));
            }
            if (Math.abs(shown[s]) < 1e-3) {
                continue;
            }
            for (int i = 0; i < group[s].length; i++) {
                int n = group[s][i];
                if (axis[s][i] == null || (locked != null && locked[n])) {
                    continue;
                }
                double[] q = {pose.r[n * 4], pose.r[n * 4 + 1], pose.r[n * 4 + 2], pose.r[n * 4 + 3]};
                double[] bent = NpcPose.multiply(q, NpcPose.axisAngle(axis[s][i], Math.toRadians(shown[s])));
                for (int k = 0; k < 4; k++) {
                    pose.r[n * 4 + k] = (float) bent[k];
                }
                limits.clamp(pose, n);
            }
        }
    }

    double[] shown() {
        return shown.clone();
    }
}
