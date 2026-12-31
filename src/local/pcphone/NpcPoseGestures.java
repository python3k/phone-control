package local.pcphone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Pose mode's fingers, whatever view draws the NPC (it hands in NpcScreen frames and raw finger events in pixels and
// milliseconds): where the fingers land decides the gesture (user, 2026-12-30).
//  - A finger that lands ON a body part (a joint, or the bone between two, within HIT_DP of the finger) drags it; two
//    fingers on two parts drag both; two fingers on the same limb are one drag (the first finger's).
//  - Two fingers in the air with a body part between them pinch it: spreading pulls it towards the viewer, closing
//    pushes it away, moving the pair drags it.
//  - One finger on a part and one in the air: only the drag; the air finger is ignored.
//  - Holding a finger still on a part for LONG_PRESS_MS toggles that part's lock (no drag).
// The results go to Actions in glTF points; the NPC's animator does the moving (NpcAnimator.grab, drag, release).
// Body parts are the skin's joints, without the face (below the head), fingers, toes and the skeleton's base (dragging
// never turns or moves the whole body). Plain Java.
final class NpcPoseGestures {

    static final float HIT_DP = 48;
    static final long LONG_PRESS_MS = 500;
    static final float SLOP_DP = 8;
    static final double DEPTH_PIXELS = 200;

    interface Actions {
        void grab(int finger, int node, double[] target);

        void drag(int finger, double[] target);

        void release(int finger);

        void toggleLock(int node);

        void hint(String text);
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

    // A pinch on a part by two air fingers.
    private static final class Pinch {
        final int a;
        final int b;
        final int node;
        final double spread;
        final float midX;
        final float midY;
        final float depth;
        final float nodeX;
        final float nodeY;

        Pinch(int a, int b, int node, double spread, float midX, float midY, float[] at) {
            this.a = a;
            this.b = b;
            this.node = node;
            this.spread = spread;
            this.midX = midX;
            this.midY = midY;
            this.nodeX = at[0];
            this.nodeY = at[1];
            this.depth = at[2];
        }
    }

    static final int PINCH_FINGER = 1000;

    private final GlbRig rig;
    private final Actions actions;
    private final float hitPx;
    private final float slopPx;
    final boolean[] grabbable;
    private final int[] limb;
    private final int[][] torso;
    private final boolean[] trunk;
    private final Map<Integer, Finger> fingers = new LinkedHashMap<>();
    private Pinch pinch;
    private NpcScreen screen;

    NpcPoseGestures(GlbRig rig, float pixelsPerDp, Actions actions) {
        this.rig = rig;
        this.actions = actions;
        this.hitPx = HIT_DP * pixelsPerDp;
        this.slopPx = SLOP_DP * pixelsPerDp;
        this.grabbable = grabbable(rig);
        this.limb = limbs(rig);
        this.torso = torso(rig);
        this.trunk = base(rig);
        for (int n = NpcTestMotion.find(rig, "head", "mixamorig:head"); n >= 0; n = rig.parents[n]) {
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
        int head = NpcTestMotion.find(rig, "head", "mixamorig:head");
        boolean[] base = base(rig);
        for (int j = 0; j < rig.jointCount; j++) {
            int n = rig.paletteNodes[j];
            String name = rig.names[n].toLowerCase(Locale.ROOT);
            boolean small = name.contains("finger") || name.contains("thumb") || name.contains("metacarpal") || name.contains("toe")
                || name.contains("breast") || name.contains("index") || name.contains("pinky") || name.contains("ring") || name.contains("middle");
            boolean face = head >= 0 && n != head && descends(rig, n, head);
            out[n] = !small && !face && !base[n];
        }
        return out;
    }

    // The skeleton's base: the lowest node that holds both the head and the legs, and everything above it.
    static boolean[] base(GlbRig rig) {
        boolean[] out = new boolean[rig.nodeCount()];
        int head = NpcTestMotion.find(rig, "head", "mixamorig:head");
        int foot = NpcTestMotion.find(rig, "foot.l", "foot.r", "mixamorig:leftfoot", "foot_l");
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
        int head = NpcTestMotion.find(rig, "head", "mixamorig:head");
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
    // nearer end), the one nearest the viewer at that spot, leaving out those hidden behind the torso; -1 if none.
    int hit(float x, float y) {
        NpcScreen s = screen;
        if (s == null) {
            return -1;
        }
        int best = -1;
        double bestDepth = Double.MAX_VALUE;
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (!grabbable[n]) {
                continue;
            }
            float[] p = s.node(n);
            if (Math.hypot(p[0] - x, p[1] - y) < hitPx && p[2] < bestDepth && !hidden(s, n, p[0], p[1], p[2])) {
                bestDepth = p[2];
                best = n;
            }
            int parent = rig.parents[n];
            if (parent >= 0 && grabbable[parent]) {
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
                    if (Math.hypot(sx - x, sy - y) < hitPx && depth < bestDepth - 1e-6 && !hidden(s, end, sx, sy, depth)) {
                        bestDepth = depth;
                        best = end;
                    }
                }
            }
        }
        return best;
    }

    // The torso as capsules round its bones (the trunk below the neck), radius TORSO_RADIUS of the trunk's length.
    static final double TORSO_RADIUS = 0.25;

    static int[][] torso(GlbRig rig) {
        int head = NpcTestMotion.find(rig, "head", "mixamorig:head");
        boolean[] base = base(rig);
        List<int[]> bones = new ArrayList<>();
        for (int n = head < 0 ? -1 : rig.parents[head]; n >= 0; n = rig.parents[n]) {
            int parent = rig.parents[n];
            if (parent < 0 || (base[n] && base[parent])) {
                break;
            }
            if (!rig.names[n].toLowerCase(Locale.ROOT).contains("neck")) {
                bones.add(new int[] {parent, n});
            }
        }
        return bones.toArray(new int[0][]);
    }

    // A point of part node at pixel (x, y), depth, lies behind the torso's front surface there.
    boolean hidden(NpcScreen s, int node, float x, float y, float depth) {
        if (torso.length == 0 || trunk[node]) {
            return false;
        }
        double length = 0;
        for (int[] bone : torso) {
            length += NpcIk.length(NpcIk.minus(NpcIk.position(s.world, bone[1]), NpcIk.position(s.world, bone[0])));
        }
        double perPixel = s.unitsPerPixel();
        double radiusPx = TORSO_RADIUS * length / perPixel;
        double[] toward = s.towardsViewer();
        for (int[] bone : torso) {
            double[] a = NpcIk.position(s.world, bone[0]);
            double[] b = NpcIk.position(s.world, bone[1]);
            float[] pa = s.screen(a[0], a[1], a[2]);
            float[] pb = s.screen(b[0], b[1], b[2]);
            double vx = pb[0] - pa[0];
            double vy = pb[1] - pa[1];
            double l2 = vx * vx + vy * vy;
            double t = l2 < 1e-6 ? 0 : Math.max(0, Math.min(1, ((x - pa[0]) * vx + (y - pa[1]) * vy) / l2));
            double off = Math.hypot(pa[0] + t * vx - x, pa[1] + t * vy - y);
            if (off >= radiusPx) {
                continue;
            }
            double[] c = {a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]), a[2] + t * (b[2] - a[2])};
            double out = Math.sqrt(radiusPx * radiusPx - off * off) * perPixel;
            float front = s.screen(c[0] + toward[0] * out, c[1] + toward[1] * out, c[2] + toward[2] * out)[2];
            if (depth > front + 1e-4) {
                return true;
            }
        }
        return false;
    }

    // ---- fingers ----

    void down(int id, float x, float y, long ms) {
        Finger finger = new Finger(id, x, y, ms);
        finger.node = hit(x, y);
        fingers.put(id, finger);
        if (finger.node >= 0) {
            for (Finger other : fingers.values()) {
                if (other != finger && !other.ignored && other.node >= 0 && limb[other.node] == limb[finger.node]) {
                    finger.ignored = true;
                }
            }
            if (pinch != null) {
                finger.ignored = true;
            }
            return;
        }
        List<Finger> air = new ArrayList<>();
        boolean onPart = false;
        for (Finger other : fingers.values()) {
            if (other.ignored) {
                continue;
            }
            if (other.node >= 0) {
                onPart = true;
            } else {
                air.add(other);
            }
        }
        if (onPart || pinch != null) {
            finger.ignored = true;
            return;
        }
        if (air.size() == 2) {
            startPinch(air.get(0), air.get(1));
        }
    }

    private void startPinch(Finger a, Finger b) {
        NpcScreen s = screen;
        if (s == null) {
            return;
        }
        double vx = b.x - a.x;
        double vy = b.y - a.y;
        double length = vx * vx + vy * vy;
        if (length < 1) {
            return;
        }
        float midX = (a.x + b.x) / 2;
        float midY = (a.y + b.y) / 2;
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (!grabbable[n]) {
                continue;
            }
            float[] p = s.node(n);
            double t = ((p[0] - a.x) * vx + (p[1] - a.y) * vy) / length;
            double off = Math.hypot(a.x + t * vx - p[0], a.y + t * vy - p[1]);
            double fromMiddle = Math.hypot(p[0] - midX, p[1] - midY);
            if (t > 0.1 && t < 0.9 && off < hitPx && fromMiddle < bestDistance) {
                bestDistance = fromMiddle;
                best = n;
            }
        }
        if (best < 0) {
            actions.hint("Put a body part between your two fingers to pull it nearer or push it away");
            return;
        }
        float[] at = s.node(best);
        pinch = new Pinch(a.id, b.id, best, Math.sqrt(length), midX, midY, at);
        double[] target = s.glb(at[0], at[1], at[2]);
        actions.grab(PINCH_FINGER, best, target);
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
        if (pinch != null && (id == pinch.a || id == pinch.b)) {
            Finger a = fingers.get(pinch.a);
            Finger b = fingers.get(pinch.b);
            double spread = Math.hypot(b.x - a.x, b.y - a.y);
            float midX = (a.x + b.x) / 2;
            float midY = (a.y + b.y) / 2;
            double[] point = s.glb(pinch.nodeX + midX - pinch.midX, pinch.nodeY + midY - pinch.midY, pinch.depth);
            double pull = (spread / pinch.spread - 1) * DEPTH_PIXELS * s.unitsPerPixel();
            double[] toward = s.towardsViewer();
            actions.drag(PINCH_FINGER, new double[] {point[0] + toward[0] * pull, point[1] + toward[1] * pull, point[2] + toward[2] * pull});
            return;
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
        }
        actions.drag(id, s.glb(finger.startX + x - finger.downX, finger.startY + y - finger.downY, finger.depth));
    }

    void up(int id, long ms) {
        Finger finger = fingers.remove(id);
        if (finger == null) {
            return;
        }
        if (pinch != null && (id == pinch.a || id == pinch.b)) {
            actions.release(PINCH_FINGER);
            Finger other = fingers.get(id == pinch.a ? pinch.b : pinch.a);
            if (other != null) {
                other.ignored = true;
            }
            pinch = null;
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
        if (pinch != null) {
            actions.release(PINCH_FINGER);
        }
        fingers.clear();
        pinch = null;
    }

    // Call often (every frame or ~50 ms) while fingers are down: the long press.
    void tick(long ms) {
        for (Finger finger : fingers.values()) {
            if (finger.node >= 0 && !finger.ignored && !finger.moved && !finger.grabbing && ms - finger.downMs >= LONG_PRESS_MS) {
                finger.ignored = true;
                actions.toggleLock(finger.node);
            }
        }
    }

    boolean busy() {
        return !fingers.isEmpty();
    }
}
