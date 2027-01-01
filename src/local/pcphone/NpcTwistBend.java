package local.pcphone;

import java.util.LinkedHashMap;
import java.util.Map;

// Pose mode's twist and bend gestures (user, 2026-12-31), worked out on a pose from the one shown when they began, by
// role (NpcRoles):
//  - two fingers on two parts of the same limb, turning: the limb's upper joint (shoulder or hip) turns about the upper
//    bone's own axis, within its twist limits (the forearm or shin swings round when the elbow or knee is bent); the
//    two fingers closer together or further apart: the middle joint (elbow or knee) bends or straightens;
//  - two fingers on one part, turning: that part turns about its own axis, spread as the rules spread it: a forearm or
//    hand over the forearm, its twist bones and the hand (pronation), an upper arm or thigh over it and its twist bones,
//    the head over the neck and head, the torso evenly over the spine, a foot at the ankle.
// A turn counter-clockwise on screen turns the part counter-clockwise as the viewer sees it along its axis. Every bone
// is kept within its limits. Returns the moved bones' rotations, for the animator to hold as poses. One job: the
// gestures' arithmetic. Plain Java.
final class NpcTwistBend {

    private static final int BEND_ROUNDS = 8;
    private static final double CLOSE_DEG = 0.5;

    // Degrees of bend per halving of the fingers' distance.
    static final double BEND_GAIN_DEG = 90;

    private final GlbRig rig;
    private final NpcRoles roles;
    private final double[] front;

    NpcTwistBend(GlbRig rig) {
        this.rig = rig;
        this.roles = NpcRoles.of(rig);
        this.front = roles.humanoid() ? new NpcRestFrame(rig, roles).front : new double[] {0, 0, 1};
    }

    // From the start pose: node and other are the parts under the two fingers (the same one for a turn of that part),
    // degrees the fingers' turn on screen (counter-clockwise positive), spread their distance now over their distance
    // at the start, toward the direction to the viewer (glTF). The bones moved and their new local rotations.
    Map<Integer, double[]> apply(NpcPose start, int node, int other, double degrees, double spread, double[] toward, NpcLimits limits) {
        NpcPose pose = new NpcPose(rig);
        pose.set(start);
        Map<Integer, double[]> moved = new LinkedHashMap<>();
        if (node == other) {
            int[] chain = ownChain(node);
            if (chain.length > 0) {
                turn(pose, chain, shares(node, chain), axisOf(pose, node, chain), degrees, toward, limits);
                keep(pose, chain, moved);
            }
            return moved;
        }
        int side = side(node, other);
        boolean arm = side >= 0 && inArm(node, side) && inArm(other, side);
        boolean leg = side >= 0 && inLeg(node, side) && inLeg(other, side);
        if (!arm && !leg) {
            return moved;
        }
        int upper = arm ? roles.upperArm[side] : roles.thigh[side];
        int middle = arm ? roles.forearm[side] : roles.shin[side];
        int end = arm ? roles.hand[side] : roles.foot[side];
        if (upper < 0 || middle < 0 || end < 0) {
            return moved;
        }
        int[] twistChain = with(upper, roles.twistBones(upper, middle));
        if (Math.abs(degrees) > 1e-6) {
            double[] axis = direction(pose, upper, middle);
            turn(pose, twistChain, even(twistChain.length), axis, degrees, toward, limits);
        }
        if (spread > 1e-6 && Math.abs(spread - 1) > 1e-6) {
            bend(pose, upper, middle, end, (1 - spread) / 0.5 * BEND_GAIN_DEG, limits);
        }
        keep(pose, twistChain, moved);
        keep(pose, new int[] {middle}, moved);
        return moved;
    }

    private void keep(NpcPose pose, int[] bones, Map<Integer, double[]> moved) {
        for (int n : bones) {
            moved.put(n, new double[] {pose.r[n * 4], pose.r[n * 4 + 1], pose.r[n * 4 + 2], pose.r[n * 4 + 3]});
        }
    }

    // Turns the chain's bones about one world axis by their shares of degrees, the sign as the viewer sees it.
    private void turn(NpcPose pose, int[] chain, double[] shares, double[] axis, double degrees, double[] toward, NpcLimits limits) {
        if (axis == null) {
            return;
        }
        double facing = toward == null ? 1 : NpcIk.dot(axis, toward);
        double sign = facing < 0 ? -1 : 1;
        for (int i = 0; i < chain.length; i++) {
            pose.turnInWorld(chain[i], axis, Math.toRadians(degrees * shares[i] * sign));
            limits.clamp(pose, chain[i]);
        }
    }

    // The middle joint bent by more degrees (negative: straightened), about the plane of the limb, or for a straight
    // limb about whichever side its limits let it bend.
    private void bend(NpcPose pose, int upper, int middle, int end, double degrees, NpcLimits limits) {
        double now = bendOf(pose, upper, middle, end);
        double[] a = direction(pose, upper, middle);
        double[] b = direction(pose, middle, end);
        if (a == null || b == null) {
            return;
        }
        // The plane the limb bends in now, and for bending also both ways about its side: at rest a limb may be bent a
        // little beside its joint's own hinge (the arm's carrying angle), and a turn in that plane is then taken away by
        // the limits, wholly or in part. The way that comes nearest to the bend asked for wins, the present plane first.
        double want = Math.max(0, now + degrees);
        double[] plane = now > 2 ? NpcTestMotion.unit(NpcTestMotion.cross(a, b)) : null;
        double[] lateral = degrees > 0 ? NpcTestMotion.unit(NpcTestMotion.cross(a, front)) : null;
        float[] before = {pose.r[middle * 4], pose.r[middle * 4 + 1], pose.r[middle * 4 + 2], pose.r[middle * 4 + 3]};
        float[] chosen = before.clone();
        double least = Double.MAX_VALUE;
        for (double[] axis : new double[][] {plane, lateral, lateral == null ? null : NpcRestFrame.scale(lateral, -1)}) {
            if (axis == null || least < CLOSE_DEG) {
                continue;
            }
            System.arraycopy(before, 0, pose.r, middle * 4, 4);
            double off = Math.abs(want - turnedTo(pose, upper, middle, end, axis, want, limits));
            if (off < least - CLOSE_DEG) {
                least = off;
                System.arraycopy(pose.r, middle * 4, chosen, 0, 4);
            }
        }
        System.arraycopy(chosen, 0, pose.r, middle * 4, 4);
    }

    // Bends about the axis, then on in the plane the limits left it in, until the bend is want; the bend it came to.
    private double turnedTo(NpcPose pose, int upper, int middle, int end, double[] axis, double want, NpcLimits limits) {
        double now = bendOf(pose, upper, middle, end);
        for (int round = 0; round < BEND_ROUNDS && axis != null && Math.abs(want - now) > CLOSE_DEG; round++) {
            pose.turnInWorld(middle, axis, Math.toRadians(want - now));
            limits.clamp(pose, middle);
            now = bendOf(pose, upper, middle, end);
            axis = NpcTestMotion.unit(NpcTestMotion.cross(direction(pose, upper, middle), direction(pose, middle, end)));
        }
        return now;
    }

    private double bendOf(NpcPose pose, int upper, int middle, int end) {
        double[] a = direction(pose, upper, middle);
        double[] b = direction(pose, middle, end);
        if (a == null || b == null) {
            return 0;
        }
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(a, b)))));
    }

    private double[] direction(NpcPose pose, int from, int to) {
        float[] world = new float[rig.nodeCount() * 16];
        rig.worldsAlong(pose, to, world);
        return NpcTestMotion.unit(NpcIk.minus(NpcIk.position(world, to), NpcIk.position(world, from)));
    }

    // The bones a turn of this part about its own axis spreads over.
    int[] ownChain(int node) {
        for (int s = 0; s < 2; s++) {
            int fore = roles.forearm[s];
            int hand = roles.hand[s];
            int upper = roles.upperArm[s];
            int thigh = roles.thigh[s];
            int shin = roles.shin[s];
            if (fore >= 0 && hand >= 0 && (node == fore || node == hand || contains(roles.twistBones(fore, hand), node))) {
                return with(with(fore, roles.twistBones(fore, hand)), hand);
            }
            if (upper >= 0 && fore >= 0 && (node == upper || contains(roles.twistBones(upper, fore), node) || contains(roles.girdle[s], node))) {
                return with(upper, roles.twistBones(upper, fore));
            }
            if (thigh >= 0 && shin >= 0 && (node == thigh || node == shin || contains(roles.twistBones(thigh, shin), node))) {
                return with(thigh, roles.twistBones(thigh, shin));
            }
            if (node == roles.foot[s] && node >= 0) {
                return new int[] {node};
            }
        }
        if (node == roles.head || contains(roles.neckChain, node) || node == roles.neck) {
            int[] chain = roles.neckChain.length > 0 ? roles.neckChain : roles.neck >= 0 ? new int[] {roles.neck} : new int[0];
            return roles.head >= 0 ? with(chain, roles.head) : chain;
        }
        if (contains(roles.spine, node) || node == roles.hips) {
            return roles.spine.clone();
        }
        return new int[0];
    }

    // Each bone's share of a turn of this part about its own axis: pronation's split for the forearm (ends 0.3, twist
    // bones 0.4 between them; halves without twist bones), else even.
    private double[] shares(int node, int[] chain) {
        for (int s = 0; s < 2; s++) {
            if (chain.length > 0 && chain[0] == roles.forearm[s] && chain[chain.length - 1] == roles.hand[s]) {
                double[] out = new double[chain.length];
                int helpers = chain.length - 2;
                for (int i = 0; i < chain.length; i++) {
                    boolean endBone = i == 0 || i == chain.length - 1;
                    out[i] = helpers == 0 ? 0.5 : endBone ? NpcJointRanges.TWIST_FOREARM : NpcJointRanges.TWIST_FOREARM_HELPERS / helpers;
                }
                return out;
            }
        }
        return even(chain.length);
    }

    private static double[] even(int count) {
        double[] out = new double[count];
        java.util.Arrays.fill(out, count == 0 ? 0 : 1.0 / count);
        return out;
    }

    // The part's own axis in the start pose: along the chain (its first bone to past its last), or a foot's along it.
    private double[] axisOf(NpcPose pose, int node, int[] chain) {
        int first = chain[0];
        int last = chain[chain.length - 1];
        int past = -1;
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (rig.parents[n] == last && (past < 0 || descendsToRole(n))) {
                past = n;
            }
        }
        if (first == last) {
            return past < 0 ? null : direction(pose, first, past);
        }
        return direction(pose, first, last);
    }

    private boolean descendsToRole(int n) {
        for (int s = 0; s < 2; s++) {
            if (n == roles.toes[s] || n == roles.hand[s] || n == roles.forearm[s]) {
                return true;
            }
        }
        return n == roles.head || n == roles.neck;
    }

    private int side(int a, int b) {
        for (int s = 0; s < 2; s++) {
            if ((inArm(a, s) && inArm(b, s)) || (inLeg(a, s) && inLeg(b, s))) {
                return s;
            }
        }
        return -1;
    }

    private boolean inArm(int n, int s) {
        int top = roles.girdle[s].length > 0 ? roles.girdle[s][0] : roles.upperArm[s];
        return top >= 0 && roles.descends(n, top);
    }

    private boolean inLeg(int n, int s) {
        return roles.thigh[s] >= 0 && roles.descends(n, roles.thigh[s]);
    }

    private static boolean contains(int[] list, int n) {
        for (int m : list) {
            if (m == n) {
                return true;
            }
        }
        return false;
    }

    private static int[] with(int first, int[] rest) {
        int[] out = new int[rest.length + 1];
        out[0] = first;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    private static int[] with(int[] head, int last) {
        int[] out = java.util.Arrays.copyOf(head, head.length + 1);
        out[head.length] = last;
        return out;
    }
}
