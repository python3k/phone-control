package local.pcphone;

import java.util.Locale;

// The built-in test motion, computed from a rig's rest pose so a rigged figure can be checked before it has clips: over
// PERIOD seconds the head turns left and right (and nods a little), and the right arm rises sideways, waves with the
// forearm while up, and comes down again, while a morph target named like a smile goes from 0 to 1 and back; it loops
// without a jump. The joints are found by name (MakeHuman, Mixamo,
// Quaternius and Blender's Rigify style); a part it cannot find stays still. The arm rises in the plane of its own rest
// direction and the world's up, so it works for A and T rest poses and either facing. Plain Java, no Android types.
final class NpcTestMotion implements NpcMotion {

    static final double PERIOD = 6;
    static final double HEAD_TURN_DEGREES = 35;
    static final double HEAD_NOD_DEGREES = 8;
    static final double ARM_RAISE_DEGREES = 110;
    static final double WAVE_DEGREES = 25;
    static final double WAVES_PER_SECOND = 1.5;
    static final double[] UP = {0, 1, 0};

    final int head;
    final int upperArm;
    final int lowerArm;
    // The morph target named like a smile, -1 when none: it goes from 0 to 1 and back once per period.
    final int smile;
    // About this axis (world) the arm rises: its rest direction crossed with up; null without both arm joints.
    final double[] raiseAxis;
    private final double[] across;

    NpcTestMotion(GlbRig rig) {
        head = find(rig, "head", "mixamorig:head", "def-head", "head_jnt");
        upperArm = find(rig, "upperarm01.r", "upperarm.r", "upper_arm.r", "mixamorig:rightarm", "def-upper_arm.r", "upperarm_r", "rightarm", "arm.r");
        lowerArm = find(rig, "lowerarm01.r", "lowerarm.r", "forearm.r", "mixamorig:rightforearm", "def-forearm.r", "lowerarm_r", "rightforearm", "forearm_r");
        int found = -1;
        for (int m = 0; m < rig.morphs.size() && found < 0; m++) {
            if (rig.morphs.get(m).name.toLowerCase(Locale.ROOT).contains("smile")) {
                found = m;
            }
        }
        smile = found;
        NpcPose rest = new NpcPose(rig);
        float[] world = rig.worlds(rest, new float[rig.nodeCount() * 16]);
        double[] axis = null;
        if (upperArm >= 0 && lowerArm >= 0) {
            double[] down = {
                world[lowerArm * 16 + 12] - world[upperArm * 16 + 12],
                world[lowerArm * 16 + 13] - world[upperArm * 16 + 13],
                world[lowerArm * 16 + 14] - world[upperArm * 16 + 14]
            };
            axis = unit(cross(down, UP));
        }
        raiseAxis = axis;
        double[] side = axis == null ? null : unit(cross(UP, axis));
        across = side != null ? side : new double[] {1, 0, 0};
    }

    @Override
    public String name() {
        return "test";
    }

    @Override
    public double duration() {
        return PERIOD;
    }

    // How far up the arm is at time t, 0 to 1: up and down once per period, smoothly at both ends.
    static double raise(double seconds) {
        return 0.5 - 0.5 * Math.cos(2 * Math.PI * seconds / PERIOD);
    }

    @Override
    public void pose(double seconds, NpcPose out) {
        double turn = Math.sin(2 * Math.PI * seconds / PERIOD);
        out.turnInWorld(head, UP, Math.toRadians(HEAD_TURN_DEGREES * turn));
        out.turnInWorld(head, across, Math.toRadians(HEAD_NOD_DEGREES * Math.sin(4 * Math.PI * seconds / PERIOD)));
        if (smile >= 0) {
            out.weights[smile] = (float) raise(seconds);
        }
        if (raiseAxis == null) {
            return;
        }
        double up = raise(seconds);
        out.turnInWorld(upperArm, raiseAxis, Math.toRadians(ARM_RAISE_DEGREES * up));
        out.turnInWorld(lowerArm, raiseAxis, Math.toRadians(WAVE_DEGREES * up * Math.sin(2 * Math.PI * WAVES_PER_SECOND * seconds)));
    }

    // The first node whose name matches one of the candidates (case ignored), -1 when none.
    static int find(GlbRig rig, String... candidates) {
        for (String candidate : candidates) {
            for (int n = 0; n < rig.names.length; n++) {
                if (rig.names[n].toLowerCase(Locale.ROOT).equals(candidate)) {
                    return n;
                }
            }
        }
        return -1;
    }

    static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    // Unit length, null when too short to have a direction.
    static double[] unit(double[] v) {
        double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return length < 1e-9 ? null : new double[] {v[0] / length, v[1] / length, v[2] / length};
    }
}
