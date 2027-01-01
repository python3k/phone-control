package local.pcphone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Pose mode's fingers, whatever view draws the NPC (it hands in NpcScreen frames and raw finger events in pixels and
// milliseconds): where the fingers land decides the gesture (user, 2026-12-30).
//  - A finger that lands ON a body part (a joint, or the bone between two, within HIT_DP of the finger) drags it; two
//    fingers on parts of two limbs drag both.
//  - Two fingers on the same limb twist and bend it (user, 2026-12-31; NpcTwistBend does the turning): on two of its
//    parts, turning the pair turns the limb's upper joint about its own axis and moving them closer or apart bends or
//    straightens its middle joint; both on one part, turning the pair turns that part about its own axis.
//  - Of two fingers on two parts of one limb, one that stays still holds its joint in its place: the other moves the
//    part below it, so a finger on the elbow and one on the wrist fold the forearm (user, 2027-01-01). Both moving
//    twist and bend as above.
//  - A finger in the air does nothing, alone or with others (user, 2027-01-01): in the air is further than EDGE_DP
//    outside the body's outline (its capsules) and further than BONE_DP from every joint and bone.
//  - Holding one finger still on a part for LONG_PRESS_MS and letting go toggles that part's lock; moving it after all
//    drags, and with two fingers down nothing locks (user, 2027-01-01).
// The results go to Actions in glTF points; the NPC's animator does the moving (NpcAnimator.grab, drag, release).
// Body parts are the skin's joints, without the face (below the head), fingers, toes, the skeleton's base (dragging
// a limb never turns or moves the whole body; the hips themselves are the root's handle, NpcFreePose) and helper bones between two joints (a finger on the shin picks the knee or the
// ankle, whichever end is nearer; the shin stays straight), all by role (NpcRoles). Plain Java.
final class NpcPoseGestures {

    static final float HIT_DP = 48;
    static final float BONE_DP = 24;
    static final float EDGE_DP = 8;
    static final long LONG_PRESS_MS = 500;
    static final float SLOP_DP = 8;

    interface Actions {
        void grab(int finger, int node, double[] target);

        // After a one-finger grab: the direction to the viewer (glTF, unit) at the grabbed part.
        default void seenFrom(int finger, double[] toward) {
        }

        void drag(int finger, double[] target);

        void release(int finger);

        void toggleLock(int node);

        void hint(String text);

        // As grab, with the joint pin (above node on the same limb) held in its place by another finger.
        default void grabHolding(int finger, int node, int pin, double[] target) {
            grab(finger, node, target);
        }

        // A twist or bend of the parts under two fingers (the same part for a turn about its own axis): degrees the
        // pair's turn on screen since it began (counter-clockwise positive), spread its distance over the starting one,
        // toward the direction to the viewer (glTF).
        void twist(int node, int other, double degrees, double spread, double[] toward);

        void twistEnd();
    }

    // Two fingers on the same limb.
    private static final class Twist {
        final int a;
        final int b;
        final double angle;
        final double distance;
        // Where the two came down as a pair, and what they turned out to do.
        float ax;
        float ay;
        float bx;
        float by;
        boolean pair;
        boolean holding;

        Twist(int a, int b, double angle, double distance) {
            this.a = a;
            this.b = b;
            this.angle = angle;
            this.distance = distance;
        }
    }

    private static final class Finger {
        final int id;
        final float downX;
        final float downY;
        final long downMs;
        float x;
        float y;
        int node;
        boolean moved;
        boolean held;
        boolean ignored;
        boolean grabbing;
        float depth;
        float startX;
        float startY;

        Finger(int id, float x, float y, long ms) {
            this.id = id;
            this.downX = x;
            this.downY = y;
            this.x = x;
            this.y = y;
            this.downMs = ms;
        }
    }

    private final GlbRig rig;
    private final Actions actions;
    private final float hitPx;
    private final float bonePx;
    private final float edgePx;
    private final float slopPx;
    final boolean[] grabbable;
    private final int[] link;
    private final int[] limb;
    private final int[][] torso;
    private final NpcBody body;
    private final double[] bodyEnds;
    private final boolean[] trunk;
    private final int head;
    private final Map<Integer, Finger> fingers = new LinkedHashMap<>();
    private Twist twist;
    private NpcScreen screen;

    NpcPoseGestures(GlbRig rig, float pixelsPerDp, Actions actions) {
        this(rig, null, pixelsPerDp, actions);
    }

    // body: the figure's fitted capsules (NpcBodyFit), whose trunk hides what lies behind it; null or empty: capsules
    // of TORSO_RADIUS round the trunk's bones stand in.
    NpcPoseGestures(GlbRig rig, NpcBody body, float pixelsPerDp, Actions actions) {
        this.rig = rig;
        this.body = body;
        this.bodyEnds = body == null ? null : new double[body.capsules.size() * 6];
        this.actions = actions;
        this.hitPx = HIT_DP * pixelsPerDp;
        this.bonePx = BONE_DP * pixelsPerDp;
        this.edgePx = EDGE_DP * pixelsPerDp;
        this.slopPx = SLOP_DP * pixelsPerDp;
        this.grabbable = grabbable(rig);
        this.link = links(rig, grabbable);
        this.limb = limbs(rig);
        this.torso = torso(rig);
        this.trunk = base(rig);
        this.head = NpcRoles.of(rig).head;
        for (int n = head; n >= 0; n = rig.parents[n]) {
            trunk[n] = true;
        }
    }

    // The newest frame drawn.
    void frame(NpcScreen frame) {
        this.screen = frame;
    }

    // ---- which parts ----

    static boolean[] grabbable(GlbRig rig) {
        boolean[] out = new boolean[rig.nodeCount()];
        NpcRoles roles = NpcRoles.of(rig);
        boolean[] base = base(rig);
        boolean[] helper = helpers(rig, roles);
        for (int j = 0; j < rig.jointCount; j++) {
            int n = rig.paletteNodes[j];
            boolean face = roles.head >= 0 && n != roles.head && roles.descends(n, roles.head);
            out[n] = !small(rig, roles, n) && !face && !base[n] && !helper[n];
        }
        if (roles.humanoid()) {
            out[roles.hips] = true;
        }
        return out;
    }

    // Fingers and what else hangs below a hand, toes, and breast bones: too small to grab.
    private static boolean small(GlbRig rig, NpcRoles roles, int n) {
        for (int s = 0; s < 2; s++) {
            if ((roles.hand[s] >= 0 && n != roles.hand[s] && roles.descends(n, roles.hand[s]))
                || (roles.foot[s] >= 0 && n != roles.foot[s] && roles.descends(n, roles.foot[s]))) {
                return true;
            }
        }
        return roles.finger(n) || rig.names[n].toLowerCase(Locale.ROOT).contains("breast");
    }

    // Helper bones between two real joints, by role: a limb's twist bones (the second upper arm, forearm, thigh and shin
    // bones, which only twist or stay still), the shoulder girdle past its first bone (shoulder01), the bones between the
    // hips and a thigh (the pelvis bones): no grab target of their own.
    static boolean[] helpers(GlbRig rig, NpcRoles roles) {
        boolean[] out = new boolean[rig.nodeCount()];
        for (int s = 0; s < 2; s++) {
            int[][] segments = {{roles.upperArm[s], roles.forearm[s]}, {roles.forearm[s], roles.hand[s]}, {roles.thigh[s], roles.shin[s]},
                {roles.shin[s], roles.foot[s]}, {roles.hips, roles.thigh[s]}};
            for (int[] segment : segments) {
                for (int n : roles.twistBones(segment[0], segment[1])) {
                    out[n] = true;
                }
            }
            for (int i = 1; i < roles.girdle[s].length; i++) {
                out[roles.girdle[s][i]] = true;
            }
        }
        return out;
    }

    // For each grab target, the nearest grab target above it (past helper bones), the other end of the bone the finger
    // can land on; -1 for none.
    static int[] links(GlbRig rig, boolean[] grabbable) {
        NpcRoles roles = NpcRoles.of(rig);
        boolean[] helper = helpers(rig, roles);
        int[] out = new int[rig.nodeCount()];
        for (int n = 0; n < out.length; n++) {
            out[n] = -1;
            if (!grabbable[n]) {
                continue;
            }
            for (int m = rig.parents[n]; m >= 0; m = rig.parents[m]) {
                if (m == roles.hips) {
                    break;
                }
                if (grabbable[m]) {
                    out[n] = m;
                    break;
                }
                if (!helper[m]) {
                    break;
                }
            }
        }
        return out;
    }

    // The skeleton's base: the lowest node that holds both the head and the legs, and everything above it.
    static boolean[] base(GlbRig rig) {
        boolean[] out = new boolean[rig.nodeCount()];
        NpcRoles roles = NpcRoles.of(rig);
        int head = roles.head;
        int foot = roles.foot[NpcRoles.LEFT] >= 0 ? roles.foot[NpcRoles.LEFT] : roles.foot[NpcRoles.RIGHT];
        int lowest = -1;
        if (head >= 0 && foot >= 0) {
            for (int n = head; n >= 0; n = rig.parents[n]) {
                if (descends(rig, foot, n)) {
                    lowest = n;
                    break;
                }
            }
        }
        if (lowest < 0) {
            for (int n = 0; n < rig.nodeCount(); n++) {
                out[n] = rig.parents[n] < 0;
            }
            return out;
        }
        for (int n = lowest; n >= 0; n = rig.parents[n]) {
            out[n] = true;
        }
        return out;
    }

    // node lies below (or is) ancestor.
    static boolean descends(GlbRig rig, int node, int ancestor) {
        for (int n = node; n >= 0; n = rig.parents[n]) {
            if (n == ancestor) {
                return true;
            }
        }
        return false;
    }

    // For each node, its limb: the child of a trunk node (the base, or an ancestor of the head) it hangs from; trunk
    // nodes are their own.
    static int[] limbs(GlbRig rig) {
        boolean[] trunk = base(rig).clone();
        int head = NpcRoles.of(rig).head;
        for (int n = head; n >= 0; n = rig.parents[n]) {
            trunk[n] = true;
        }
        int[] out = new int[rig.nodeCount()];
        for (int n = 0; n < out.length; n++) {
            out[n] = n;
            if (trunk[n]) {
                continue;
            }
            int m = n;
            while (rig.parents[m] >= 0 && !trunk[rig.parents[m]]) {
                m = rig.parents[m];
            }
            out[n] = m;
        }
        return out;
    }

    // The part under (x, y), the near side first: of the joints and bones within the hit radius (a bone counts as its
    // nearer end) not hidden behind the torso, those within NEAR_SIDE of the nearest one's depth, and of them the one
    // nearest the finger on screen (so the elbow under the finger beats a wrist beside it that is only a little nearer);
    // -1 if none.
    int hit(float x, float y) {
        NpcScreen s = screen;
        if (s == null) {
            return -1;
        }
        List<double[]> found = new ArrayList<>();
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (!grabbable[n]) {
                continue;
            }
            float[] p = s.node(n);
            double d = Math.hypot(p[0] - x, p[1] - y);
            if (d < hitPx && !hidden(s, n, p[0], p[1], p[2])) {
                found.add(new double[] {n, d, p[2]});
            }
            int parent = link[n];
            if (parent >= 0) {
                float[] q = s.node(parent);
                double vx = p[0] - q[0];
                double vy = p[1] - q[1];
                double length = vx * vx + vy * vy;
                if (length > 1) {
                    double t = Math.max(0, Math.min(1, ((x - q[0]) * vx + (y - q[1]) * vy) / length));
                    float sx = (float) (q[0] + t * vx);
                    float sy = (float) (q[1] + t * vy);
                    float depth = (float) (q[2] + t * (p[2] - q[2]));
                    int end = t >= 0.5 ? n : parent;
                    double ds = Math.hypot(sx - x, sy - y);
                    if (ds < hitPx && !hidden(s, end, sx, sy, depth)) {
                        found.add(new double[] {end, ds, depth});
                    }
                }
            }
        }
        // Anywhere on the head is the head, however far its joint is on a zoomed-in screen.
        boolean onHead = body != null && head >= 0 && grabbable[head] && within(s, body.touchHead, x, y);
        if (onHead) {
            float[] p = s.node(head);
            found.add(new double[] {head, Math.hypot(p[0] - x, p[1] - y), p[2]});
        }
        double nearest = Double.MAX_VALUE;
        for (double[] one : found) {
            nearest = Math.min(nearest, one[1]);
        }
        if (nearest > bonePx && !onHead && !onBody(s, x, y)) {
            return -1;
        }
        return pick(s, found);
    }

    // The finger lies within the figure's outline on screen (its fitted capsules, EDGE_DP wider); without a fitted body
    // the distance to the bones alone counts.
    private boolean onBody(NpcScreen s, float x, float y) {
        return body == null || body.capsules.isEmpty() || within(s, body.capsules, x, y);
    }

    private boolean within(NpcScreen s, List<NpcBody.Capsule> capsules, float x, float y) {
        for (NpcBody.Capsule capsule : capsules) {
            double[] ends = new double[6];
            NpcBody.point(s.world, capsule.nodeA, capsule.localA, ends, 0);
            NpcBody.point(s.world, capsule.nodeB, capsule.localB, ends, 3);
            float[] a = s.screen(ends[0], ends[1], ends[2]);
            float[] b = s.screen(ends[3], ends[4], ends[5]);
            double vx = b[0] - a[0];
            double vy = b[1] - a[1];
            double l2 = vx * vx + vy * vy;
            double t = l2 < 1e-6 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * vx + (y - a[1]) * vy) / l2));
            double radius = capsule.radius / s.unitsPerPixel(a[2] + t * (b[2] - a[2]));
            if (Math.hypot(a[0] + t * vx - x, a[1] + t * vy - y) <= radius + edgePx) {
                return true;
            }
        }
        return false;
    }

    // How far behind the nearest candidate (in the figure's units, a share of the trunk's length) a part still counts as
    // the near side.
    static final double NEAR_SIDE = 0.25;

    // Candidates {node, pixels from the finger, depth}: within the near-side tolerance of the nearest, the one nearest
    // on screen; -1 for none.
    private int pick(NpcScreen s, List<double[]> found) {
        if (found.isEmpty()) {
            return -1;
        }
        double nearest = Double.MAX_VALUE;
        for (double[] one : found) {
            nearest = Math.min(nearest, one[2]);
        }
        double tolerance = nearSide(s);
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (double[] one : found) {
            if (one[2] <= nearest + tolerance && one[1] < bestDistance - 1e-6) {
                bestDistance = one[1];
                best = (int) one[0];
            }
        }
        return best;
    }

    // NEAR_SIDE of the trunk's length (or of the skeleton's height without a torso) as a depth difference.
    private double nearSide(NpcScreen s) {
        double length = torsoLength(s);
        if (length <= 0) {
            double low = Double.MAX_VALUE;
            double high = -Double.MAX_VALUE;
            for (int n = 0; n < rig.nodeCount(); n++) {
                low = Math.min(low, s.world[n * 16 + 13]);
                high = Math.max(high, s.world[n * 16 + 13]);
            }
            length = Math.max(1e-6, high - low) / 4;
        }
        double[] toward = s.towardsViewer();
        float[] a = s.screen(0, 0, 0);
        float[] b = s.screen(toward[0], toward[1], toward[2]);
        return Math.abs(a[2] - b[2]) * NEAR_SIDE * length;
    }

    private double torsoLength(NpcScreen s) {
        double length = 0;
        for (int[] bone : torso) {
            length += NpcIk.length(NpcIk.minus(NpcIk.position(s.world, bone[1]), NpcIk.position(s.world, bone[0])));
        }
        return length;
    }

    // The torso as capsules round its bones (the trunk below the neck), radius TORSO_RADIUS of the trunk's length: its
    // length sets the near-side tolerance, and it hides parts behind it when the figure has no fitted body (NpcBody).
    static final double TORSO_RADIUS = 0.25;

    static int[][] torso(GlbRig rig) {
        NpcRoles roles = NpcRoles.of(rig);
        int head = roles.head;
        boolean[] base = base(rig);
        List<int[]> bones = new ArrayList<>();
        for (int n = head < 0 ? -1 : rig.parents[head]; n >= 0; n = rig.parents[n]) {
            int parent = rig.parents[n];
            if (parent < 0 || (base[n] && base[parent])) {
                break;
            }
            if (!neck(roles, n)) {
                bones.add(new int[] {parent, n});
            }
        }
        return bones.toArray(new int[0][]);
    }

    private static boolean neck(NpcRoles roles, int n) {
        for (int m : roles.neckChain) {
            if (m == n) {
                return true;
            }
        }
        return false;
    }

    // A point of part node at pixel (x, y), depth, lies behind the torso's front surface there.
    boolean hidden(NpcScreen s, int node, float x, float y, float depth) {
        if (trunk[node]) {
            return false;
        }
        if (body != null && !body.capsules.isEmpty()) {
            return hiddenByBody(s, x, y, depth);
        }
        if (torso.length == 0) {
            return false;
        }
        double length = torsoLength(s);
        double perPixel = s.unitsPerPixel(depth);
        double radiusPx = TORSO_RADIUS * length / perPixel;
        double[] toward = s.towardsViewer(x, y, depth);
        for (int[] bone : torso) {
            if (behind(s, x, y, depth, NpcIk.position(s.world, bone[0]), NpcIk.position(s.world, bone[1]), radiusPx, perPixel, toward)) {
                return true;
            }
        }
        return false;
    }

    // The same against the body's own trunk capsules (pelvis, abdomen, chest), placed as the figure stands now.
    private boolean hiddenByBody(NpcScreen s, float x, float y, float depth) {
        body.place(s.world, bodyEnds);
        double perPixel = s.unitsPerPixel(depth);
        double[] toward = s.towardsViewer(x, y, depth);
        for (int i = 0; i < body.capsules.size(); i++) {
            NpcBody.Capsule capsule = body.capsules.get(i);
            if (capsule.trunk() && behind(s, x, y, depth, i * 6, capsule.radius / perPixel, perPixel, toward)) {
                return true;
            }
        }
        return false;
    }

    // The point (x, y) at depth lies behind the front of the capsule whose axis is at bodyEnds[at..at+5] (radius in
    // pixels).
    private boolean behind(NpcScreen s, float x, float y, float depth, int at, double radiusPx, double perPixel, double[] toward) {
        double[] a = {bodyEnds[at], bodyEnds[at + 1], bodyEnds[at + 2]};
        double[] b = {bodyEnds[at + 3], bodyEnds[at + 4], bodyEnds[at + 5]};
        return behind(s, x, y, depth, a, b, radiusPx, perPixel, toward);
    }

    private static boolean behind(NpcScreen s, float x, float y, float depth, double[] a, double[] b, double radiusPx, double perPixel,
                                  double[] toward) {
        float[] pa = s.screen(a[0], a[1], a[2]);
        float[] pb = s.screen(b[0], b[1], b[2]);
        double vx = pb[0] - pa[0];
        double vy = pb[1] - pa[1];
        double l2 = vx * vx + vy * vy;
        double t = l2 < 1e-6 ? 0 : Math.max(0, Math.min(1, ((x - pa[0]) * vx + (y - pa[1]) * vy) / l2));
        double off = Math.hypot(pa[0] + t * vx - x, pa[1] + t * vy - y);
        if (off >= radiusPx) {
            return false;
        }
        double[] c = {a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]), a[2] + t * (b[2] - a[2])};
        double out = Math.sqrt(radiusPx * radiusPx - off * off) * perPixel;
        float front = s.screen(c[0] + toward[0] * out, c[1] + toward[1] * out, c[2] + toward[2] * out)[2];
        return depth > front + 1e-4;
    }

    // ---- fingers ----

    void down(int id, float x, float y, long ms) {
        Finger finger = new Finger(id, x, y, ms);
        finger.node = hit(x, y);
        several = !fingers.isEmpty();
        fingers.put(id, finger);
        if (finger.node >= 0) {
            if (twist != null) {
                finger.ignored = true;
                return;
            }
            for (Finger other : fingers.values()) {
                if (other != finger && !other.ignored && other.node >= 0 && limb[other.node] == limb[finger.node]) {
                    startTwist(other, finger);
                    return;
                }
            }
        }
    }

    // The second finger on the same limb: the first one's drag (if it began) ends, and the pair twists and bends.
    private void startTwist(Finger first, Finger second) {
        if (first.grabbing) {
            actions.release(first.id);
            first.grabbing = false;
        }
        double dx = second.x - first.x;
        double dy = second.y - first.y;
        double distance = Math.hypot(dx, dy);
        twist = new Twist(first.id, second.id, Math.atan2(dy, dx), Math.max(distance, 1));
        twist.ax = first.x;
        twist.ay = first.y;
        twist.bx = second.x;
        twist.by = second.y;
        twist.pair = first.node == second.node || !(below(first.node, second.node) || below(second.node, first.node));
    }

    // One finger of the pair moved: until it is clear whether the other stays still, nothing happens; then the pair twists,
    // or the still one holds its joint and this one drags the part below it. True when it is (or became) such a drag.
    private boolean holds(Finger mover) {
        if (twist.pair || twist.holding) {
            return twist.holding;
        }
        Finger other = fingers.get(mover.id == twist.a ? twist.b : twist.a);
        boolean isA = mover.id == twist.a;
        double went = Math.hypot(mover.x - (isA ? twist.ax : twist.bx), mover.y - (isA ? twist.ay : twist.by));
        double otherWent = other == null ? 0 : Math.hypot(other.x - (isA ? twist.bx : twist.ax), other.y - (isA ? twist.by : twist.ay));
        if (otherWent > slopPx && went > slopPx) {
            twist.pair = true;
        } else if (went > HOLD_SLOPS * slopPx && other != null) {
            if (!below(mover.node, other.node)) {
                twist.pair = true;
                return false;
            }
            twist.holding = true;
            NpcScreen s = screen;
            mover.grabbing = true;
            float[] at = s.node(mover.node);
            // From here on the part goes with the finger: the way to telling the gesture apart is not made up.
            mover.startX = at[0] - (mover.x - mover.downX);
            mover.startY = at[1] - (mover.y - mover.downY);
            mover.depth = at[2];
            actions.grabHolding(mover.id, mover.node, other.node, s.glb(at[0], at[1], at[2]));
            actions.seenFrom(mover.id, s.towardsViewer(at[0], at[1], at[2]));
        }
        return twist.holding;
    }

    private static final double HOLD_SLOPS = 2;

    private boolean below(int node, int above) {
        for (int n = rig.parents[node]; n >= 0; n = rig.parents[n]) {
            if (n == above) {
                return true;
            }
        }
        return false;
    }

    private void moveTwist() {
        Finger a = fingers.get(twist.a);
        Finger b = fingers.get(twist.b);
        NpcScreen s = screen;
        if (a == null || b == null || s == null) {
            return;
        }
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double turn = Math.atan2(dy, dx) - twist.angle;
        while (turn > Math.PI) {
            turn -= 2 * Math.PI;
        }
        while (turn < -Math.PI) {
            turn += 2 * Math.PI;
        }
        double spread = Math.hypot(dx, dy) / twist.distance;
        float[] at = s.node(a.node);
        actions.twist(a.node, b.node, -Math.toDegrees(turn), spread, s.towardsViewer(at[0], at[1], at[2]));
    }

    void move(int id, float x, float y, long ms) {
        Finger finger = fingers.get(id);
        if (finger == null) {
            return;
        }
        finger.x = x;
        finger.y = y;
        if (!finger.moved && Math.hypot(x - finger.downX, y - finger.downY) > slopPx) {
            finger.moved = true;
        }
        NpcScreen s = screen;
        if (s == null || finger.ignored) {
            return;
        }
        if (twist != null && (id == twist.a || id == twist.b)) {
            if (!holds(finger)) {
                if (twist.pair) {
                    moveTwist();
                }
                return;
            }
            if (!finger.grabbing) {
                return;
            }
        }
        if (finger.node < 0 || !finger.moved) {
            return;
        }
        if (!finger.grabbing) {
            finger.grabbing = true;
            float[] at = s.node(finger.node);
            finger.startX = at[0];
            finger.startY = at[1];
            finger.depth = at[2];
            actions.grab(id, finger.node, s.glb(at[0], at[1], at[2]));
            actions.seenFrom(id, s.towardsViewer(at[0], at[1], at[2]));
        }
        actions.drag(id, s.glb(finger.startX + x - finger.downX, finger.startY + y - finger.downY, finger.depth));
    }

    void up(int id, long ms) {
        Finger finger = fingers.remove(id);
        if (finger == null) {
            return;
        }
        // Held still and let go: the lock. Not with a second finger down in the same touch: placing two takes time.
        if (finger.held && !finger.moved && !several) {
            actions.toggleLock(finger.node);
            return;
        }
        if (twist != null && (id == twist.a || id == twist.b)) {
            NpcPoseGestures.Finger other = fingers.get(id == twist.a ? twist.b : twist.a);
            if (twist.holding) {
                actions.release(finger.grabbing ? id : other.id);
            } else {
                actions.twistEnd();
            }
            if (other != null) {
                other.grabbing = false;
                other.ignored = true;
            }
            twist = null;
            return;
        }
        if (finger.grabbing) {
            actions.release(id);
        } else if (finger.node < 0 && !finger.ignored && !finger.moved && fingers.isEmpty()) {
            actions.hint("Drag a body part to move it; hold it still to lock it");
        }
    }

    void cancel() {
        for (Finger finger : fingers.values()) {
            if (finger.grabbing) {
                actions.release(finger.id);
            }
        }
        if (twist != null && !twist.holding) {
            actions.twistEnd();
        }
        fingers.clear();
        twist = null;
    }

    // A second finger came down in this touch.
    private boolean several;

    // Call often (every frame or ~50 ms) while fingers are down: the long press.
    void tick(long ms) {
        for (Finger finger : fingers.values()) {
            boolean twisting = twist != null && (finger.id == twist.a || finger.id == twist.b);
            if (finger.node >= 0 && !finger.ignored && !twisting && !finger.moved && !finger.grabbing && !finger.held && !several && ms - finger.downMs >= LONG_PRESS_MS) {
                finger.held = true;
                actions.hint("Let go to lock or unlock it, or move to drag it");
            }
        }
    }

    boolean busy() {
        return !fingers.isEmpty();
    }
}
