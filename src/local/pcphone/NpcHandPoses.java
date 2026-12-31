package local.pcphone;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Hand poses (user, 2026-12-31): npc hand left|right relaxed|fist|point|grip|open [WEIGHT] [FADE] (off [FADE]) curls each finger
// joint (NpcRoles.fingers) by the pose's degrees about the axis it curls in about (NpcHandFrame), and spreads the first
// joints, over what the clip does, at a weight, fading over a fade time; several poses at once (a sequence moving from
// one to the next) blend by their weights. Each finger joint is then kept within its limits (hinges). No finger
// collisions or IK. By role. One job: the hand poses. Plain Java.
final class NpcHandPoses {

    static final String[] NAMES = {"relaxed", "fist", "point", "grip", "open"};
    // [pose][finger: thumb, index, middle, ring, little][curl of joint 0, 1, 2, spread of joint 0] in degrees.
    private static final double[][][] POSES = {
        {{5, 10, 10, 5}, {10, 15, 8, 0}, {15, 20, 10, 0}, {20, 25, 12, 0}, {25, 30, 15, 0}},
        {{30, 50, 60, 10}, {85, 100, 70, 0}, {85, 100, 70, 0}, {85, 100, 70, 0}, {85, 100, 70, 0}},
        {{25, 45, 40, 10}, {0, 0, 0, 0}, {85, 100, 70, 0}, {85, 100, 70, 0}, {85, 100, 70, 0}},
        {{25, 30, 30, 30}, {45, 60, 40, 0}, {45, 60, 40, 0}, {45, 60, 40, 0}, {45, 60, 40, 0}},
        {{-5, 0, 0, 35}, {0, 0, 0, 12}, {0, 0, 0, 0}, {0, 0, 0, 10}, {0, 0, 0, 15}}
    };
    static final double MAX_FADE_S = 10;

    private final GlbRig rig;
    private final int[][][] fingers;
    // [side][finger][joint]: the curl axis and the spread axis in the bone's own rest frame.
    private final double[][][][] curl = new double[2][5][3][];
    private final double[][][] spread = new double[2][5][];
    // [side]: pose index -> {shown weight, target weight}; the fade time.
    private final Map<Integer, double[]>[] weights;
    private final double[] fade = new double[2];
    // Something changed since the last frame drew the hands (one more frame is needed, also to let a hand go).
    private boolean changed;

    @SuppressWarnings("unchecked")
    NpcHandPoses(GlbRig rig) {
        this.rig = rig;
        NpcRoles roles = NpcRoles.of(rig);
        this.fingers = roles.fingers;
        this.weights = new Map[] {new LinkedHashMap<Integer, double[]>(), new LinkedHashMap<Integer, double[]>()};
        if (!roles.humanoid()) {
            return;
        }
        NpcRestFrame frame = new NpcRestFrame(rig, roles);
        NpcPose rest = new NpcPose(rig);
        for (int s = 0; s < 2; s++) {
            if (roles.hand[s] < 0) {
                continue;
            }
            NpcHandFrame shape = new NpcHandFrame(roles, frame, s);
            for (int f = 0; f < 5; f++) {
                for (int p = 0; p < 3; p++) {
                    int n = fingers[s][f][p];
                    if (n >= 0 && shape.curl[f][p] != null) {
                        curl[s][f][p] = own(rest, n, shape.curl[f][p]);
                    }
                }
                int first = fingers[s][f][0];
                if (first >= 0 && shape.spread[f] != null) {
                    spread[s][f] = own(rest, first, shape.spread[f]);
                }
            }
        }
    }

    private static double[] own(NpcPose rest, int n, double[] world) {
        return NpcPose.rotate(NpcPose.conjugate(rest.worldRotation(n)), world);
    }

    static int index(String name) {
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    // The side has fingers this can pose.
    boolean has(int side) {
        for (int f = 0; f < 5; f++) {
            if (curl[side][f][0] != null) {
                return true;
            }
        }
        return false;
    }

    // One pose at a weight on a side (the others fade out), over fade seconds; pose -1 lets the hand go.
    void set(int side, int pose, double weight, double fadeSeconds) {
        for (double[] w : weights[side].values()) {
            w[1] = 0;
        }
        if (pose >= 0) {
            double[] w = weights[side].get(pose);
            if (w == null) {
                w = new double[2];
                weights[side].put(pose, w);
            }
            w[1] = Math.max(0, Math.min(1, weight));
        }
        fade[side] = Math.max(0, Math.min(MAX_FADE_S, fadeSeconds));
        changed = true;
    }

    // Poses with weights on a side at once (a sequence's sample); an empty list lets the hand go at once.
    void hold(int side, List<Object[]> blend) {
        weights[side].clear();
        for (Object[] item : blend) {
            int pose = index(String.valueOf(item[0]));
            double w = Math.max(0, Math.min(1, ((Number) item[1]).doubleValue()));
            if (pose >= 0 && w > 0) {
                weights[side].put(pose, new double[] {w, w});
            }
        }
        fade[side] = 0;
        changed = true;
    }

    void advance(double dt) {
        for (int s = 0; s < 2; s++) {
            double step = fade[s] <= 0 ? 1 : dt / fade[s];
            java.util.Iterator<double[]> it = weights[s].values().iterator();
            while (it.hasNext()) {
                double[] w = it.next();
                w[0] += Math.signum(w[1] - w[0]) * Math.min(Math.abs(w[1] - w[0]), step);
                if (w[0] <= 1e-6 && w[1] <= 0) {
                    it.remove();
                    changed = true;
                }
            }
        }
    }

    boolean active() {
        return !weights[0].isEmpty() || !weights[1].isEmpty();
    }

    boolean fading() {
        if (changed) {
            return true;
        }
        for (Map<Integer, double[]> side : weights) {
            for (double[] w : side.values()) {
                if (w[0] != w[1]) {
                    return true;
                }
            }
        }
        return false;
    }

    // The shown poses over the pose's fingers, each finger joint then within its limits.
    void apply(NpcPose pose, NpcLimits limits, boolean[] locked) {
        changed = false;
        for (int s = 0; s < 2; s++) {
            double total = 0;
            for (double[] w : weights[s].values()) {
                total += w[0];
            }
            if (total <= 1e-6) {
                continue;
            }
            double strength = Math.min(1, total);
            for (int f = 0; f < 5; f++) {
                for (int p = 0; p < 3; p++) {
                    int n = fingers[s][f][p];
                    if (n < 0 || curl[s][f][p] == null || (locked != null && locked[n])) {
                        continue;
                    }
                    double bend = 0;
                    double open = 0;
                    for (Map.Entry<Integer, double[]> e : weights[s].entrySet()) {
                        bend += POSES[e.getKey()][f][p] * e.getValue()[0] / total;
                        open += POSES[e.getKey()][f][3] * e.getValue()[0] / total;
                    }
                    double[] local = NpcPose.axisAngle(curl[s][f][p], Math.toRadians(bend));
                    if (p == 0 && spread[s][f] != null) {
                        local = NpcPose.multiply(NpcPose.axisAngle(spread[s][f], Math.toRadians(open)), local);
                    }
                    double[] target = NpcPose.multiply(rest(n), local);
                    float[] t = {(float) target[0], (float) target[1], (float) target[2], (float) target[3]};
                    NpcPose.slerp(pose.r, n * 4, t, 0, (float) strength, pose.r, n * 4);
                    limits.clamp(pose, n);
                }
            }
        }
    }

    private double[] rest(int n) {
        return new double[] {rig.restR[n * 4], rig.restR[n * 4 + 1], rig.restR[n * 4 + 2], rig.restR[n * 4 + 3]};
    }

    // For undo: per side, pose index -> target weight.
    double[][] save() {
        double[][] out = new double[2][NAMES.length];
        for (int s = 0; s < 2; s++) {
            for (Map.Entry<Integer, double[]> e : weights[s].entrySet()) {
                out[s][e.getKey()] = e.getValue()[1];
            }
        }
        return out;
    }

    void restore(double[][] saved) {
        changed = true;
        for (int s = 0; s < 2; s++) {
            weights[s].clear();
            for (int i = 0; i < NAMES.length; i++) {
                if (saved[s][i] > 0) {
                    weights[s].put(i, new double[] {saved[s][i], saved[s][i]});
                }
            }
        }
    }

    void clear(double fadeSeconds) {
        set(0, -1, 0, fadeSeconds);
        set(1, -1, 0, fadeSeconds);
    }

    // {"left": {"fist": 1.0}, "right": {}} (target weights).
    String json() {
        StringBuilder out = new StringBuilder("{");
        for (int s = 0; s < 2; s++) {
            out.append(s == 0 ? "\"left\":{" : ",\"right\":{");
            boolean first = true;
            for (Map.Entry<Integer, double[]> e : weights[s].entrySet()) {
                if (e.getValue()[1] <= 0) {
                    continue;
                }
                out.append(first ? "" : ",").append(String.format(Locale.ROOT, "\"%s\":%.2f", NAMES[e.getKey()], e.getValue()[1]));
                first = false;
            }
            out.append('}');
        }
        return out.append('}').toString();
    }
}
