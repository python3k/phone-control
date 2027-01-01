package local.pcphone;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

// Full-body IK with contacts (user, 2026-12-31): hands, feet and knees pinned to points (the AI's npc contact, a
// sequence's keys) and planted feet (foot locking: a foot that stands keeps its place and its turn while the body moves,
// until the AI or the user lifts it), solved together in a fixed number of passes per frame. Each pass lets every limb
// reach its point (two-bone IK for a hand or foot, the thigh's aim for a knee, within the joint limits; a planted foot
// also takes its kept turn), then moves the whole body by its hips (NpcRootMover) by what the limbs could not take: the
// body shifted by the mean of the parts' remaining misses (a limb too short pulls along the line from its root joint to
// its point, a knee's thigh too long pushes along it) and turned about the hips by their torque (at most
// MAX_TURN_DEG a pass). That correction is kept for the next frame (so a pose far from the clip's is reached in a few
// frames) but eases back by itself (half life RELAX_S), so the body never drifts: only what the contacts keep asking for
// stays. The floor's lift is not kept. A pinned knee
// lays its shin back on the floor when its foot is free. Where the ankle cannot bend far enough to keep a planted foot
// flat (a deep crouch), the heel comes up and the foot rests on its ball. The floor (NpcFloor) lifts the body out of it
// at the end of each pass. Contacts fade in and out over their fade time. By role (NpcRoles). One job: solving the
// contacts. Plain Java.
final class NpcContacts {

    static final String[] PARTS = {"left-hand", "right-hand", "left-foot", "right-foot", "left-knee", "right-knee"};
    static final int PASSES = 4;
    static final double GAIN = 0.8;
    static final double MAX_TURN_DEG = 30;
    static final double RELAX_S = 0.2;

    private static final class Contact {
        double[] target;
        // A planted foot's ankle raised above its point (glTF units) where the ankle cannot bend enough to keep the foot
        // flat (a deep crouch): the heel comes up and the foot rests on its ball, as a person's does; for a hand on the
        // floor its wrist, raised as far as the hand needs to rest on the floor.
        double heel;
        // A pinned knee's free foot raised (glTF units) where it would go into the floor.
        double rise;
        double[] turn;
        double strength;
        double fade;
        boolean leaving;

        Contact(double[] target, double[] turn, double fade) {
            this.target = target;
            this.turn = turn;
            this.fade = fade;
        }
    }

    private final GlbRig rig;
    private final NpcRoles roles;
    private final Contact[] contacts = new Contact[PARTS.length];
    // Per part: the node pinned, its limb's root joint, the limb's middle joint (-1 for a knee), its reach and how high
    // the joint sits above a floor it touches (glTF units).
    private final int[] node = new int[PARTS.length];
    private final int[] root = new int[PARTS.length];
    private final int[] middle = new int[PARTS.length];
    private final double[] reach = new double[PARTS.length];
    private final double[] lift = new double[PARTS.length];
    private final double[] front;
    private double[] keptShift = {0, 0, 0};
    private double[] keptTurn = {0, 0, 0, 1};
    private final double[] restHips;
    private final float[] world;

    NpcContacts(GlbRig rig) {
        this.rig = rig;
        this.roles = NpcRoles.of(rig);
        this.world = new float[rig.nodeCount() * 16];
        this.restHips = roles.hips < 0 ? new double[] {0, 0, 0, 1} : new NpcPose(rig).worldRotation(roles.hips);
        this.front = roles.humanoid() ? new NpcRestFrame(rig, roles).front : new double[] {0, 0, 1};
        float[] rest = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        for (int s = 0; s < 2; s++) {
            limb(s, roles.hand[s], roles.upperArm[s], roles.forearm[s], rest);
            limb(2 + s, roles.foot[s], roles.thigh[s], roles.shin[s], rest);
            limb(4 + s, roles.shin[s], roles.thigh[s], -1, rest);
        }
    }

    private void limb(int part, int end, int start, int mid, float[] rest) {
        node[part] = end;
        root[part] = start;
        middle[part] = mid;
        if (end < 0 || start < 0) {
            node[part] = -1;
            return;
        }
        double[] a = NpcIk.position(rest, start);
        double[] c = NpcIk.position(rest, end);
        if (mid >= 0) {
            double[] b = NpcIk.position(rest, mid);
            reach[part] = NpcIk.length(NpcIk.minus(b, a)) + NpcIk.length(NpcIk.minus(c, b));
        } else {
            reach[part] = NpcIk.length(NpcIk.minus(c, a));
        }
    }

    // How high each part's joint sits above the floor it touches: a foot's ankle as at rest, a hand its capsule's radius,
    // a knee the thicker of its thigh's and shin's (a twentieth of the reach without a body).
    void lifts(NpcBody body, NpcFigureAxes axes) {
        footCapsules(body);
        float[] rest = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        for (int p = 0; p < PARTS.length; p++) {
            if (node[p] < 0) {
                continue;
            }
            if (p == 2 || p == 3) {
                lift[p] = Math.max(0, axes.height(NpcIk.position(rest, node[p])));
                continue;
            }
            lift[p] = body == null || body.empty() ? reach[p] / 20 : 0;
            for (int i = 0; body != null && i < body.capsules.size(); i++) {
                NpcBody.Capsule c = body.capsules.get(i);
                boolean near = p < 2 ? c.role == NpcBody.HAND : c.role == NpcBody.SHIN || c.role == NpcBody.THIGH;
                if (near && c.side == p % 2) {
                    lift[p] = Math.max(lift[p], c.radius);
                }
            }
        }
    }

    // The part by its name (left-hand, right-foot, left-knee...), -1 for none or one this rig lacks.
    int part(String name) {
        for (int p = 0; p < PARTS.length; p++) {
            if (PARTS[p].equalsIgnoreCase(name) && node[p] >= 0) {
                return p;
            }
        }
        return -1;
    }

    // The part pinned by this node (a hand, foot or knee joint), -1 for none.
    int partOf(int n) {
        for (int p = 0; p < PARTS.length; p++) {
            if (node[p] == n && n >= 0) {
                return p;
            }
        }
        return -1;
    }

    boolean any() {
        for (Contact c : contacts) {
            if (c != null) {
                return true;
            }
        }
        return false;
    }

    boolean planted(int part) {
        return contacts[part] != null && !contacts[part].leaving && contacts[part].turn != null;
    }

    boolean has(int part) {
        return contacts[part] != null && !contacts[part].leaving;
    }

    // Pins a part to a glTF point (raised off the floor by the part's lift), fading in over fade seconds.
    void pin(int part, double[] target, NpcFloor floor, NpcFigureAxes axes, double fade) {
        double[] raised = floor.raise(target, lift[part], axes);
        Contact c = contacts[part];
        if (c == null || c.leaving) {
            c = new Contact(raised, null, fade);
            contacts[part] = c;
        }
        c.target = raised;
        c.turn = null;
        c.fade = fade;
        c.leaving = false;
        if (fade <= 0) {
            c.strength = 1;
        }
    }

    // A part held at a point with a given strength, at once (a sequence's sample); strength 0 lets go.
    void hold(int part, double[] target, double strength, NpcFloor floor, NpcFigureAxes axes) {
        if (strength <= 1e-6) {
            contacts[part] = null;
            return;
        }
        pin(part, target, floor, axes, 0);
        contacts[part].strength = Math.min(1, strength);
    }

    // Plants a foot (or pins any part) where it is in this pose, with its world turn kept: at full strength at once.
    void plant(int part, NpcPose pose) {
        rig.worldsAlong(pose, node[part], world);
        Contact c = new Contact(NpcIk.position(world, node[part]), pose.worldRotation(node[part]), 0);
        c.strength = 1;
        contacts[part] = c;
    }

    void release(int part, double fade) {
        Contact c = contacts[part];
        if (c != null) {
            c.leaving = true;
            c.fade = fade;
        }
    }

    void clear(double fade) {
        for (int p = 0; p < PARTS.length; p++) {
            release(p, fade);
        }
    }

    void advance(double dt) {
        for (int p = 0; p < PARTS.length; p++) {
            Contact c = contacts[p];
            if (c == null) {
                continue;
            }
            double aim = c.leaving ? 0 : 1;
            if (!c.leaving && c.fade <= 0) {
                continue;
            }
            c.strength = c.fade <= 0 ? aim : c.strength + Math.signum(aim - c.strength) * Math.min(Math.abs(aim - c.strength), dt / c.fade);
            if (c.leaving && c.strength <= 1e-6) {
                contacts[p] = null;
            }
        }
        double keep = Math.pow(0.5, dt / RELAX_S);
        keptShift = NpcRestFrame.scale(keptShift, keep);
        float[] q = {(float) keptTurn[0], (float) keptTurn[1], (float) keptTurn[2], (float) keptTurn[3]};
        NpcPose.slerp(new float[] {0, 0, 0, 1}, 0, q, 0, (float) keep, q, 0);
        keptTurn = NpcIk.length(keptShift) < 1e-6 && Math.abs(q[3]) > 1 - 1e-7 ? new double[] {0, 0, 0, 1} : new double[] {q[0], q[1], q[2], q[3]};
        if (NpcIk.length(keptShift) < 1e-6) {
            keptShift = new double[] {0, 0, 0};
        }
    }

    boolean busy() {
        return any() || NpcIk.length(keptShift) > 1e-6 || Math.abs(keptTurn[3]) < 1 - 1e-7;
    }

    // The contacts solved into the pose (see above), with the floor when floorNow.
    void solve(NpcPose pose, NpcLimits limits, boolean[] locked, NpcFloor floor, NpcBody body, double[] ends, NpcFigureAxes axes, boolean floorNow) {
        int hips = roles.hips;
        if (hips < 0) {
            return;
        }
        boolean any = any();
        boolean floored = floorNow && floor.on;
        NpcRootMover.move(pose, hips, keptShift, keptTurn);
        for (int pass = 0; pass < PASSES; pass++) {
            if (any) {
                limbs(pose, limits, locked, axes);
                if (floored && body != null) {
                    rig.worlds(pose, world);
                    heels(floor, body, ends, axes);
                    // The limbs follow a raised heel first: only what they then still miss moves the body.
                    limbs(pose, limits, locked, axes);
                }
                rig.worlds(pose, world);
                correctRoot(pose, hips, axes);
                limbs(pose, limits, locked, axes);
            }
            if (floored) {
                rig.worlds(pose, world);
                double depth = floor.depth(rig, world, body, ends, jointsForFloor(), axes);
                if (depth > 0) {
                    NpcRootMover.move(pose, hips, NpcRestFrame.scale(axes.y, depth), null);
                }
            } else if (!any) {
                break;
            }
        }
    }

    // Per side, the body's foot capsules and hand capsules (empty without a fitted body).
    private int[][] feet = {{}, {}};
    private int[][] hands = {{}, {}};

    private void footCapsules(NpcBody body) {
        for (int s = 0; s < 2; s++) {
            feet[s] = capsules(body, NpcBody.FOOT, s);
            hands[s] = capsules(body, NpcBody.HAND, s);
        }
    }

    private static int[] capsules(NpcBody body, int role, int side) {
        java.util.List<Integer> list = new java.util.ArrayList<>();
        for (int i = 0; body != null && i < body.capsules.size(); i++) {
            if (body.capsules.get(i).role == role && body.capsules.get(i).side == side) {
                list.add(i);
            }
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    // Parts that rest on the floor raised by how far their capsules went below it, or lowered back by how far they stand
    // above it: a planted foot's heel, a pinned knee's free foot (its shin), a hand pinned on the floor (its wrist).
    private void heels(NpcFloor floor, NpcBody body, double[] ends, NpcFigureAxes axes) {
        body.place(world, ends);
        for (int s = 0; s < 2; s++) {
            Contact foot = contacts[2 + s];
            Contact knee = contacts[4 + s];
            Contact hand = contacts[s];
            if (foot != null && foot.turn != null && feet[s].length > 0) {
                foot.heel = Math.max(0, foot.heel + floor.below(lowest(body, ends, feet[s], axes), axes));
            } else if (foot == null && knee != null && feet[s].length > 0) {
                knee.rise = Math.max(0, knee.rise + floor.below(lowest(body, ends, feet[s], axes), axes));
            }
            if (hand != null && hands[s].length > 0 && axes.height(hand.target) < 2 * lift[s] + reach[s] * 0.05) {
                hand.heel = Math.max(0, hand.heel + floor.below(lowest(body, ends, hands[s], axes), axes));
            }
        }
    }

    private static double lowest(NpcBody body, double[] ends, int[] capsules, NpcFigureAxes axes) {
        double low = Double.MAX_VALUE;
        for (int i : capsules) {
            double r = body.capsules.get(i).radius;
            low = Math.min(low, axes.height(new double[] {ends[i * 6], ends[i * 6 + 1], ends[i * 6 + 2]}) - r);
            low = Math.min(low, axes.height(new double[] {ends[i * 6 + 3], ends[i * 6 + 4], ends[i * 6 + 5]}) - r);
        }
        return low;
    }

    private double[] aim(Contact c, NpcFigureAxes axes) {
        return c.heel <= 0 ? c.target : NpcRestFrame.add(c.target, NpcRestFrame.scale(axes.y, c.heel));
    }

    private int[] floorJoints;

    int[] jointsForFloor() {
        if (floorJoints == null) {
            java.util.List<Integer> list = new java.util.ArrayList<>();
            for (int n = 0; n < rig.nodeCount(); n++) {
                if (n != roles.hips && roles.descends(n, roles.hips)) {
                    list.add(n);
                }
            }
            floorJoints = new int[list.size()];
            for (int i = 0; i < floorJoints.length; i++) {
                floorJoints[i] = list.get(i);
            }
        }
        return floorJoints;
    }

    // The body moved by what the limbs could not take (see above).
    private void correctRoot(NpcPose pose, int hips, NpcFigureAxes axes) {
        double[] pivot = NpcIk.position(world, hips);
        double[] shift = {0, 0, 0};
        double[] torque = {0, 0, 0};
        double lever = 0;
        double weight = 0;
        for (int p = 0; p < PARTS.length; p++) {
            Contact c = contacts[p];
            if (c == null || c.strength <= 0) {
                continue;
            }
            double[] end = NpcIk.position(world, node[p]);
            double[] target = aim(c, axes);
            double[] e = NpcRestFrame.scale(stretch(p, target, NpcIk.minus(target, end)), c.strength);
            weight += c.strength;
            shift = NpcRestFrame.add(shift, e);
            double[] r = NpcIk.minus(end, pivot);
            torque = NpcRestFrame.add(torque, NpcTestMotion.cross(r, e));
            lever += c.strength * NpcIk.dot(r, r);
        }
        if (weight <= 0) {
            return;
        }
        double[] move = NpcRestFrame.scale(shift, GAIN / weight);
        double[] turn = null;
        double size = NpcIk.length(torque);
        if (lever > 1e-9 && size > 1e-12) {
            double angle = Math.min(Math.toRadians(MAX_TURN_DEG), GAIN * size / lever);
            turn = NpcPose.axisAngle(NpcRestFrame.scale(torque, 1 / size), angle);
            keptTurn = NpcPose.multiply(turn, keptTurn);
        }
        keptShift = NpcRestFrame.add(keptShift, move);
        NpcRootMover.move(pose, hips, move, turn);
    }

    // What a part asks of the body: where its limb is too short (or, for a knee, too long) for the point, the pull along
    // the line from the limb's root joint to the point, which says which way the body must go; else the part's miss.
    private double[] stretch(int p, double[] target, double[] miss) {
        double[] towards = NpcIk.minus(target, NpcIk.position(world, root[p]));
        double distance = NpcIk.length(towards);
        double far = middle[p] >= 0 ? reach[p] * 0.98 : reach[p];
        double excess = distance > far ? distance - far : middle[p] < 0 ? distance - far : 0;
        if (distance < 1e-9 || Math.abs(excess) <= NpcIk.length(miss)) {
            return miss;
        }
        return NpcRestFrame.scale(towards, excess / distance);
    }

    // Each limb reaches its point (and a planted foot takes its turn), weighted by its contact's strength.
    private void limbs(NpcPose pose, NpcLimits limits, boolean[] locked, NpcFigureAxes axes) {
        for (int p = 0; p < PARTS.length; p++) {
            Contact c = contacts[p];
            if (c == null || c.strength <= 0) {
                continue;
            }
            if (middle[p] >= 0) {
                NpcIk.reach(pose, root[p], middle[p], node[p], aim(c, axes), c.strength, limits, locked, 1, null);
                if (p < 2 && c.turn == null && axes.height(c.target) < 2 * lift[p] + reach[p] * 0.05) {
                    flatHand(pose, p, c, limits, locked, axes);
                }
            } else if (locked == null || !locked[root[p]]) {
                rig.worldsAlong(pose, node[p], world);
                double[] joint = NpcIk.position(world, root[p]);
                double[] turn = NpcIk.fromTo(NpcIk.minus(NpcIk.position(world, node[p]), joint), NpcIk.minus(c.target, joint));
                if (turn != null) {
                    NpcIk.turn(pose, root[p], new double[] {turn[0], turn[1], turn[2]}, turn[3] * c.strength, limits, locked);
                }
                if (contacts[p - 2] == null) {
                    layShin(pose, p, c, limits, locked, axes);
                }
            }
            if (c.turn != null && (locked == null || !locked[node[p]])) {
                int parent = rig.parents[node[p]];
                double[] local = NpcPose.multiply(NpcPose.conjugate(pose.worldRotation(parent)), c.turn);
                float[] wanted = {(float) local[0], (float) local[1], (float) local[2], (float) local[3]};
                NpcPose.slerp(pose.r, node[p] * 4, wanted, 0, (float) c.strength, pose.r, node[p] * 4);
                limits.clamp(pose, node[p]);
            }
        }
    }

    // A pinned knee's shin laid back along the floor (its foot behind it, raised by the foot's lift), as in kneeling.
    private void layShin(NpcPose pose, int p, Contact c, NpcLimits limits, boolean[] locked, NpcFigureAxes axes) {
        int knee = node[p];
        int foot = node[p - 2];
        if (foot < 0 || (locked != null && locked[knee])) {
            return;
        }
        rig.worldsAlong(pose, foot, world);
        double[] k = NpcIk.position(world, knee);
        double[] f = NpcIk.position(world, foot);
        double[] up = axes.y;
        double[] facing = turnedFront(pose);
        double[] back = NpcIk.minus(new double[] {0, 0, 0}, NpcIk.minus(facing, NpcRestFrame.scale(up, NpcIk.dot(facing, up))));
        double[] backUnit = NpcTestMotion.unit(back);
        if (backUnit == null) {
            return;
        }
        double shin = NpcIk.length(NpcIk.minus(f, k));
        double height = Math.min(shin * 0.9, Math.max(lift[p - 2] + c.rise - axes.height(k), -shin * 0.9));
        double flat = Math.sqrt(Math.max(0, shin * shin - height * height));
        double[] want = NpcRestFrame.add(NpcRestFrame.scale(backUnit, flat), NpcRestFrame.scale(up, height));
        double[] turn = NpcIk.fromTo(NpcIk.minus(f, k), want);
        if (turn != null) {
            NpcIk.turn(pose, knee, new double[] {turn[0], turn[1], turn[2]}, turn[3] * c.strength, limits, locked);
        }
        int toes = roles.toes[p % 2];
        if (toes >= 0 && (locked == null || !locked[foot])) {
            rig.worldsAlong(pose, toes, world);
            double[] along = NpcIk.minus(NpcIk.position(world, toes), NpcIk.position(world, foot));
            double[] flatBack = NpcRestFrame.add(backUnit, NpcRestFrame.scale(up, -0.2));
            double[] footTurn = NpcIk.fromTo(along, flatBack);
            if (footTurn != null) {
                NpcIk.turn(pose, foot, new double[] {footTurn[0], footTurn[1], footTurn[2]}, footTurn[3] * c.strength, limits, locked);
            }
        }
    }

    // A hand on the floor laid flat, its fingers forward along the floor (the wrist bends back), as on all fours.
    private void flatHand(NpcPose pose, int p, Contact c, NpcLimits limits, boolean[] locked, NpcFigureAxes axes) {
        int hand = node[p];
        int[] middleFinger = roles.fingers[p][2];
        int tip = middleFinger.length > 0 && middleFinger[0] >= 0 ? middleFinger[0] : -1;
        if (tip < 0 || (locked != null && locked[hand])) {
            return;
        }
        rig.worldsAlong(pose, tip, world);
        double[] along = NpcIk.minus(NpcIk.position(world, tip), NpcIk.position(world, hand));
        double[] facing = turnedFront(pose);
        double[] flat = NpcTestMotion.unit(NpcIk.minus(facing, NpcRestFrame.scale(axes.y, NpcIk.dot(facing, axes.y))));
        if (flat == null) {
            return;
        }
        double[] turn = NpcIk.fromTo(along, flat);
        if (turn != null) {
            NpcIk.turn(pose, hand, new double[] {turn[0], turn[1], turn[2]}, turn[3] * c.strength, limits, locked);
        }
    }

    // The body's front now: its rest front turned as the hips are turned.
    private double[] turnedFront(NpcPose pose) {
        double[] now = pose.worldRotation(roles.hips);
        double[] rest = restHips;
        double[] q = NpcPose.multiply(now, NpcPose.conjugate(rest));
        return NpcPose.rotate(q, front);
    }

    // Marks the bones the contacts turn (for the collisions: they give way like drags).
    void mark(boolean[] movable, boolean[] active) {
        for (int p = 0; p < PARTS.length; p++) {
            if (contacts[p] == null || contacts[p].leaving) {
                continue;
            }
            for (int n : new int[] {root[p], middle[p], node[p]}) {
                if (n >= 0) {
                    movable[n] = true;
                    active[n] = true;
                }
            }
        }
    }

    // For undo: the parts held now, {target (glTF), turn or null}.
    Map<Integer, double[][]> save() {
        Map<Integer, double[][]> out = new LinkedHashMap<>();
        for (int p = 0; p < PARTS.length; p++) {
            Contact c = contacts[p];
            if (c != null && !c.leaving) {
                out.put(p, new double[][] {c.target.clone(), c.turn == null ? null : c.turn.clone()});
            }
        }
        return out;
    }

    void restore(Map<Integer, double[][]> saved) {
        keptShift = new double[] {0, 0, 0};
        keptTurn = new double[] {0, 0, 0, 1};
        for (int p = 0; p < PARTS.length; p++) {
            double[][] s = saved.get(p);
            if (s == null) {
                contacts[p] = null;
            } else {
                Contact c = new Contact(s[0].clone(), s[1] == null ? null : s[1].clone(), 0);
                c.strength = 1;
                contacts[p] = c;
            }
        }
    }

    // {"left-hand": {"at": [x, y, z], "planted": false}, ...} in the figure frame.
    String json(NpcFigureAxes axes) {
        StringBuilder out = new StringBuilder("{");
        for (int p = 0; p < PARTS.length; p++) {
            Contact c = contacts[p];
            if (c == null || c.leaving) {
                continue;
            }
            double[] f = axes.figure(c.target);
            out.append(out.length() > 1 ? "," : "").append('"').append(PARTS[p]).append("\":")
                .append(String.format(Locale.ROOT, "{\"at\":[%.3f,%.3f,%.3f],\"planted\":%s}", f[0], f[1], f[2], c.turn != null));
        }
        return out.append('}').toString();
    }
}
