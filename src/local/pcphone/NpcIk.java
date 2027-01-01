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
            if (!lockB && limits.limits(b)) {
                // The way its limits let it bend: an arm at rest leans a little sideways, off its elbow's hinge.
                fold(pose, a, b, c, target, world, limits);
            } else if (!lockB) {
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
        // Bent as it must be already (a finger that only touches): a nearly straight limb would be given another side here.
        if (Math.abs(wanted - now) < BENT_ENOUGH) {
            return;
        }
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

    private static final double BENT_ENOUGH = Math.toRadians(0.05);
    private static final int SWIVELS = 18;
    // Further bends of the middle joint tried when the end cannot get to the target (misses by this share of the upper
    // segment): a hand that cannot reach stays near the body instead of on a stretched arm.
    private static final double[] MORE_BENDS = {Math.toRadians(20), Math.toRadians(40), Math.toRadians(60)};
    private static final double NOT_THERE = 0.1;
    private static final double MISS_WEIGHT = 10;
    private static final double IN_BODY_WEIGHT = 20;
    private static final double LOW_ELBOW_WEIGHT = 0.15;
    private static final double CHANGE_WEIGHT = 0.3;

    // Points a folded limb's end c at the target by its root joint a alone. Pointing leaves the limb free to turn about
    // the line from a to the target; a real upper arm turns about its own axis too, which swings the forearm in front of
    // the body (user, 2027-01-01). With search every such turn is tried within the limits and the one kept that gets
    // there and stays out of the body (inBody: how deep the arm is in it, null for no body), with the elbow low (up: the
    // torso's) and the arm close to how it was; without it the present turn stays. The
    // twist bones (the upper arm's second bone) take what the joint's own limit leaves.
    static void aimLimb(NpcPose pose, int a, int[] twists, int b, int c, double[] target, double[] up, float[] world, NpcLimits limits, boolean search,
        java.util.function.ToDoubleFunction<NpcPose> inBody) {
        int[] bones = java.util.Arrays.copyOf(twists, twists.length + 2);
        bones[twists.length] = a;
        bones[twists.length + 1] = b;
        float[] start = copy(pose, bones);
        float[] best = null;
        double least = Double.MAX_VALUE;
        double missed = 0;
        int tries = search ? SWIVELS * (1 + MORE_BENDS.length) : 1;
        for (int i = 0; i < tries; i++) {
            if (i == SWIVELS && missed < NOT_THERE) {
                break;
            }
            paste(pose, bones, start);
            if (i >= SWIVELS) {
                pose.rig.worldsAlong(pose, c, world);
                double[] elbow = position(world, b);
                double[] plane = NpcTestMotion.unit(NpcTestMotion.cross(minus(elbow, position(world, a)), minus(position(world, c), elbow)));
                if (plane == null) {
                    break;
                }
                pose.turnInWorld(b, plane, MORE_BENDS[i / SWIVELS - 1]);
                limits.clamp(pose, b);
            }
            pointAt(pose, a, c, target, world, limits);
            if (i % SWIVELS > 0) {
                double[] line = NpcTestMotion.unit(minus(target, position(world, a)));
                if (line != null) {
                    pose.turnInWorld(a, line, 2 * Math.PI * (i % SWIVELS) / SWIVELS);
                    limits.clamp(pose, a);
                }
            }
            for (int round = 0; round < 2; round++) {
                twistTowards(pose, a, twists, b, c, target, world, limits);
                pointAt(pose, a, c, target, world, limits);
            }
            if (!search) {
                return;
            }
            pose.rig.worldsAlong(pose, c, world);
            double[] pa = position(world, a);
            double[] thigh = minus(position(world, b), pa);
            double upper = Math.max(1e-9, length(thigh));
            double miss = length(minus(position(world, c), target)) / upper;
            double cost = MISS_WEIGHT * miss + LOW_ELBOW_WEIGHT * dot(thigh, up) / upper;
            for (int k = 0; k < bones.length - 1; k++) {
                int n = bones[k] * 4;
                double d = Math.abs(start[k * 4] * pose.r[n] + start[k * 4 + 1] * pose.r[n + 1] + start[k * 4 + 2] * pose.r[n + 2] + start[k * 4 + 3] * pose.r[n + 3]);
                cost += CHANGE_WEIGHT * 2 * Math.acos(Math.min(1, d)) / Math.PI;
            }
            // The body is asked last, and only for a way that could still win: it costs the most.
            double inside = inBody == null || cost >= least ? 0 : inBody.applyAsDouble(pose) / upper;
            cost += IN_BODY_WEIGHT * inside;
            if (cost < least) {
                least = cost;
                missed = miss + inside;
                best = copy(pose, bones);
            }
        }
        paste(pose, bones, best);
    }

    // Turns to start from about the upper segment's axis, degrees.
    private static final double[] SPINS = {0, 45, -45, 90, -90, 135, -135};
    // Shares of the way across the picture tried when the body is in the way: the end then stays in front of it.
    private static final double THERE = 0.03;
    // An end this near the upper segment's line (share of the lower segment) has no side to turn to.
    private static final double IN_LINE = 0.08;
    private static final double[] SHARES = {1, 0.85, 0.7, 0.55, 0.4, 0.2, 0};

    // With the middle joint b held in its place: swings the lower segment so its end c goes to the target. Only b bends
    // and the upper segment (a and its twist bones) turns about its own axis, both within the limits. The target is where
    // the finger is on screen; seen from toward (null: the target as given) the end is put at the lower segment's length
    // from b, on the nearer or the farther side, whichever fits with the least turning and stays out of the body.
    static void swingBelow(NpcPose pose, int a, int[] twists, int b, int c, double[] target, double[] toward, float[] world, NpcLimits limits,
        java.util.function.ToDoubleFunction<NpcPose> inBody) {
        int[] bones = java.util.Arrays.copyOf(twists, twists.length + 2);
        bones[twists.length] = a;
        bones[twists.length + 1] = b;
        float[] start = copy(pose, bones);
        pose.rig.worldsAlong(pose, c, world);
        double[] held = position(world, b);
        double reach = length(minus(position(world, c), held));
        double upper = length(minus(held, position(world, a)));
        double[] way = minus(target, held);
        double depth = toward == null ? 0 : dot(way, toward);
        double[] flat = toward == null ? way : new double[] {way[0] - toward[0] * depth, way[1] - toward[1] * depth, way[2] - toward[2] * depth};
        double across = length(flat);
        if (reach < 1e-9 || upper < 1e-9 || across < 1e-9 && toward == null) {
            return;
        }
        double scale = toward == null || across > reach ? reach / across : 1;
        float[] best = start;
        double least = Double.MAX_VALUE;
        double stuck = 1;
        for (int place = 0; place < (toward == null ? 1 : SHARES.length + 1); place++) {
            // First the two places under the finger, nearer and farther; then, if neither is free, nearer ones less far across.
            if (place == 2 && stuck < NOT_THERE) {
                break;
            }
            double share = place < 2 ? 1 : SHARES[place - 1];
            double rest = toward == null ? 0 : Math.sqrt(Math.max(0, reach * reach - across * across * scale * scale * share * share)) * (place == 1 ? -1 : 1);
            double[] goal = new double[3];
            double[] seen = new double[3];
            for (int i = 0; i < 3; i++) {
                seen[i] = held[i] + flat[i] * scale;
                goal[i] = held[i] + flat[i] * scale * share + (toward == null ? 0 : toward[i] * rest);
            }
            for (double spin : SPINS) {
                // Another start only when the present one does not lead there.
                if (spin != 0 && stuck < THERE) {
                    break;
                }
                paste(pose, bones, start);
                if (spin != 0) {
                    spin(pose, a, b, Math.toRadians(spin), held, upper, world, limits);
                }
                for (int round = 0; round < 3; round++) {
                    pointAt(pose, b, c, goal, world, limits);
                    spin(pose, a, b, offSide(pose, a, b, c, goal, world), held, upper, world, limits);
                    twistTowards(pose, a, twists, b, c, goal, world, limits);
                }
                pointAt(pose, b, c, goal, world, limits);
                pose.rig.worldsAlong(pose, c, world);
                double[] off = minus(position(world, c), toward == null ? goal : seen);
                double along = toward == null ? 0 : dot(off, toward);
                double miss = Math.sqrt(Math.max(0, dot(off, off) - along * along)) / reach;
                double cost = MISS_WEIGHT * miss;
                for (int k = 0; k < bones.length; k++) {
                    int n = bones[k] * 4;
                    double d = Math.abs(start[k * 4] * pose.r[n] + start[k * 4 + 1] * pose.r[n + 1] + start[k * 4 + 2] * pose.r[n + 2] + start[k * 4 + 3] * pose.r[n + 3]);
                    cost += CHANGE_WEIGHT * 2 * Math.acos(Math.min(1, d)) / Math.PI;
                }
                double inside = inBody == null || cost >= least ? 0 : inBody.applyAsDouble(pose) / upper;
                cost += IN_BODY_WEIGHT * inside;
                if (cost < least) {
                    least = cost;
                    stuck = miss + inside;
                    best = copy(pose, bones);
                }
            }
        }
        paste(pose, bones, best);
    }

    // Turns the joint a about its segment's own axis; less far, or not at all, where its limits would move b with it.
    private static void spin(NpcPose pose, int a, int b, double angle, double[] held, double upper, float[] world, NpcLimits limits) {
        float[] before = copy(pose, new int[] {a});
        for (double part = 1; part > 0.1; part /= 2) {
            pose.rig.worldsAlong(pose, b, world);
            double[] axis = NpcTestMotion.unit(minus(position(world, b), position(world, a)));
            if (axis == null) {
                return;
            }
            pose.turnInWorld(a, axis, angle * part);
            limits.clamp(pose, a);
            pose.rig.worldsAlong(pose, b, world);
            if (length(minus(position(world, b), held)) < 1e-3 * upper) {
                return;
            }
            paste(pose, new int[] {a}, before);
        }
    }

    // How far about the upper segment's axis the target lies from the end c.
    private static double offSide(NpcPose pose, int a, int b, int c, double[] target, float[] world) {
        pose.rig.worldsAlong(pose, c, world);
        double[] pb = position(world, b);
        double[] axis = NpcTestMotion.unit(minus(pb, position(world, a)));
        if (axis == null) {
            return 0;
        }
        double[] is = flat(minus(position(world, c), pb), axis);
        double[] want = flat(minus(target, pb), axis);
        double least = IN_LINE * length(minus(position(world, c), pb));
        return length(is) < least || length(want) < least ? 0 : Math.atan2(dot(NpcTestMotion.cross(is, want), axis), dot(is, want));
    }

    private static float[] copy(NpcPose pose, int[] bones) {
        float[] out = new float[bones.length * 4];
        for (int k = 0; k < bones.length; k++) {
            System.arraycopy(pose.r, bones[k] * 4, out, k * 4, 4);
        }
        return out;
    }

    private static void paste(NpcPose pose, int[] bones, float[] from) {
        for (int k = 0; k < bones.length; k++) {
            System.arraycopy(from, k * 4, pose.r, bones[k] * 4, 4);
        }
    }

    private static void pointAt(NpcPose pose, int a, int c, double[] target, float[] world, NpcLimits limits) {
        pose.rig.worldsAlong(pose, c, world);
        double[] pa = position(world, a);
        double[] turn = fromTo(minus(position(world, c), pa), minus(target, pa));
        if (turn != null) {
            turnAlone(pose, a, new double[] {turn[0], turn[1], turn[2]}, turn[3], limits);
        }
    }

    // Turns the twist bones about the upper segment's axis until the end lies on the target's side of it.
    private static void twistTowards(NpcPose pose, int a, int[] twists, int b, int c, double[] target, float[] world, NpcLimits limits) {
        for (int bone : twists) {
            pose.rig.worldsAlong(pose, c, world);
            double[] pb = position(world, b);
            double[] axis = NpcTestMotion.unit(minus(pb, position(world, a)));
            if (axis == null) {
                return;
            }
            double[] is = flat(minus(position(world, c), pb), axis);
            double[] want = flat(minus(target, pb), axis);
            if (length(is) < 1e-4 || length(want) < 1e-4) {
                return;
            }
            pose.turnInWorld(bone, axis, Math.atan2(dot(NpcTestMotion.cross(is, want), axis), dot(is, want)));
            limits.clamp(pose, bone);
        }
    }

    private static double[] flat(double[] v, double[] axis) {
        double along = dot(v, axis);
        return new double[] {v[0] - axis[0] * along, v[1] - axis[1] * along, v[2] - axis[2] * along};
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
