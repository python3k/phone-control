package local.pcphone;

// Keeps the body out of itself for the layers the AI or the user set (poses, drags, reach, look-at), never for clips:
// after a solve step, each pair of body capsules (NpcBody) that overlaps by more than TOLERANCE (and more than it was
// allowed when the bones were taken over, see below) is pushed apart by the smallest turn of the movable joint nearest
// the contact (a joint the layers drive, not locked, not fixed, kept within its limits by NpcLimits), so a limb slides
// along the surface instead of passing through; when both parts are movable each takes half. A pose that already lies
// in contact when something takes it over (a clip may hold it there) keeps that overlap, no more, and the allowance only
// shrinks as the parts come apart (NpcSoftBounds, per pair), so nothing snaps. A reach or drag target inside the body is
// first moved onto its surface (outside). Fixed work per call: SWEEPS passes over the pairs. Plain Java, no Android types.
final class NpcCollisions {

    // Overlap allowed between two capsules (glTF units, ~1 cm on a human): touching stays possible, no jitter.
    static final double TOLERANCE = 0.01;
    // A leg pressed to the trunk, to an arm that is not being moved, or folded on itself: soft parts and cloth give (a skirt makes the thigh's
    // capsule far thicker than the thigh), by this share of the thinner part's radius (at least TOLERANCE), so the legs
    // can fold up completely.
    static final double SOFT_SHARE = 0.9;
    static final int SWEEPS = 3;
    static final int ALONE_SWEEPS = 10;
    // A push goes this much past the tolerance, so a few sweeps settle it (glTF units).
    static final double SLACK = 0.003;
    // How many joints up from the contact a push may try when the nearer ones are at their limits.
    static final int JOINTS_TRIED = 3;
    // How fast a leg pushes a held arm aside, per joint; a leg that wants to go faster waits for the arm, so the arm
    // never jumps to another way out.
    static final double ARM_DEG_PER_S = 150;
    // What a pushed arm may still overlap the leg by before the leg gives way too (glTF units).
    static final double ARM_LEFT = 0.002;
    // A joint this close to the line of the push cannot move the contact along it.
    static final double MIN_LEVER = 0.01;

    final NpcBody body;
    private final GlbRig rig;
    private NpcLimits limits;
    private final NpcSoftBounds allowed;
    private final double[] ends;
    private final float[] world;
    private final double[] contact = new double[6];
    private final boolean[] moving;
    // Per capsule: whether its pair may be pushed (scratch for the movable test).
    private final double[] st = new double[2];
    // The last frame's pose and how far (radians) a held arm's joints may turn from it in this one; null before the first.
    private NpcPose armsFrom;
    private double armTurn;
    private boolean[] trunkJoints;
    // Per capsule: an arm part with a joint of the arm itself that may turn (not only the back below it).
    private final boolean[] freeArm;

    NpcCollisions(GlbRig rig, NpcBody body, NpcLimits limits) {
        this.rig = rig;
        this.body = body;
        this.limits = limits;
        this.allowed = new NpcSoftBounds(body.pairs.size());
        this.ends = new double[body.capsules.size() * 6];
        this.world = new float[rig.nodeCount() * 16];
        this.moving = new boolean[body.capsules.size()];
        this.freeArm = new boolean[body.capsules.size()];
    }

    void limits(NpcLimits limits) {
        this.limits = limits;
    }

    // How deep this pair may overlap: TOLERANCE, more where a leg meets the trunk or another part of itself.
    double tolerance(NpcBody.Pair pair) {
        // An upper arm lies against the chest it hangs beside: soft parts give, or it could not turn in front of the body.
        if (upperArmOnTrunk(body.capsules.get(pair.a), body.capsules.get(pair.b)) || upperArmOnTrunk(body.capsules.get(pair.b), body.capsules.get(pair.a))) {
            return Math.max(TOLERANCE, SOFT_SHARE * Math.min(body.capsules.get(pair.a).radius, body.capsules.get(pair.b).radius));
        }
        NpcBody.Capsule a = body.capsules.get(pair.a);
        NpcBody.Capsule b = body.capsules.get(pair.b);
        boolean soft = (leg(a) && b.trunk()) || (leg(b) && a.trunk()) || (leg(a) && leg(b) && a.side == b.side);
        // The pelvis's capsule can be a mere line (its skin is shared with the thighs): there the leg's own radius counts.
        double thinner = a.role == NpcBody.PELVIS ? b.radius : b.role == NpcBody.PELVIS ? a.radius : Math.min(a.radius, b.radius);
        return soft ? Math.max(TOLERANCE, SOFT_SHARE * thinner) : TOLERANCE;
    }

    // A leg moved against an arm that hangs still (the clip holds it): the arm cannot give way, so the contact gives as
    // for the trunk, or the hanging arm would stop the leg half way; 0 for any other pair. An arm that is moved itself
    // stays out of the leg.
    private double stillArm(NpcBody.Pair pair) {
        NpcBody.Capsule a = body.capsules.get(pair.a);
        NpcBody.Capsule b = body.capsules.get(pair.b);
        boolean still = (leg(a) && arm(b.role) && !moving[pair.b]) || (leg(b) && arm(a.role) && !moving[pair.a]);
        return still ? SOFT_SHARE * Math.min(a.radius, b.radius) : 0;
    }

    private static boolean upperArmOnTrunk(NpcBody.Capsule arm, NpcBody.Capsule trunk) {
        return arm.role == NpcBody.UPPER_ARM && trunk.role <= NpcBody.CHEST;
    }

    private static boolean leg(NpcBody.Capsule c) {
        return c.role == NpcBody.THIGH || c.role == NpcBody.SHIN || c.role == NpcBody.FOOT;
    }

    // A new frame of dt seconds after the one that showed from.
    void frame(NpcPose from, double dt) {
        if (armsFrom == null) {
            armsFrom = new NpcPose(rig);
        }
        armsFrom.set(from);
        armTurn = Math.toRadians(ARM_DEG_PER_S) * Math.min(dt, 0.1);
    }

    // The held arms' joints back to within armTurn of the last frame.
    private void slowArms(NpcPose pose, boolean[] active, boolean[] movable) {
        for (int c = 0; armsFrom != null && c < moving.length; c++) {
            NpcBody.Capsule arm = body.capsules.get(c);
            if (!arm(arm.role) || !moving[c]) {
                continue;
            }
            for (int n = arm.nodeB, tried = 0; n >= 0 && tried < 2 * JOINTS_TRIED; n = rig.parents[n], tried++) {
                if (!movable[n] || active[n] || carriesTrunk(n)) {
                    continue;
                }
                double[] was = armsFrom.rotation(n);
                double[] now = pose.rotation(n);
                double angle = turned(was, now);
                if (angle > armTurn + 1e-6) {
                    double t = armTurn / angle;
                    double sign = was[0] * now[0] + was[1] * now[1] + was[2] * now[2] + was[3] * now[3] < 0 ? -1 : 1;
                    double full = angle / 2;
                    double x = Math.sin((1 - t) * full) / Math.sin(full);
                    double y = sign * Math.sin(t * full) / Math.sin(full);
                    for (int i = 0; i < 4; i++) {
                        pose.r[n * 4 + i] = (float) (was[i] * x + now[i] * y);
                    }
                }
            }
        }
    }

    private boolean legActive(boolean[] active) {
        for (int c = 0; active != null && c < moving.length; c++) {
            if (leg(body.capsules.get(c)) && moving[c] && activeAbove(body.capsules.get(c).nodeB, active)) {
                return true;
            }
        }
        return false;
    }

    // Something takes bones over in this pose: every pair may stay as deep in contact as it is now, no deeper.
    void start(NpcPose pose) {
        if (body.empty()) {
            return;
        }
        rig.worlds(pose, world);
        body.place(world, ends);
        for (int p = 0; p < body.pairs.size(); p++) {
            allowed.start(p, Math.max(0, body.overlap(body.pairs.get(p), ends, null) - tolerance(body.pairs.get(p))), 0, 0);
        }
    }

    // The deepest overlap of any pair beyond what it may have (glTF units, 0 when none); for checks.
    double excess(NpcPose pose) {
        if (body.empty()) {
            return 0;
        }
        rig.worlds(pose, world);
        body.place(world, ends);
        double worst = 0;
        for (int p = 0; p < body.pairs.size(); p++) {
            worst = Math.max(worst, body.overlap(body.pairs.get(p), ends, null) - tolerance(body.pairs.get(p)) - allowed.allowed(p, NpcSoftBounds.SWING));
        }
        return worst;
    }

    // How deep this side's arm is in the trunk, the neck, the head and the legs beyond what it may be, all contacts together.
    double armExcess(NpcPose pose, int side) {
        rig.worlds(pose, world);
        body.place(world, ends);
        double sum = 0;
        for (NpcBody.Pair pair : body.pairs) {
            NpcBody.Capsule a = body.capsules.get(pair.a);
            NpcBody.Capsule b = body.capsules.get(pair.b);
            boolean one = arm(a.role) && a.side == side && !arm(b.role);
            boolean other = arm(b.role) && b.side == side && !arm(a.role);
            if ((one || other) && !apart(pair)) {
                sum += Math.max(0, body.overlap(pair, ends, contact) - tolerance(pair));
            }
        }
        return sum;
    }

    // The deepest overlap of any pair in this pose (glTF units), and which pair in which[0] when given; for checks.
    double deepest(NpcPose pose, int[] which) {
        rig.worlds(pose, world);
        body.place(world, ends);
        double worst = -Double.MAX_VALUE;
        for (int p = 0; p < body.pairs.size(); p++) {
            double o = body.overlap(body.pairs.get(p), ends, null);
            if (o > worst) {
                worst = o;
                if (which != null) {
                    which[0] = p;
                }
            }
        }
        return worst;
    }

    // Pushes apart what overlaps too deep, turning only bones marked movable (and not locked); settle: the allowances
    // shrink to what is left (once per frame, at its end). True when anything moved.
    boolean resolve(NpcPose pose, boolean[] movable, boolean[] locked, boolean settle) {
        return resolve(pose, movable, null, locked, SWEEPS, settle);
    }

    // The same with a given number of sweeps (one between IK passes, SWEEPS at the end of a frame); active (may be
    // null): the movable bones being solved now (a drag, a reach, a look), which give way before held poses do: of two
    // parts in contact, one that hangs from an active bone moves alone.
    boolean resolve(NpcPose pose, boolean[] movable, boolean[] active, boolean[] locked, int sweeps, boolean settle) {
        if (body.empty()) {
            return false;
        }
        boolean anyMoving = false;
        for (int c = 0; c < moving.length; c++) {
            moving[c] = moves(body.capsules.get(c), movable, locked);
            freeArm[c] = arm(body.capsules.get(c).role) && freeJoint(body.capsules.get(c), movable, locked);
            anyMoving |= moving[c];
        }
        boolean slow = legActive(active);
        boolean any = false;
        for (int sweep = 0; sweep < sweeps && anyMoving; sweep++) {
            rig.worlds(pose, world);
            body.place(world, ends);
            boolean moved = false;
            for (int p = 0; p < body.pairs.size(); p++) {
                NpcBody.Pair pair = body.pairs.get(p);
                // Only pairs with a part that can move: the others are as the clip has them.
                if ((!moving[pair.a] && !moving[pair.b]) || apart(pair)) {
                    continue;
                }
                double excess = body.overlap(pair, ends, contact) - Math.max(tolerance(pair), stillArm(pair)) - allowed.allowed(p, NpcSoftBounds.SWING);
                if (excess <= 0) {
                    continue;
                }
                double[] onA = {contact[0], contact[1], contact[2]};
                double[] onB = {contact[3], contact[4], contact[5]};
                double[] normal = normal(pair, onA, onB);
                int jointA = joint(body.capsules.get(pair.a), onA, normal, movable, locked);
                int jointB = joint(body.capsules.get(pair.b), onB, normal, movable, locked);
                if (jointA < 0 && jointB < 0) {
                    continue;
                }
                if (active != null && jointA >= 0 && jointB >= 0 && armGivesWay(pose, pair, jointA, jointB, onA, onB, normal, excess, active, movable, locked)) {
                    moved = true;
                    excess = body.overlap(pair, ends, contact) - Math.max(tolerance(pair), stillArm(pair)) - allowed.allowed(p, NpcSoftBounds.SWING);
                    if (excess <= ARM_LEFT) {
                        continue;
                    }
                    onA = new double[] {contact[0], contact[1], contact[2]};
                    onB = new double[] {contact[3], contact[4], contact[5]};
                    normal = normal(pair, onA, onB);
                }
                if (active != null && jointA >= 0 && jointB >= 0) {
                    boolean activeA = activeAbove(jointA, active);
                    boolean activeB = activeAbove(jointB, active);
                    jointA = activeB && !activeA ? -1 : jointA;
                    jointB = activeA && !activeB ? -1 : jointB;
                }
                double share = (jointA >= 0 && jointB >= 0 ? 0.5 : 1) * (excess + SLACK) / excess;
                if (jointA >= 0) {
                    push(pose, body.capsules.get(pair.a), jointA, onA, normal, excess * share, movable, locked);
                }
                if (jointB >= 0) {
                    push(pose, body.capsules.get(pair.b), jointB, onB, new double[] {-normal[0], -normal[1], -normal[2]}, excess * share, movable, locked);
                }
                if (slow) {
                    slowArms(pose, active, movable);
                }
                rig.worlds(pose, world);
                body.place(world, ends);
                moved = true;
            }
            any |= moved;
            if (!moved) {
                break;
            }
        }
        if (settle) {
            settle(pose);
        }
        return any;
    }

    // A leg being moved pushes an arm that only holds its pose out of the way (user, 2027-01-01), as far as the arm's
    // joints go; what is left after that stops the leg as any other contact. False for every other pair: an arm being
    // moved never pushes a leg.
    private boolean armGivesWay(NpcPose pose, NpcBody.Pair pair, int jointA, int jointB, double[] onA, double[] onB, double[] normal, double excess,
                                boolean[] active, boolean[] movable, boolean[] locked) {
        NpcBody.Capsule a = body.capsules.get(pair.a);
        NpcBody.Capsule b = body.capsules.get(pair.b);
        boolean activeA = activeAbove(jointA, active);
        boolean activeB = activeAbove(jointB, active);
        // Only the arm itself: its push never bends the back (a locked arm stops the leg).
        if (leg(a) && arm(b.role) && activeA && !activeB && !carriesTrunk(jointB)) {
            push(pose, b, jointB, onB, new double[] {-normal[0], -normal[1], -normal[2]}, excess + SLACK, armOnly(movable), locked);
        } else if (leg(b) && arm(a.role) && activeB && !activeA && !carriesTrunk(jointA)) {
            push(pose, a, jointA, onA, normal, excess + SLACK, armOnly(movable), locked);
        } else {
            return false;
        }
        slowArms(pose, active, movable);
        rig.worlds(pose, world);
        body.place(world, ends);
        return true;
    }

    // The trunk or head hangs from this joint (the back, the neck, the hips).
    private boolean carriesTrunk(int joint) {
        if (trunkJoints == null) {
            trunkJoints = new boolean[rig.nodeCount()];
            for (NpcBody.Capsule c : body.capsules) {
                for (int n = limb(c.role) ? -1 : c.nodeA; n >= 0; n = rig.parents[n]) {
                    trunkJoints[n] = true;
                }
            }
        }
        return trunkJoints[joint];
    }

    private boolean freeJoint(NpcBody.Capsule c, boolean[] movable, boolean[] locked) {
        for (int n = c.nodeB; n >= 0 && !carriesTrunk(n); n = rig.parents[n]) {
            if (usable(n, movable, locked)) {
                return true;
            }
        }
        return false;
    }

    private boolean[] armOnly(boolean[] movable) {
        boolean[] out = movable.clone();
        for (int n = 0; n < out.length; n++) {
            out[n] &= !carriesTrunk(n);
        }
        return out;
    }

    // The joint or one above it is active.
    private boolean activeAbove(int joint, boolean[] active) {
        for (int n = joint; n >= 0; n = rig.parents[n]) {
            if (active[n]) {
                return true;
            }
        }
        return false;
    }

    // The two capsules are too far apart to touch (their bounding spheres), a quick test before the exact one.
    private boolean apart(NpcBody.Pair pair) {
        int a = pair.a * 6;
        int b = pair.b * 6;
        double dx = (ends[a] + ends[a + 3] - ends[b] - ends[b + 3]) / 2;
        double dy = (ends[a + 1] + ends[a + 4] - ends[b + 1] - ends[b + 4]) / 2;
        double dz = (ends[a + 2] + ends[a + 5] - ends[b + 2] - ends[b + 5]) / 2;
        double reach = half(a) + half(b) + body.capsules.get(pair.a).radius + body.capsules.get(pair.b).radius;
        return dx * dx + dy * dy + dz * dz > reach * reach;
    }

    private double half(int at) {
        double dx = ends[at + 3] - ends[at];
        double dy = ends[at + 4] - ends[at + 1];
        double dz = ends[at + 5] - ends[at + 2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz) / 2;
    }

    // The capsule rides on a bone the layers drive, or below one.
    private boolean moves(NpcBody.Capsule c, boolean[] movable, boolean[] locked) {
        for (int n = c.nodeB; n >= 0; n = rig.parents[n]) {
            if (usable(n, movable, locked)) {
                return true;
            }
        }
        return false;
    }

    // The allowances shrink to what each pair overlaps now (beyond the tolerance).
    private void settle(NpcPose pose) {
        rig.worlds(pose, world);
        body.place(world, ends);
        for (int p = 0; p < body.pairs.size(); p++) {
            allowed.settle(p, NpcSoftBounds.SWING, body.overlap(body.pairs.get(p), ends, null) - tolerance(body.pairs.get(p)));
        }
    }

    // The way a's contact must go to leave b: from b's closest point to a's; when the axes cross, across both.
    private double[] normal(NpcBody.Pair pair, double[] onA, double[] onB) {
        double[] n = NpcTestMotion.unit(NpcIk.minus(onA, onB));
        if (n != null) {
            return n;
        }
        int a = pair.a * 6;
        int b = pair.b * 6;
        double[] da = {ends[a + 3] - ends[a], ends[a + 4] - ends[a + 1], ends[a + 5] - ends[a + 2]};
        double[] db = {ends[b + 3] - ends[b], ends[b + 4] - ends[b + 1], ends[b + 5] - ends[b + 2]};
        n = NpcTestMotion.unit(NpcTestMotion.cross(da, db));
        return n != null ? n : new double[] {0, 1, 0};
    }

    // The movable joint nearest the contact up the capsule's own chain (from its far end's bone), that has a lever
    // across the push; -1 for none.
    private int joint(NpcBody.Capsule c, double[] at, double[] normal, boolean[] movable, boolean[] locked) {
        for (int n = c.nodeB; n >= 0; n = rig.parents[n]) {
            if (usable(n, movable, locked) && lever(n, at, normal) > MIN_LEVER) {
                return n;
            }
        }
        return -1;
    }

    private boolean usable(int node, boolean[] movable, boolean[] locked) {
        return movable[node] && (locked == null || !locked[node]) && !limits.fixed(node);
    }

    // The part of the joint-to-contact arm across the push.
    private double lever(int node, double[] at, double[] normal) {
        double[] r = NpcIk.minus(at, NpcIk.position(world, node));
        double along = NpcIk.dot(r, normal);
        return NpcIk.length(new double[] {r[0] - normal[0] * along, r[1] - normal[1] * along, r[2] - normal[2] * along});
    }

    // Moves the contact point by distance along normal with the smallest turn of joint (and, where its limits stop it,
    // of the next movable joints up the chain).
    private void push(NpcPose pose, NpcBody.Capsule c, int joint, double[] at, double[] normal, double distance, boolean[] movable, boolean[] locked) {
        double left = distance;
        int tried = 0;
        for (int n = joint; n >= 0 && tried < JOINTS_TRIED && left > 1e-5; n = rig.parents[n]) {
            if (!usable(n, movable, locked)) {
                continue;
            }
            rig.worldsAlong(pose, n, world);
            double[] r = NpcIk.minus(at, NpcIk.position(world, n));
            double lever = lever(n, at, normal);
            if (lever <= MIN_LEVER) {
                continue;
            }
            tried++;
            double[] axis = NpcTestMotion.unit(NpcTestMotion.cross(r, normal));
            if (axis == null) {
                continue;
            }
            double angle = left / lever;
            double[] before = pose.rotation(n);
            pose.turnInWorld(n, axis, angle);
            limits.clamp(pose, n);
            double done = turned(before, pose.rotation(n)) / angle;
            left *= Math.max(0, 1 - Math.min(1, done));
        }
    }

    // The angle (radians) between two rotations.
    private static double turned(double[] a, double[] b) {
        double d = Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]);
        return 2 * Math.acos(Math.min(1, d));
    }

    // A target point for a part (capsule part, or -1 for none) moved out of every capsule it may collide with, onto the
    // surface plus the part's radius less the tolerance; the same point when it is clear.
    double[] outside(NpcPose pose, double[] target, int part) {
        if (body.empty() || part < 0) {
            return target;
        }
        rig.worlds(pose, world);
        body.place(world, ends);
        double[] p = target.clone();
        double reach = body.capsules.get(part).radius;
        for (int round = 0; round < 2; round++) {
            for (NpcBody.Pair pair : body.pairs) {
                int other = pair.a == part ? pair.b : pair.b == part ? pair.a : -1;
                if (other < 0 || sameLimb(part, other)) {
                    continue;
                }
                // A held arm gives way to a leg, so the leg's target does not go round it.
                if (leg(body.capsules.get(part)) && arm(body.capsules.get(other).role) && freeArm[other]) {
                    continue;
                }
                double d = NpcBody.toSegment(p, ends, other * 6, st);
                double need = body.capsules.get(other).radius + reach - tolerance(pair);
                if (d >= need) {
                    continue;
                }
                int o = other * 6;
                double t = st[1];
                double[] on = {ends[o] + (ends[o + 3] - ends[o]) * t, ends[o + 1] + (ends[o + 4] - ends[o + 1]) * t, ends[o + 2] + (ends[o + 5] - ends[o + 2]) * t};
                double[] out = NpcTestMotion.unit(NpcIk.minus(p, on));
                if (out == null) {
                    out = new double[] {0, 1, 0};
                }
                p = new double[] {on[0] + out[0] * need, on[1] + out[1] * need, on[2] + out[2] * need};
            }
        }
        return p;
    }

    // How far a part's target goes towards the viewer (unit direction) to lie on the front of the body parts it covers on
    // screen (not the arms: two dragged hands would push each other ever further out); negative infinity when nothing of the body lies there.
    double front(NpcPose pose, double[] target, double[] toward, int part) {
        double far = Double.NEGATIVE_INFINITY;
        if (body.empty() || part < 0) {
            return far;
        }
        rig.worlds(pose, world);
        body.place(world, ends);
        double reach = body.capsules.get(part).radius;
        for (NpcBody.Pair pair : body.pairs) {
            int other = pair.a == part ? pair.b : pair.b == part ? pair.a : -1;
            if (other < 0 || arm(body.capsules.get(other).role)) {
                continue;
            }
            int o = other * 6;
            double[] a = {ends[o], ends[o + 1], ends[o + 2]};
            double[] b = {ends[o + 3], ends[o + 4], ends[o + 5]};
            double need = body.capsules.get(other).radius + reach;
            far = Math.max(far, Math.max(leaves(target, toward, a, need), leaves(target, toward, b, need)));
            double[] axis = NpcIk.minus(b, a);
            double l2 = NpcIk.dot(axis, axis);
            if (l2 < 1e-12) {
                continue;
            }
            double[] from = NpcIk.minus(target, a);
            double s0 = NpcIk.dot(from, axis) / l2;
            double s1 = NpcIk.dot(toward, axis) / l2;
            double[] across = {from[0] - axis[0] * s0, from[1] - axis[1] * s0, from[2] - axis[2] * s0};
            double[] way = {toward[0] - axis[0] * s1, toward[1] - axis[1] * s1, toward[2] - axis[2] * s1};
            double qa = NpcIk.dot(way, way);
            double qb = NpcIk.dot(across, way);
            double root = qb * qb - qa * (NpcIk.dot(across, across) - need * need);
            if (qa > 1e-9 && root > 0) {
                double t = (-qb + Math.sqrt(root)) / qa;
                if (s0 + t * s1 >= 0 && s0 + t * s1 <= 1) {
                    far = Math.max(far, t);
                }
            }
        }
        return far;
    }

    // Where the line from p along the unit direction leaves the ball round c, or negative infinity when it misses it.
    private static double leaves(double[] p, double[] along, double[] c, double radius) {
        double[] from = NpcIk.minus(p, c);
        double b = NpcIk.dot(from, along);
        double root = b * b - NpcIk.dot(from, from) + radius * radius;
        return root > 0 ? -b + Math.sqrt(root) : Double.NEGATIVE_INFINITY;
    }

    // The capsule a grabbed or reaching node stands for: the part it carries the far end of (a hand, a foot) or, failing
    // that, the part it starts (the knee starts the shin); -1 for none.
    int partOf(int node) {
        int start = -1;
        for (int i = 0; i < body.capsules.size(); i++) {
            NpcBody.Capsule c = body.capsules.get(i);
            if (c.nodeA == node && c.nodeB == node) {
                return i;
            }
            if (c.nodeA == node && start < 0) {
                start = i;
            }
        }
        return start;
    }

    // Two capsules of one limb (same side, both arm or both leg).
    private boolean sameLimb(int a, int b) {
        NpcBody.Capsule x = body.capsules.get(a);
        NpcBody.Capsule y = body.capsules.get(b);
        return x.side >= 0 && x.side == y.side && arm(x.role) == arm(y.role) && limb(x.role) && limb(y.role);
    }

    private static boolean arm(int role) {
        return role == NpcBody.UPPER_ARM || role == NpcBody.FOREARM || role == NpcBody.HAND;
    }

    private static boolean limb(int role) {
        return role >= NpcBody.UPPER_ARM;
    }
}
