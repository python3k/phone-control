package local.pcphone;

// The additive layers that follow live targets, on top of the clips (NpcAnimator), in glTF's frame: look-at turns a
// chain (neck to head) so the head's front points at a target, the turn spread over the chain; reach is a two-bone IK
// (upper arm, forearm) that bends the elbow to the distance of the target (law of cosines, in the plane the arm bends in
// now) and then turns the shoulder so the hand lands on it, a few passes. Both turn bones in the world (NpcPose.
// turnInWorld) and keep each bone within the joint limits (NpcLimits) after every turn; a locked bone is not turned;
// the shoulder's turn is shared with the shoulder girdle (turn), and a hip's brings its neighbours along (NpcCouplings).
// weight 0 to 1 blends from the clip's pose to the full aim. Plain Java.
final class NpcIk {

    static final int REACH_PASSES = 3;

    private NpcIk() {
    }

    static double[] position(float[] world, int node) {
        return new double[] {world[node * 16 + 12], world[node * 16 + 13], world[node * 16 + 14]};
    }

    static double[] minus(double[] a, double[] b) {
        return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double length(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    // The angle (radians) and unit axis that turn direction from onto to; null when they are parallel or too short.
    static double[] fromTo(double[] from, double[] to) {
        double[] f = NpcTestMotion.unit(from);
        double[] t = NpcTestMotion.unit(to);
        if (f == null || t == null) {
            return null;
        }
        double[] axis = NpcTestMotion.unit(NpcTestMotion.cross(f, t));
        if (axis == null) {
            return null;
        }
        double angle = Math.acos(Math.max(-1, Math.min(1, dot(f, t))));
        return new double[] {axis[0], axis[1], axis[2], angle};
    }

    // Turns chain (root first, tip last) so the tip's front (frontLocal, in the tip's own frame) points at target.
    static void aim(NpcPose pose, int[] chain, double[] frontLocal, double[] target, double weight, NpcLimits limits, boolean[] locked) {
        GlbRig rig = pose.rig;
        float[] world = new float[rig.nodeCount() * 16];
        int tip = chain[chain.length - 1];
        for (int i = 0; i < chain.length; i++) {
            int node = chain[i];
            if (node < 0 || (locked != null && locked[node])) {
                continue;
            }
            rig.worlds(pose, world);
            double[] front = NpcPose.rotate(pose.worldRotation(tip), frontLocal);
            double[] turn = fromTo(front, minus(target, position(world, tip)));
            if (turn == null) {
                return;
            }
            int left = chain.length - i;
            pose.turnInWorld(node, new double[] {turn[0], turn[1], turn[2]}, turn[3] * weight / left);
            limits.clamp(pose, node);
        }
    }

    // Two-bone IK: root a (shoulder side), mid b (elbow), end c (the hand), all nodes of one chain. True when the hand
    // reached the target within tolerance (it may stop short at the arm's length or a joint limit).
    static boolean reach(NpcPose pose, int a, int b, int c, double[] target, double weight, NpcLimits limits, boolean[] locked) {
        return reach(pose, a, b, c, target, weight, limits, locked, REACH_PASSES, null);
    }

    // The same at full weight by the arm alone: the shoulder girdle does not share the upper arm's turn.
    static boolean reachByArm(NpcPose pose, int a, int b, int c, double[] target, NpcLimits limits, boolean[] locked) {
        return reach(pose, a, b, c, target, 1, limits, locked, REACH_PASSES, null, true);
    }

    // The same in a given number of passes, with afterPass (may be null) run after each one (the body pushed out of
    // itself, NpcCollisions: the next pass aims the hand again from there, so the elbow swings round the body).
    static boolean reach(NpcPose pose, int a, int b, int c, double[] target, double weight, NpcLimits limits, boolean[] locked, int passes,
                         Runnable afterPass) {
        return reach(pose, a, b, c, target, weight, limits, locked, passes, afterPass, false);
    }

    private static boolean reach(NpcPose pose, int a, int b, int c, double[] target, double weight, NpcLimits limits, boolean[] locked, int passes,
                                 Runnable afterPass, boolean alone) {
        GlbRig rig = pose.rig;
        float[] world = new float[rig.nodeCount() * 16];
        NpcPose start = new NpcPose(rig);
        start.set(pose);
        boolean lockA = locked != null && locked[a];
        boolean lockB = locked != null && locked[b];
        for (int pass = 0; pass < passes; pass++) {
            if (pass > 0 && afterPass != null) {
                afterPass.run();
            }
            rig.worlds(pose, world);
            double[] pa = position(world, a);
            double[] pb = position(world, b);
            double[] pc = position(world, c);
            double upper = length(minus(pb, pa));
            double lower = length(minus(pc, pb));
            double want = Math.max(Math.abs(upper - lower) + 1e-4, Math.min(upper + lower - 1e-4, length(minus(target, pa))));
            if (!lockB) {
                double[] bend = NpcTestMotion.unit(NpcTestMotion.cross(minus(pb, pa), minus(pc, pb)));
                if (bend == null) {
                    bend = NpcTestMotion.unit(NpcTestMotion.cross(minus(pb, pa), new double[] {0, 0, 1}));
                }
                if (bend != null) {
                    double now = Math.acos(clampUnit(dot(NpcTestMotion.unit(minus(pa, pb)), NpcTestMotion.unit(minus(pc, pb)))));
                    double wanted = Math.acos(clampUnit((upper * upper + lower * lower - want * want) / (2 * upper * lower)));
                    pose.turnInWorld(b, bend, now - wanted);
                    limits.clamp(pose, b);
                }
            }
            if (!lockA) {
                rig.worlds(pose, world);
                double[] turn = fromTo(minus(position(world, c), position(world, a)), minus(target, position(world, a)));
                if (turn != null && alone) {
                    turnAlone(pose, a, new double[] {turn[0], turn[1], turn[2]}, turn[3], limits);
                } else if (turn != null) {
                    turn(pose, a, new double[] {turn[0], turn[1], turn[2]}, turn[3], limits, locked);
                }
            }
        }
        rig.worlds(pose, world);
        double arm = length(minus(position(world, b), position(world, a))) + length(minus(position(world, c), position(world, b)));
        boolean reached = length(minus(position(world, c), target)) < 0.02 * arm;
        if (weight < 1) {
            int[] girdle = limits.splitNodes(a);
            int[] moved = girdle == null ? new int[] {a, b} : java.util.Arrays.copyOf(girdle, girdle.length + 1);
            if (girdle != null) {
                moved[girdle.length] = b;
            }
            for (int n : moved) {
                NpcPose.slerp(start.r, n * 4, pose.r, n * 4, (float) weight, pose.r, n * 4);
            }
        }
        return reached;
    }

    // Turns node about a world axis and keeps it within the limits; an upper arm (the lead of the arm-raise rule) shares
    // the turn with the shoulder girdle, each bone its share about the same axis. Locked bones are not turned.
    static void turn(NpcPose pose, int node, double[] axis, double angle, NpcLimits limits, boolean[] locked) {
        turn(pose, node, axis, angle, limits, locked, null);
    }

    // The same, with the neighbours a joint brings along (couplings, may be null: the knee follows the hip).
    static void turn(NpcPose pose, int node, double[] axis, double angle, NpcLimits limits, boolean[] locked, NpcCouplings couplings) {
        int[] nodes = limits.splitNodes(node);
        if (nodes == null) {
            pose.turnInWorld(node, axis, angle);
            if (couplings != null) {
                couplings.beforeClamp(pose, node, locked);
            }
            limits.clamp(pose, node);
            if (couplings != null) {
                couplings.afterClamp(pose, node, locked);
            }
            return;
        }
        double[] shares = limits.splitShares(node);
        for (int i = 0; i < nodes.length; i++) {
            if (locked != null && locked[nodes[i]]) {
                continue;
            }
            pose.turnInWorld(nodes[i], axis, angle * shares[i]);
            limits.clamp(pose, nodes[i]);
        }
    }

    // Turns this bone only, within its own limits: no share for the shoulder girdle.
    static void turnAlone(NpcPose pose, int node, double[] axis, double angle, NpcLimits limits) {
        pose.turnInWorld(node, axis, angle);
        limits.clamp(pose, node);
    }

    // A middle joint (elbow, knee) counts as nearly straight below this bend; its hinge is then found by trying.
    private static final double NEARLY_STRAIGHT = Math.toRadians(25);
    private static final double TRY_BEND = Math.toRadians(50);
    private static final int TRY_AXES = 8;

    // Bends or straightens the middle joint b until the end c is as far from the root joint a as the target: turning each
    // joint towards the target alone never folds a straight limb again (user, 2027-01-01). A nearly straight limb folds
    // the way its limits let it bend furthest.
    static void fold(NpcPose pose, int a, int b, int c, double[] target, float[] world, NpcLimits limits) {
        pose.rig.worldsAlong(pose, c, world);
        double[] pa = position(world, a);
        double[] pb = position(world, b);
        double[] pc = position(world, c);
        double upper = length(minus(pb, pa));
        double lower = length(minus(pc, pb));
        if (upper < 1e-9 || lower < 1e-9) {
            return;
        }
        double want = Math.max(Math.abs(upper - lower) + 1e-4, Math.min(upper + lower - 1e-5, length(minus(target, pa))));
        double wanted = Math.PI - Math.acos(clampUnit((upper * upper + lower * lower - want * want) / (2 * upper * lower)));
        double now = bend(pa, pb, pc);
        double[] plane = NpcTestMotion.unit(NpcTestMotion.cross(minus(pb, pa), minus(pc, pb)));
        if (now < NEARLY_STRAIGHT) {
            float[] before = {pose.r[b * 4], pose.r[b * 4 + 1], pose.r[b * 4 + 2], pose.r[b * 4 + 3]};
            float[] chosen = before.clone();
            double[] along = NpcTestMotion.unit(minus(pc, pb));
            double[] side = NpcTestMotion.unit(NpcTestMotion.cross(along, Math.abs(along[1]) < 0.9 ? new double[] {0, 1, 0} : new double[] {1, 0, 0}));
            double best = now;
            for (int i = 0; i < TRY_AXES; i++) {
                System.arraycopy(before, 0, pose.r, b * 4, 4);
                pose.turnInWorld(b, NpcPose.rotate(NpcPose.axisAngle(along, 2 * Math.PI * i / TRY_AXES), side), TRY_BEND);
                limits.clamp(pose, b);
                pose.rig.worldsAlong(pose, c, world);
                double[] end = position(world, c);
                double got = bend(pa, pb, end);
                if (got > best + 1e-6) {
                    best = got;
                    plane = NpcTestMotion.unit(NpcTestMotion.cross(minus(pb, pa), minus(end, pb)));
                    System.arraycopy(pose.r, b * 4, chosen, 0, 4);
                }
            }
            System.arraycopy(chosen, 0, pose.r, b * 4, 4);
            now = best;
        }
        if (plane != null) {
            pose.turnInWorld(b, plane, wanted - now);
            limits.clamp(pose, b);
        }
    }

    // How far the joint b is bent (0: straight), radians.
    private static double bend(double[] a, double[] b, double[] c) {
        double[] u = minus(b, a);
        double[] v = minus(c, b);
        return Math.acos(clampUnit(dot(u, v) / (length(u) * length(v))));
    }

    private static double clampUnit(double x) {
        return Math.max(-1, Math.min(1, x));
    }
}
