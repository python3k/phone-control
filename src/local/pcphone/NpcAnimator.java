package local.pcphone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

// The one owner of an open NPC's animation state, shared by the AI (the protocol's npc lines, NpcAnimCommand) and later
// the user's touch controls: the player (clips, crossfades, a blend layer) and, on top of it every frame, the layers the
// AI or the user set: joint poses, locks, look-at (the eyes lead, the neck and head take what lies beyond their reach),
// reach (NpcIk), expression weights, the automatic blink, then the pose corrective morphs
// (NpcCorrectives) - each fading in and out over its fade time, the poses and aims kept within the joint limits
// (NpcLimits; a bone a clip left outside them keeps that excess when taken over, no more, so nothing snaps; a pose
// fading out to the clip is not held; locks and saved poses keep only what is within). With a fitted body (NpcBody,
// set by body()) the posed, dragged, reaching and looking bones also keep out of the body itself (NpcCollisions: after
// each IK pass and at the end of the frame, a contact from the clip kept as it is), and the leg's couplings
// (NpcCouplings: the knee bends as the hip flexes past what the hamstrings allow, the lower back rounds as the thigh
// comes up to the chest) follow the hip. Clips play as made. Commands are text lines (run),
// answered with JSON text; changes to the layers can be undone and redone,
// reset clears them (itself undoable) and hands every limb back to the clip. Not thread safe by itself: other threads
// hand work in through submit, and the GL thread runs it at the start of each step. Positions in commands are in the
// figure's frame: origin between the feet, +y up, +z the way the figure faces, +x its left, 1 = the figure's height.
// Plain Java, no Android types.
final class NpcAnimator implements NpcPlayer.Driver {

    static final double DEFAULT_FADE = 0.3;
    static final int HISTORY = 50;
    static final String POSE_PREFIX = "pose:";

    // A command's answer: ok or the error, and the JSON fields to add.
    static final class Result {
        final boolean ok;
        final String error;
        final String json;

        Result(boolean ok, String error, String json) {
            this.ok = ok;
            this.error = error;
            this.json = json;
        }
    }

    // Something that fades: shown moves towards target, strength towards 1 (or 0 when leaving).
    private static final class Layer {
        double[] target;
        double[] shown;
        double strength;
        boolean leaving;
        double fade;
        double goal = 1;

        Layer(double[] target, double fade) {
            this.target = target;
            this.shown = target.clone();
            this.fade = fade;
        }

        void advance(double seconds) {
            double k = fade <= 0 ? 1 : Math.min(1, seconds / fade);
            double aim = leaving ? 0 : goal;
            if (fade <= 0) {
                strength = aim;
            } else {
                strength += Math.signum(aim - strength) * Math.min(Math.abs(aim - strength), seconds / fade);
            }
            if (target.length == 4) {
                float[] a = {(float) shown[0], (float) shown[1], (float) shown[2], (float) shown[3]};
                float[] b = {(float) target[0], (float) target[1], (float) target[2], (float) target[3]};
                NpcPose.slerp(a, 0, b, 0, (float) k, a, 0);
                for (int i = 0; i < 4; i++) {
                    shown[i] = a[i];
                }
            } else {
                for (int i = 0; i < target.length; i++) {
                    shown[i] += (target[i] - shown[i]) * k;
                }
            }
        }

        boolean gone() {
            return leaving && strength <= 1e-6;
        }
    }

    // The layers as the AI or the user set them, for undo.
    private static final class Snapshot {
        final Map<Integer, double[]> poses = new LinkedHashMap<>();
        final Map<Integer, double[]> locks = new LinkedHashMap<>();
        final Map<Integer, double[]> expressions = new LinkedHashMap<>();
        double[] look;
        boolean lookCamera;
        final double[][] reach = new double[2][];
        NpcFreePose.Saved free;
        double[][] hands;
    }

    final GlbRig rig;
    final NpcPlayer player;
    private final List<NpcMotion> motions = new ArrayList<>();
    private final Map<String, NpcMotion> saved = new LinkedHashMap<>();
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final Map<Integer, Layer> poses = new LinkedHashMap<>();
    private final Map<Integer, double[]> locks = new LinkedHashMap<>();
    private final Map<Integer, Layer> expressions = new LinkedHashMap<>();
    private Layer look;
    private boolean lookCamera;
    private final Layer[] reach = new Layer[2];
    private final boolean[] reached = new boolean[2];
    // The reach went on at full strength last frame (its arm can start from there).
    private final boolean[] reachWarm = new boolean[2];
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final Deque<Snapshot> redo = new ArrayDeque<>();
    private final NpcPose shown;
    private final boolean[] locked;
    private NpcLimits limits;
    private final NpcRoles roles;
    // The body keeps out of itself for the layers (NpcCollisions; none until a body is fitted), and a hip brings the knee
    // and lower spine along (NpcCouplings). movable: the bones the layers drive this frame.
    private NpcCollisions collisions;
    private NpcCouplings couplings;
    private final boolean[] movable;
    // Of the movable bones, those solved now (drags, reach, look-at): they give way before held poses (NpcCollisions).
    private final boolean[] active;
    // The user's drags (NpcPoseGestures through the view): finger -> the part it pulls, where to, and the bones that turn.
    private final Map<Integer, Grab> grabs = new LinkedHashMap<>();
    private final boolean[] base;
    private final boolean[] trunk;
    // For other threads (the lock icons): the locked nodes, and the dragged ones, as of the last change.
    volatile int[] lockedNow = new int[0];
    volatile int[] grabbedNow = new int[0];

    static final int DRAG_PASSES = 6;
    // Every so many passes a dragged arm looks at all ways to hold its elbow (NpcIk.aimLimb).
    static final int SEARCH_EVERY = 3;
    // A reach takes more passes when the body keeps out of itself: each pass aims again after the push.
    static final int REACH_PASSES_COLLIDING = 6;
    static final double TRUNK_STIFFNESS = 0.25;
    // Within this share of the figure's height a grabbed part has reached its target; the limb is stuck when its last
    // pass brings the part less than GRAB_STALL nearer.
    static final double GRAB_TOLERANCE = 0.005;
    static final double GRAB_STALL = 0.0005;
    // How fast a dragged hand comes forward over the body (figure heights a second), so it slides and never jumps.
    static final double DEPTH_SPEED = 0.8;
    private double stepSeconds;
    // The fastest a joint of a dragged arm turns (degrees a second): where the body leaves two ways round, the arm
    // swings over to the other one instead of jumping there.
    static final double ARM_SPEED = 180;
    static final double TRUNK_SPEED = 60;
    // A quick finger is followed as quickly: radians more for each figure height it moved.
    static final double FINGER_LEAD = 6;
    // A figure counts as seen from the side when the line of sight runs this much (cosine) along her left-right axis.
    static final double SIDE_VIEW = 0.7;
    // The figure's height at rest (glTF units), for tolerances.
    private final double height;

    private static final class Grab {
        final int node;
        final int[] chain;
        final double[] start;
        double[] target;
        // Whether the trunk may turn for it, as last found.
        boolean trunkGives;
        // For a part of an arm below the shoulder: its side (else -1), and whether the shoulder girdle may turn for it.
        int arm = -1;
        boolean girdleGives = true;
        // For a shoulder: its side (else -1), how far the grabbed point lies from the joint pulled, and where its hand was
        // (null when nothing holds that arm).
        int shoulder = -1;
        double[] offset;
        double[] hand;
        // The direction to the viewer for a one-finger drag, or null (seenFrom).
        double[] toward;
        // How far a dragged hand was brought towards the viewer to pass in front of the body.
        double depth;
        // How far the finger moved since the last frame.
        double moved;
        // The elbow or knee another finger holds in its place, or -1, and the upper joint of that limb.
        int pin = -1;
        int above = -1;
        // The target this frame: moved onto the body's surface when it lies inside (NpcCollisions.outside).
        double[] aim;

        Grab(int node, int[] chain, double[] target) {
            this.node = node;
            this.chain = chain;
            this.start = target;
            this.target = target;
            this.aim = target;
        }
    }
    private NpcCorrectives correctives;
    private int[] blinkMorphs;
    private final NpcMorphNames morphNames;
    private boolean blinkOn = true;
    private double blinkPhase = -1;
    private double blinkWait;
    private java.util.Random random = new java.util.Random();
    private float[] figureToGlb = GlbReader.identity();
    // The root, contacts, planted feet, floor and pose timelines (NpcFreePose).
    private final NpcFreePose free;
    // The fingers' poses (NpcHandPoses).
    private final NpcHandPoses hands;
    // Pose mode's twist and bend gestures (NpcTwistBend), and the pose shown when one began.
    private final NpcTwistBend twistBend;
    private NpcPose twistStart;
    private double[] cameraGlb = {0, 0, 1};
    private final int[] headChain;
    private final int[] eyes;
    private final int[][] arms = new int[2][];
    private final double[] headFront;
    private String fps = "";
    private double seconds;

    NpcAnimator(GlbRig rig, List<NpcMotion> motions) {
        this.rig = rig;
        this.player = new NpcPlayer(rig);
        this.motions.addAll(motions);
        this.shown = new NpcPose(rig);
        this.locked = new boolean[rig.nodeCount()];
        this.movable = new boolean[rig.nodeCount()];
        this.active = new boolean[rig.nodeCount()];
        this.limits = NpcProfile.limits(rig, null);
        this.couplings = new NpcCouplings(rig, limits);
        player.driver(this);
        free = new NpcFreePose(rig, new FreeHost());
        hands = new NpcHandPoses(rig);
        twistBend = new NpcTwistBend(rig);
        NpcRoles roles = NpcRoles.of(rig);
        this.roles = roles;
        headChain = headChain(roles);
        eyes = present(roles.eye);
        arms[0] = arm(roles, NpcRoles.LEFT);
        arms[1] = arm(roles, NpcRoles.RIGHT);
        headFront = new double[] {0, 0, 1};
        morphNames = new NpcMorphNames(rig);
        blinkMorphs = blinkMorphs();
        blinkWait = nextBlinkWait();
        base = NpcPoseGestures.base(rig);
        trunk = new boolean[rig.nodeCount()];
        for (int n = headChain.length == 0 ? -1 : headChain[headChain.length - 1]; n >= 0 && !base[n]; n = rig.parents[n]) {
            trunk[n] = true;
        }
        float[] restWorld = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        for (int n = 0; n < rig.nodeCount(); n++) {
            low = Math.min(low, restWorld[n * 16 + 13]);
            high = Math.max(high, restWorld[n * 16 + 13]);
        }
        height = high > low ? high - low : 1;
        int start = startIndex(motions);
        player.play(start < 0 ? NpcMotion.REST : motions.get(start), true, 1, 0);
    }

    // What a figure does when it opens, unless asked otherwise (user, 2026-12-31): its clip named idle, else standing
    // still (REST); the index in motions, -1 when REST is not among them.
    static int startIndex(List<NpcMotion> motions) {
        for (int i = 0; i < motions.size(); i++) {
            if (NpcPlayer.standing(motions.get(i))) {
                return i;
            }
        }
        return motions.indexOf(NpcMotion.REST);
    }

    // The neck's bones up to the head (the head alone without a neck role), lowest first.
    private static int[] headChain(NpcRoles roles) {
        if (roles.head < 0) {
            return new int[0];
        }
        int[] out = java.util.Arrays.copyOf(roles.neckChain, roles.neckChain.length + 1);
        out[roles.neckChain.length] = roles.head;
        return out;
    }

    private static int[] present(int[] nodes) {
        int count = 0;
        for (int n : nodes) {
            count += n >= 0 ? 1 : 0;
        }
        int[] out = new int[count];
        int i = 0;
        for (int n : nodes) {
            if (n >= 0) {
                out[i++] = n;
            }
        }
        return out;
    }

    private static int[] arm(NpcRoles roles, int side) {
        int upper = roles.upperArm[side];
        int lower = roles.forearm[side];
        int hand = roles.hand[side];
        return upper < 0 || lower < 0 || hand < 0 ? null : new int[] {upper, lower, hand};
    }

    // The lids' morphs for the automatic blink, by any of their names (NpcMorphNames).
    private int[] blinkMorphs() {
        List<Integer> blinks = new ArrayList<>();
        for (String name : new String[] {"eyeBlinkLeft", "eyeBlinkRight"}) {
            int m = morph(name);
            if (m >= 0 && !blinks.contains(m)) {
                blinks.add(m);
            }
        }
        int[] out = new int[blinks.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = blinks.get(i);
        }
        return out;
    }

    // An NPC plug-in's own names for its shapes (expression name to morph name; null: none).
    void shapes(Map<String, String> names) {
        morphNames.shapes(names);
        blinkMorphs = blinkMorphs();
    }

    // From another thread: runs on the stepping thread at its next step.
    void submit(Runnable work) {
        queue.add(work);
    }

    void limits(NpcLimits limits) {
        this.limits = limits;
        this.couplings = new NpcCouplings(rig, limits);
        if (collisions != null) {
            collisions.limits(limits);
        }
    }

    // The body's capsules (NpcBodyFit, from the model's skin): from now on poses, drags, reach and look-at keep the body
    // out of itself.
    void body(NpcBody body) {
        this.collisions = body == null || body.empty() ? null : new NpcCollisions(rig, body, limits);
        free.body(body == null || body.empty() ? null : body);
    }

    // The body's capsules, or null when none are known.
    NpcBody body() {
        return collisions == null ? null : collisions.body;
    }

    // For checks: the collision keeper, or null.
    NpcCollisions collisions() {
        return collisions;
    }

    void correctives(NpcCorrectives correctives) {
        this.correctives = correctives;
    }

    // The view's framing (figure frame to glTF) and the camera's direction in glTF, for positions and look-at camera.
    void view(float[] figureToGlb, double[] cameraGlb) {
        if (!java.util.Arrays.equals(this.figureToGlb, figureToGlb)) {
            free.axes(new NpcFigureAxes(figureToGlb));
        }
        this.figureToGlb = figureToGlb;
        this.cameraGlb = cameraGlb;
    }

    void fps(String fps) {
        this.fps = fps;
    }

    // One frame: the waiting commands, the fades, then the player (whose driver is this, for the layers).
    void step(double dt) {
        stepSeconds = dt;
        if (collisions != null) {
            collisions.frame(shown, dt);
        }
        Runnable work;
        while ((work = queue.poll()) != null) {
            work.run();
        }
        seconds += dt;
        advanceBlink(dt);
        advance(poses, dt);
        advance(expressions, dt);
        hands.advance(dt);
        if (look != null) {
            look.advance(dt);
            if (look.gone()) {
                look = null;
            }
        }
        for (int side = 0; side < 2; side++) {
            if (reach[side] != null) {
                reach[side].advance(dt);
                if (reach[side].gone()) {
                    reach[side] = null;
                }
            }
        }
        free.step(dt);
        player.step(dt);
    }

    private static void advance(Map<Integer, Layer> layers, double dt) {
        layers.values().removeIf(layer -> {
            layer.advance(dt);
            return layer.gone();
        });
    }

    // Pose is on: the figure stands still (NpcPlayer.still). On the stepping thread.
    void still(boolean still) {
        player.still(still);
    }

    // Something changes over time: a motion, a fade going on, or a live aim (look-at the camera follows the view).
    boolean moving() {
        if (player.moving() || !grabs.isEmpty() || look != null || reach[0] != null || reach[1] != null || blinkPhase >= 0 || free.moving() || hands.fading()) {
            return true;
        }
        for (Layer layer : poses.values()) {
            if (layer.strength < 1 || layer.leaving) {
                return true;
            }
        }
        for (Layer layer : expressions.values()) {
            if (layer.strength < 1 || layer.leaving) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void drive(NpcPose pose, float[] world) {
        couplings.clearTouched();
        free.beforeLayers(pose);
        for (Map.Entry<Integer, Layer> entry : poses.entrySet()) {
            int n = entry.getKey();
            Layer layer = entry.getValue();
            float[] target = {(float) layer.shown[0], (float) layer.shown[1], (float) layer.shown[2], (float) layer.shown[3]};
            NpcPose.slerp(pose.r, n * 4, target, 0, (float) layer.strength, pose.r, n * 4);
        }
        // A layer fading out hands the bone back to the clip (trusted): not held within the limits on the way. The knee
        // bends for its hip first (all layers set), then every held bone is kept within its limits, then the spine curls.
        for (Map.Entry<Integer, Layer> entry : poses.entrySet()) {
            if (!entry.getValue().leaving) {
                couplings.beforeClamp(pose, entry.getKey(), locked);
            }
        }
        for (Map.Entry<Integer, Layer> entry : poses.entrySet()) {
            if (!entry.getValue().leaving) {
                limits.clamp(pose, entry.getKey());
            }
        }
        for (Map.Entry<Integer, Layer> entry : poses.entrySet()) {
            if (!entry.getValue().leaving) {
                couplings.afterClamp(pose, entry.getKey(), locked);
            }
        }
        for (Map.Entry<Integer, double[]> entry : locks.entrySet()) {
            for (int i = 0; i < 4 && locked[entry.getKey()]; i++) {
                pose.r[entry.getKey() * 4 + i] = (float) entry.getValue()[i];
            }
        }
        if (!grabs.isEmpty()) {
            solveGrabs(pose, world);
        }
        if (look != null && headChain.length > 0) {
            double[] target = lookCamera ? cameraPoint(pose) : look.shown;
            int head = headChain[headChain.length - 1];
            NpcIk.aim(pose, headChain, frontOf(pose, head), headTarget(pose, head, target), look.strength, limits, locked);
            aimEyes(pose, target, look.strength);
        }
        boolean collide = collisions != null && markMovable();
        for (int side = 0; side < 2; side++) {
            if (reach[side] != null && arms[side] != null) {
                int[] arm = arms[side];
                if (collide) {
                    // At full strength the arm goes on from where the last frame left it (the elbow keeps its way round
                    // the body), so the reach settles over frames; while it fades in or out it starts from the clip.
                    if (reachWarm[side] && reach[side].strength >= 1 && !reach[side].leaving) {
                        for (int n : reachBones(side)) {
                            System.arraycopy(shown.r, n * 4, pose.r, n * 4, 4);
                        }
                    }
                    reachWarm[side] = reach[side].strength >= 1 && !reach[side].leaving;
                    double[] aim = collisions.outside(pose, reach[side].shown, collisions.partOf(arm[2]));
                    reached[side] = NpcIk.reach(pose, arm[0], arm[1], arm[2], aim, reach[side].strength, limits, locked, REACH_PASSES_COLLIDING,
                        () -> collisions.resolve(pose, movable, active, locked, 1, false));
                } else {
                    reached[side] = NpcIk.reach(pose, arm[0], arm[1], arm[2], reach[side].shown, reach[side].strength, limits, locked);
                }
            }
        }
        hands.apply(pose, limits, locked);
        free.afterLayers(pose, limits, locked);
        if (collisions != null && markMovable()) {
            // A limb that may not turn the back gets out of the way by itself, which takes it more sweeps.
            collisions.resolve(pose, movable, active, locked, grabs.isEmpty() || trunkHelps() ? NpcCollisions.SWEEPS : NpcCollisions.ALONE_SWEEPS, true);
        }
        calmArms(pose, shown.r);
        if (correctives != null) {
            rig.worlds(pose, world);
            correctives.drive(pose, world);
        }
        for (Map.Entry<Integer, Layer> entry : expressions.entrySet()) {
            int m = entry.getKey();
            Layer layer = entry.getValue();
            pose.weights[m] = (float) (pose.weights[m] + (layer.shown[0] - pose.weights[m]) * layer.strength);
        }
        blink(pose);
        for (int m = 0; m < rig.morphLead.length && m < pose.weights.length; m++) {
            if (rig.morphLead[m] != m) {
                pose.weights[m] = pose.weights[rig.morphLead[m]];
            }
        }
        shown.set(pose);
    }

    // The bones a reach turns: the arm and the shoulder girdle that shares its raise.
    private int[] reachBones(int side) {
        int[] girdle = limits.splitNodes(arms[side][0]);
        if (girdle == null) {
            return arms[side];
        }
        int[] out = java.util.Arrays.copyOf(arms[side], arms[side].length + girdle.length);
        System.arraycopy(girdle, 0, out, arms[side].length, girdle.length);
        return out;
    }

    // Marks the bones the layers drive now (held poses, drags, reach, look-at, what the couplings bent); false for none.
    private boolean markMovable() {
        java.util.Arrays.fill(movable, false);
        java.util.Arrays.fill(active, false);
        boolean any = false;
        for (Map.Entry<Integer, Layer> entry : poses.entrySet()) {
            if (!entry.getValue().leaving) {
                movable[entry.getKey()] = true;
                any = true;
            }
        }
        for (Grab grab : grabs.values()) {
            movable[grab.node] = true;
            active[grab.node] = true;
            for (int n : grab.chain) {
                movable[n] = true;
                active[n] = true;
            }
            any = true;
        }
        // A held elbow or knee stays in its place: contacts turn only what is below it.
        for (Grab grab : grabs.values()) {
            for (int n = 0; n < movable.length && grab.pin >= 0; n++) {
                if (n != grab.pin && (n == grab.above || roles.descends(grab.pin, n) && roles.descends(n, grab.above))) {
                    movable[n] = false;
                    active[n] = false;
                }
            }
        }
        // A dragged arm goes round the other arm where that was put; it does not push it away.
        for (Grab grab : grabs.values()) {
            if (grab.arm < 0 || roles.upperArm[1 - grab.arm] < 0) {
                continue;
            }
            for (int n = 0; n < movable.length; n++) {
                if (!active[n] && (n == roles.upperArm[1 - grab.arm] || roles.descends(n, roles.upperArm[1 - grab.arm]))) {
                    movable[n] = false;
                }
            }
        }
        // A limb dragged alone leaves the trunk alone here too: what it presses on does not turn the back (trunkGives).
        if (!grabs.isEmpty() && !trunkHelps()) {
            for (int n = 0; n < movable.length; n++) {
                movable[n] &= !trunk[n];
                active[n] &= !trunk[n];
            }
        }
        for (Grab grab : grabs.values()) {
            for (int n : grab.girdleGives ? new int[0] : roles.girdle[grab.arm]) {
                movable[n] = false;
                active[n] = false;
            }
        }
        for (int side = 0; side < 2; side++) {
            if (reach[side] != null && arms[side] != null && !reach[side].leaving) {
                for (int n : reachBones(side)) {
                    movable[n] = true;
                    active[n] = true;
                }
                any = true;
            }
        }
        if (look != null && !look.leaving) {
            for (int n : headChain) {
                movable[n] = true;
                active[n] = true;
            }
            any = true;
        }
        for (int n = 0; n < movable.length; n++) {
            if (couplings.touched[n]) {
                movable[n] = true;
                any = true;
            }
        }
        if (free.contacts.any()) {
            free.mark(movable, active);
            any = true;
        }
        return any;
    }

    // ---- the eyes lead the look ----

    // How far the eyes turn from their rest before the neck and head take the rest of a look (degrees).
    static final double EYE_YAW = 30;
    static final double EYE_PITCH = 25;

    // {yaw, pitch} (degrees) of direction d against a frame's front and up (both unit; right = up x front).
    static double[] yawPitch(double[] d, double[] front, double[] up) {
        double[] right = NpcTestMotion.cross(up, front);
        double f = NpcIk.dot(d, front);
        double r = NpcIk.dot(d, right);
        return new double[] {Math.toDegrees(Math.atan2(r, f)), Math.toDegrees(Math.atan2(NpcIk.dot(d, up), Math.hypot(f, r)))};
    }

    // Where the neck and head aim: the target turned back towards the head's front by as much as the eyes can turn on
    // their own (the target itself without eyes), so the head takes only what lies beyond the eyes' reach.
    private double[] headTarget(NpcPose pose, int head, double[] target) {
        if (eyes.length == 0) {
            return target;
        }
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        double[] at = NpcIk.position(world, head);
        double[] towards = NpcIk.minus(target, at);
        double distance = NpcIk.length(towards);
        double[] d = NpcTestMotion.unit(towards);
        if (d == null) {
            return target;
        }
        double[] turn = pose.worldRotation(head);
        double[] restTurn = new NpcPose(rig).worldRotation(head);
        double[] front = NpcTestMotion.unit(NpcPose.rotate(turn, NpcPose.rotate(NpcPose.conjugate(restTurn), glbDirection(headFront))));
        double[] up = NpcTestMotion.unit(NpcPose.rotate(turn, NpcPose.rotate(NpcPose.conjugate(restTurn), glbDirection(new double[] {0, 1, 0}))));
        double[] yp = yawPitch(d, front, up);
        double full = Math.hypot(yp[0], yp[1]);
        double beyond = Math.hypot(Math.max(0, Math.abs(yp[0]) - EYE_YAW), Math.max(0, Math.abs(yp[1]) - EYE_PITCH));
        double[] spin = NpcIk.fromTo(front, d);
        if (full < 1e-6 || spin == null) {
            return target;
        }
        double[] aimed = NpcPose.rotate(NpcPose.axisAngle(new double[] {spin[0], spin[1], spin[2]}, spin[3] * Math.min(1, beyond / full)), front);
        return new double[] {at[0] + aimed[0] * distance, at[1] + aimed[1] * distance, at[2] + aimed[2] * distance};
    }

    // Each eye turned towards the target within EYE_YAW and EYE_PITCH of its rest (as seen from its parent), blended in
    // by weight. A locked eye stays.
    private void aimEyes(NpcPose pose, double[] target, double weight) {
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        NpcPose rest = new NpcPose(rig);
        for (int eye : eyes) {
            int parent = rig.parents[eye];
            if (locked[eye] || parent < 0) {
                continue;
            }
            double[] d = NpcTestMotion.unit(NpcIk.minus(target, NpcIk.position(world, eye)));
            if (d == null) {
                continue;
            }
            double[] restParent = NpcPose.conjugate(rest.worldRotation(parent));
            double[] front = NpcTestMotion.unit(NpcPose.rotate(restParent, glbDirection(headFront)));
            double[] up = NpcTestMotion.unit(NpcPose.rotate(restParent, glbDirection(new double[] {0, 1, 0})));
            double[] local = NpcPose.rotate(NpcPose.conjugate(pose.worldRotation(parent)), d);
            double[] yp = yawPitch(local, front, up);
            double yaw = Math.toRadians(Math.max(-EYE_YAW, Math.min(EYE_YAW, yp[0])));
            double pitch = Math.toRadians(Math.max(-EYE_PITCH, Math.min(EYE_PITCH, yp[1])));
            double[] right = NpcTestMotion.cross(up, front);
            double[] dir = new double[3];
            for (int k = 0; k < 3; k++) {
                dir[k] = Math.cos(pitch) * (Math.cos(yaw) * front[k] + Math.sin(yaw) * right[k]) + Math.sin(pitch) * up[k];
            }
            double[] restEye = {rig.restR[eye * 4], rig.restR[eye * 4 + 1], rig.restR[eye * 4 + 2], rig.restR[eye * 4 + 3]};
            double[] turn = NpcIk.fromTo(front, dir);
            double[] aimed = turn == null ? restEye : NpcPose.multiply(NpcPose.axisAngle(new double[] {turn[0], turn[1], turn[2]}, turn[3]), restEye);
            float[] wanted = {(float) aimed[0], (float) aimed[1], (float) aimed[2], (float) aimed[3]};
            NpcPose.slerp(pose.r, eye * 4, wanted, 0, (float) weight, pose.r, eye * 4);
        }
    }

    // ---- the automatic blink ----

    // Every BLINK_MIN_S to BLINK_MAX_S at random the lids close over BLINK_CLOSE_S and open over BLINK_OPEN_S, now and
    // then twice in a row, through the morphs blink_L and blink_R when the file has them; not while an expression sets
    // one of them, nor after npc blink off.
    static final double BLINK_MIN_S = 2;
    static final double BLINK_MAX_S = 6;
    static final double BLINK_CLOSE_S = 0.1;
    static final double BLINK_OPEN_S = 0.15;
    static final double DOUBLE_BLINK_CHANCE = 0.15;
    static final double DOUBLE_BLINK_GAP_S = 0.12;

    private void advanceBlink(double dt) {
        if (blinkMorphs.length == 0) {
            return;
        }
        if (blinkPhase >= 0) {
            blinkPhase += dt;
            if (blinkPhase >= BLINK_CLOSE_S + BLINK_OPEN_S) {
                blinkPhase = -1;
                blinkWait = random.nextDouble() < DOUBLE_BLINK_CHANCE ? DOUBLE_BLINK_GAP_S : nextBlinkWait();
            }
        } else if (blinkOn) {
            blinkWait -= dt;
            if (blinkWait <= 0) {
                blinkPhase = 0;
            }
        }
    }

    private double nextBlinkWait() {
        return BLINK_MIN_S + random.nextDouble() * (BLINK_MAX_S - BLINK_MIN_S);
    }

    // How far the lids are closed by the blink now, 0 to 1.
    double blinkWeight() {
        if (blinkPhase < 0 || !blinkOn) {
            return 0;
        }
        return blinkPhase < BLINK_CLOSE_S ? blinkPhase / BLINK_CLOSE_S : Math.max(0, 1 - (blinkPhase - BLINK_CLOSE_S) / BLINK_OPEN_S);
    }

    private void blink(NpcPose pose) {
        double w = blinkWeight();
        if (w <= 0) {
            return;
        }
        for (int m : blinkMorphs) {
            if (expressions.containsKey(m)) {
                return;
            }
        }
        for (int m : blinkMorphs) {
            pose.weights[m] = (float) Math.max(pose.weights[m], w);
        }
    }

    // Seconds until the next blink starts (for a view that stops drawing while nothing moves), -1 for none to come.
    double secondsToBlink() {
        return blinkOn && blinkMorphs.length > 0 && blinkPhase < 0 ? Math.max(0, blinkWait) : -1;
    }

    // For tests: the blink's dice.
    void random(java.util.Random random) {
        this.random = random;
        blinkWait = nextBlinkWait();
    }

    // ---- the user's drags ----

    // A finger takes hold of a part to pull it to target (glTF). The bones from its parent up to the skeleton's base or
    // the first locked one turn to follow; the part and that chain stop following the clip (they become joint poses,
    // which Reset hands back). The first finger of a gesture makes one undo step. False for a locked or fixed part.
    boolean grab(int finger, int node, double[] target) {
        return grab(finger, node, target, -1);
    }

    // With pin (a joint above node on its limb, or -1) held in its place: only what is below it moves. Below an elbow or
    // knee the forearm or shin folds, and the upper segment turns about its own axis for it (NpcIk.swingBelow).
    boolean grab(int finger, int node, double[] target, int pin) {
        if (node >= 0 && node == free.hips()) {
            free.grabHips(finger, target);
            return true;
        }
        if (node < 0 || node >= rig.nodeCount() || base[node] || locked[node]) {
            return false;
        }
        // The collarbone's inner end stands for its shoulder: pulled by itself it could only turn the back.
        int side = shoulderSide(node);
        int held = node;
        if (side >= 0) {
            node = roles.upperArm[side];
            if (locked[node] || shoulderLocked(side)) {
                return false;
            }
        }
        free.grabbed(node);
        if (grabs.isEmpty()) {
            remember();
        }
        List<Integer> chain = new ArrayList<>();
        int above = pin < 0 || locked[pin] ? -1 : upperOf(pin);
        for (int n = rig.parents[node]; n >= 0 && !base[n] && !locked[n]; n = rig.parents[n]) {
            chain.add(n);
            if (pin >= 0 && n == (above >= 0 ? above : pin)) {
                break;
            }
        }
        if (above >= 0 && !chain.contains(above)) {
            above = -1;
        }
        int[] bones = new int[chain.size() + 1];
        for (int i = 0; i < chain.size(); i++) {
            bones[i] = chain.get(i);
        }
        bones[chain.size()] = node;
        soften(shown, bones);
        bones = java.util.Arrays.copyOf(bones, chain.size());
        for (int b : bones) {
            hold(b, shown.rotation(b));
        }
        hold(node, shown.rotation(node));
        float[] world = rig.worlds(shown, new float[rig.nodeCount() * 16]);
        double[] offset = NpcIk.minus(NpcIk.position(world, node), NpcIk.position(world, held));
        Grab grab = new Grab(node, bones, plus(target, offset));
        grab.offset = offset;
        grab.shoulder = side;
        grab.pin = above >= 0 ? pin : -1;
        grab.above = above;
        if (side >= 0 && arms[side] != null && (poses.containsKey(arms[side][0]) || poses.containsKey(arms[side][1]))) {
            grab.hand = NpcIk.position(world, arms[side][2]);
        }
        for (int s = 0; side < 0 && s < 2; s++) {
            for (int b : bones) {
                grab.arm = roles.upperArm[s] >= 0 && b == roles.upperArm[s] ? s : grab.arm;
            }
        }
        grabs.put(finger, grab);
        publishGrabs();
        return true;
    }

    // A shoulder turns about the collarbone's inner end like the hand of a clock, it gets no wider: the pull up or down
    // turns it that way, and so does a pull sideways (outwards lowers it, inwards raises it); forward and back swing it
    // (user, 2027-01-01). The point on that arc for how far the finger went from where it took hold.
    private double[] shoulderArc(NpcPose pose, float[] world, Grab grab) {
        int[] girdle = roles.girdle[grab.shoulder];
        if (girdle.length == 0) {
            return grab.target;
        }
        int chest = rig.parents[girdle[0]];
        rig.worldsAlong(pose, grab.node, world);
        double[] centre = NpcIk.position(world, girdle[0]);
        double[] from = NpcIk.minus(grab.start, centre);
        double radius = NpcIk.length(from);
        if (radius < 1e-6) {
            return grab.target;
        }
        double[] turned = NpcPose.multiply(pose.worldRotation(chest), NpcPose.conjugate(new NpcPose(rig).worldRotation(chest)));
        double[] up = NpcPose.rotate(turned, new double[] {0, 1, 0});
        double[] front = NpcPose.rotate(turned, new double[] {0, 0, 1});
        double[] left = NpcPose.rotate(turned, new double[] {1, 0, 0});
        double sign = NpcIk.dot(from, left) < 0 ? -1 : 1;
        double[] pull = NpcIk.minus(grab.target, grab.start);
        double rise = NpcIk.dot(pull, up);
        double out = sign * NpcIk.dot(pull, left);
        double both = Math.abs(rise) + Math.abs(out);
        double raise = both < 1e-9 ? 0 : (rise * Math.abs(rise) - out * Math.abs(out)) / both;
        double swing = NpcIk.dot(pull, front);
        double[] q = NpcPose.multiply(NpcPose.axisAngle(front, sign * clampTurn(raise / radius)), NpcPose.axisAngle(up, -sign * clampTurn(swing / radius)));
        return plus(centre, NpcPose.rotate(q, from));
    }

    private static double clampTurn(double radians) {
        return Math.max(-1, Math.min(1, radians));
    }

    // The side whose shoulder this part is (the upper arm's joint or the shoulder girdle), or -1.
    private int shoulderSide(int node) {
        for (int s = 0; s < 2; s++) {
            if (roles.upperArm[s] < 0) {
                continue;
            }
            if (node == roles.upperArm[s]) {
                return s;
            }
            for (int n : roles.girdle[s]) {
                if (n == node) {
                    return s;
                }
            }
        }
        return -1;
    }

    private static double[] plus(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    // A twist or bend gesture (NpcPoseGestures): node and other the parts under the two fingers (the same for a turn of
    // that part), degrees their turn on screen, spread their distance over the starting one, toward the direction to the
    // viewer. The first call of a gesture is one undo step; the moved bones are held as poses.
    void twist(int node, int other, double degrees, double spread, double[] toward) {
        if (node < 0 || other < 0 || node >= rig.nodeCount() || other >= rig.nodeCount()) {
            return;
        }
        if (twistStart == null) {
            remember();
            twistStart = new NpcPose(rig);
            twistStart.set(shown);
        }
        for (Map.Entry<Integer, double[]> e : twistBend.apply(twistStart, node, other, degrees, spread, toward, limits).entrySet()) {
            if (!locked[e.getKey()]) {
                hold(e.getKey(), e.getValue());
            }
        }
    }

    void twistEnd() {
        twistStart = null;
    }

    void drag(int finger, double[] target) {
        if (free.dragsHips(finger)) {
            free.dragHips(target);
            return;
        }
        Grab grab = grabs.get(finger);
        if (grab != null) {
            double[] to = free.aboveFloor(plus(target, grab.offset));
            grab.moved += NpcIk.length(NpcIk.minus(to, grab.target));
            grab.target = to;
        }
    }

    // The upper joint of the limb whose middle joint (elbow, knee) this is, or -1.
    private int upperOf(int middle) {
        for (int s = 0; s < 2; s++) {
            if (middle == roles.forearm[s]) {
                return roles.upperArm[s];
            }
            if (middle == roles.shin[s]) {
                return roles.thigh[s];
            }
        }
        return -1;
    }

    // The direction to the viewer (glTF, unit) for a one-finger drag, asked once at its start: see sidePlane.
    void seenFrom(int finger, double[] toward) {
        Grab grab = grabs.get(finger);
        if (grab != null) {
            grab.toward = toward;
        }
    }

    void release(int finger) {
        if (free.dragsHips(finger)) {
            free.releaseHips();
            return;
        }
        if (grabs.remove(finger) != null) {
            publishGrabs();
        }
    }

    boolean dragging() {
        return !grabs.isEmpty();
    }

    // The bones something takes over now keep what they lie beyond their limits in this pose, no more (no snap back).
    private void soften(NpcPose from, int... nodes) {
        if (nodes == null) {
            return;
        }
        for (int n : nodes) {
            limits.soften(from, n);
        }
        if (collisions != null) {
            collisions.start(from);
        }
    }

    // A joint pose at full strength at once.
    private void hold(int node, double[] q) {
        Layer layer = poses.get(node);
        if (layer == null) {
            layer = new Layer(q, 0);
            poses.put(node, layer);
        }
        layer.target = q.clone();
        layer.shown = q.clone();
        layer.strength = 1;
        layer.goal = 1;
        layer.leaving = false;
        layer.fade = 0;
    }

    // Cyclic coordinate descent over every grab's chain, nearest bone first, each turn kept within the joint limits
    // (bones the limits lock are skipped; an upper arm's turn is shared with the shoulder girdle by the arm-raise rule).
    // First the limb alone; the trunk gives only for an arm pulled further than it is long (trunkGives), and
    // then stiffly (TRUNK_STIFFNESS), each spine bone within its share of the spine's range. The result is kept as joint
    // poses, so it stays when the finger lets go.
    private void solveGrabs(NpcPose pose, float[] world) {
        boolean collide = collisions != null && markMovable();
        for (Grab grab : grabs.values()) {
            if (grab.pin >= 0) {
                grab.aim = grab.target;
                continue;
            }
            if (collide) {
                bringForward(pose, grab);
            }
            if (grab.shoulder >= 0) {
                grab.aim = shoulderArc(pose, world, grab);
                continue;
            }
            grab.aim = collide ? collisions.outside(pose, reachable(pose, world, grab), collisions.partOf(grab.node)) : sidePlane(pose, grab);
        }
        boolean[] gives = new boolean[grabs.size()];
        boolean any = false;
        int at = 0;
        for (Grab grab : grabs.values()) {
            grab.trunkGives = trunkGives(pose, world, grab);
            grab.girdleGives = grab.arm < 0 || girdleGives(pose, world, grab);
            gives[at] = grab.trunkGives;
            any |= gives[at++];
        }
        double before = Double.MAX_VALUE;
        for (int phase = 0; phase < (any ? 2 : 1); phase++) {
            if (phase == 1) {
                double after = grabsMiss(pose, world);
                // The limb reached, or it still closes in (the next frames carry on): the trunk stays.
                if (after <= GRAB_TOLERANCE * height || before - after > GRAB_STALL * height) {
                    break;
                }
            }
            for (int pass = 0; pass < DRAG_PASSES; pass++) {
                if (phase == 0 && pass == DRAG_PASSES - 1) {
                    before = grabsMiss(pose, world);
                }
                int g = -1;
                for (Grab grab : grabs.values()) {
                    g++;
                    if (grab.pin >= 0) {
                        if (pass % SEARCH_EVERY == 0) {
                            NpcIk.swingBelow(pose, grab.above, roles.twistBones(grab.above, grab.pin), grab.pin, grab.node, grab.target, grab.toward, world,
                                limits, collide && grab.arm >= 0 ? arm -> collisions.armExcess(arm, grab.arm) : null);
                        }
                        continue;
                    }
                    boolean folds = grab.arm >= 0 && foldsElbow(grab);
                    if (folds && pass % SEARCH_EVERY == 0) {
                        NpcIk.fold(pose, roles.upperArm[grab.arm], roles.forearm[grab.arm], grab.node, grab.aim, world, limits);
                    }
                    for (int bone : grab.chain) {
                        if (folds && bone != roles.upperArm[grab.arm] && roles.descends(bone, roles.upperArm[grab.arm])) {
                            continue;
                        }
                        if ((trunk[bone] && (phase == 0 || !gives[g])) || limits.fixed(bone) || follows(grab, bone)) {
                            continue;
                        }
                        rig.worldsAlong(pose, grab.node, world);
                        double[] joint = NpcIk.position(world, bone);
                        double[] turn = NpcIk.fromTo(NpcIk.minus(NpcIk.position(world, grab.node), joint), NpcIk.minus(grab.aim, joint));
                        if (turn == null) {
                            continue;
                        }
                        if (folds && bone == roles.upperArm[grab.arm]) {
                            if (grab.girdleGives) {
                                NpcIk.turn(pose, bone, new double[] {turn[0], turn[1], turn[2]}, turn[3], limits, locked, couplings);
                            }
                            NpcIk.aimLimb(pose, bone, roles.twistBones(bone, roles.forearm[grab.arm]), roles.forearm[grab.arm], grab.node, grab.aim,
                                chestUp(pose, grab.arm), world, limits, pass % SEARCH_EVERY == 0,
                                collide ? arm -> collisions.armExcess(arm, grab.arm) : null);
                            continue;
                        }
                        if (!grab.girdleGives && bone == roles.upperArm[grab.arm]) {
                            NpcIk.turnAlone(pose, bone, new double[] {turn[0], turn[1], turn[2]}, turn[3], limits);
                            continue;
                        }
                        NpcIk.turn(pose, bone, new double[] {turn[0], turn[1], turn[2]}, turn[3] * (trunk[bone] ? TRUNK_STIFFNESS : 1), limits, locked,
                            couplings);
                    }
                }
                // Each step ends outside the body: what went in slides back out along the surface.
                if (collide) {
                    markMovable();
                    collisions.resolve(pose, movable, active, locked, 1, false);
                }
            }
        }
        for (Grab grab : grabs.values()) {
            // A pulled shoulder leaves a posed arm's hand where it was, as far as the arm reaches.
            if (grab.hand != null) {
                int[] arm = arms[grab.shoulder];
                NpcIk.reachByArm(pose, arm[0], arm[1], arm[2], grab.hand, limits, locked);
                hold(arm[0], pose.rotation(arm[0]));
                hold(arm[1], pose.rotation(arm[1]));
            }
            for (int bone : grab.chain) {
                hold(bone, pose.rotation(bone));
            }
        }
        // An arm the dragged leg pushed aside stays there (NpcCollisions.armGivesWay).
        if (collide) {
            for (int side = 0; side < 2; side++) {
                for (int n = arms[side] == null ? -1 : arms[side][2]; n >= 0 && !trunk[n] && !base[n]; n = rig.parents[n]) {
                    Layer layer = poses.get(n);
                    if (layer != null && !layer.leaving && layer.strength >= 1 && !active[n] && !locked[n]) {
                        hold(n, pose.rotation(n));
                    }
                }
            }
        }
        // What the couplings bent (the knee for its hip, the lower spine) stays with the drag too.
        for (int n = 0; n < couplings.touched.length; n++) {
            if (couplings.touched[n] && !locked[n]) {
                hold(n, pose.rotation(n));
            }
        }
    }

    // A dragged arm, and the back that helps it, turn no faster than ARM_SPEED and TRUNK_SPEED from the last frame shown;
    // what is shown is what stays.
    private void calmArms(NpcPose pose, float[] began) {
        for (Grab grab : grabs.values()) {
            for (int n : grab.chain) {
                if (grab.arm < 0 && grab.pin < 0) {
                    continue;
                }
                double most = trunk[n] ? Math.toRadians(TRUNK_SPEED) * stepSeconds
                    : Math.toRadians(ARM_SPEED) * stepSeconds + FINGER_LEAD * grab.moved / height;
                int i = n * 4;
                double dot = Math.abs(began[i] * pose.r[i] + began[i + 1] * pose.r[i + 1] + began[i + 2] * pose.r[i + 2] + began[i + 3] * pose.r[i + 3]);
                double turn = 2 * Math.acos(Math.min(1, dot));
                if (turn > most) {
                    NpcPose.slerp(began, i, pose.r, i, (float) (most / turn), pose.r, i);
                }
                hold(n, pose.rotation(n));
            }
            grab.moved = 0;
        }
    }

    // A part below the elbow is dragged and the elbow is free: it folds by the distance (NpcIk.fold), the shoulder aims.
    private boolean foldsElbow(Grab grab) {
        int fore = roles.forearm[grab.arm];
        return fore >= 0 && !locked[fore] && grab.node != fore && roles.descends(grab.node, fore) && !locked[roles.upperArm[grab.arm]];
    }

    // One finger moves a hand across the picture only. Dragged over the body it comes forward to lie on what the finger
    // covers (a shin, the chest), and keeps that depth afterwards, so arms go round the legs from the front (user,
    // 2027-01-01). It is never pushed back.
    private void bringForward(NpcPose pose, Grab grab) {
        if (grab.toward == null || grab.arm < 0 || arms[grab.arm] == null || grab.node != arms[grab.arm][2]) {
            return;
        }
        double front = collisions.front(pose, grab.target, grab.toward, collisions.partOf(grab.node));
        if (front > grab.depth) {
            grab.depth = Math.min(front, grab.depth + DEPTH_SPEED * height * stepSeconds);
        }
    }

    // A dragged knee stays at the thigh's length from its hip, while one finger moves its target across the picture only,
    // at the depth it was grabbed: seen from the front the target then lies nearer to the hip than the knee can be. Such
    // a target is taken out along the pelvis's front to where the thigh reaches it, so the knee comes up in front of the
    // body and stays under the finger (user, 2027-01-01). Left where it was, the leg swung sideways and stuck.
    private double[] reachable(NpcPose pose, float[] world, Grab grab) {
        for (int side = 0; side < 2; side++) {
            if (roles.shin[side] != grab.node || roles.thigh[side] < 0) {
                continue;
            }
            rig.worldsAlong(pose, grab.node, world);
            double[] hip = NpcIk.position(world, roles.thigh[side]);
            double length = NpcIk.length(NpcIk.minus(NpcIk.position(world, grab.node), hip));
            double[] target = sidePlane(pose, grab);
            double[] way = NpcIk.minus(target, hip);
            double room = length * length - NpcIk.dot(way, way);
            if (room <= 0) {
                return target;
            }
            double[] front = ofHips(pose, 0, 0, 1);
            double along = NpcIk.dot(way, front);
            double t = Math.sqrt(along * along + room) - along;
            return new double[] {target[0] + front[0] * t, target[1] + front[1] * t, target[2] + front[2] * t};
        }
        return sidePlane(pose, grab);
    }

    // A direction of the resting figure (x her left, y up, z front) as the hips stand in this pose.
    private double[] ofHips(NpcPose pose, double x, double y, double z) {
        return NpcPose.rotate(NpcPose.multiply(pose.worldRotation(roles.hips), NpcPose.conjugate(new NpcPose(rig).worldRotation(roles.hips))),
            new double[] {x, y, z});
    }

    // A leg dragged while seen from the side moves up, down, forward and back only: its target slides along the line of
    // sight back to the plane it was grabbed in. Without this a camera a little above the figure turned an upward drag
    // into a push against the other leg, and the knee slipped under it and sank (user, 2027-01-01).
    private double[] sidePlane(NpcPose pose, Grab grab) {
        if (grab.depth > 0) {
            return new double[] {grab.target[0] + grab.toward[0] * grab.depth, grab.target[1] + grab.toward[1] * grab.depth,
                grab.target[2] + grab.toward[2] * grab.depth};
        }
        if (grab.toward == null || roles.hips < 0 || legSide(grab) < 0) {
            return grab.target;
        }
        double[] left = ofHips(pose, 1, 0, 0);
        double across = NpcIk.dot(grab.toward, left);
        if (Math.abs(across) < SIDE_VIEW) {
            return grab.target;
        }
        double t = -NpcIk.dot(NpcIk.minus(grab.target, grab.start), left) / across;
        return new double[] {grab.target[0] + grab.toward[0] * t, grab.target[1] + grab.toward[1] * t, grab.target[2] + grab.toward[2] * t};
    }

    private boolean trunkHelps() {
        for (Grab grab : grabs.values()) {
            if (grab.trunkGives) {
                return true;
            }
        }
        return false;
    }

    // The side of the leg this grab pulls (its thigh turns for it), or -1.
    private int legSide(Grab grab) {
        for (int side = 0; side < 2; side++) {
            for (int n : grab.chain) {
                if (roles.thigh[side] >= 0 && n == roles.thigh[side]) {
                    return side;
                }
            }
        }
        return -1;
    }

    // Whether the trunk may turn for this grab. A leg never turns it (the hip's own coupling rounds the lower back), an
    // arm only when its target lies further from the shoulder than the arm is long: an arm that is merely blocked, or at
    // a joint's limit, leaves the back and with it the other arm alone (user, 2027-01-01). A part of the trunk itself does.
    private boolean trunkGives(NpcPose pose, float[] world, Grab grab) {
        if (grab.pin >= 0 || legSide(grab) >= 0 || grab.shoulder >= 0) {
            return false;
        }
        for (int side = 0; side < 2; side++) {
            int shoulder = roles.upperArm[side];
            boolean arm = false;
            for (int n : grab.chain) {
                arm |= shoulder >= 0 && n == shoulder;
            }
            if (!arm) {
                continue;
            }
            return beyondArm(pose, world, grab, shoulder);
        }
        return true;
    }

    // Whether the target lies further from the shoulder than the arm is long down to the grabbed part.
    private boolean beyondArm(NpcPose pose, float[] world, Grab grab, int shoulder) {
        rig.worldsAlong(pose, grab.node, world);
        double length = 0;
        for (int n = grab.node; n != shoulder; n = rig.parents[n]) {
            length += NpcIk.length(NpcIk.minus(NpcIk.position(world, n), NpcIk.position(world, rig.parents[n])));
        }
        return NpcIk.length(NpcIk.minus(grab.aim, NpcIk.position(world, shoulder))) > length;
    }

    // Whether the shoulder girdle turns along with the upper arm: to raise the arm above the shoulder (seen from the
    // chest), or when the arm is too short. Below that the arm moves alone, so pulling the hands forward no longer draws
    // the shoulders together (user, 2027-01-01).
    private boolean girdleGives(NpcPose pose, float[] world, Grab grab) {
        int shoulder = roles.upperArm[grab.arm];
        if (shoulderLocked(grab.arm)) {
            return false;
        }
        if (roles.girdle[grab.arm].length == 0 || beyondArm(pose, world, grab, shoulder)) {
            return true;
        }
        return NpcIk.dot(NpcIk.minus(grab.aim, NpcIk.position(world, shoulder)), chestUp(pose, grab.arm)) > 0;
    }

    // Up as the chest stands in this pose.
    private double[] chestUp(NpcPose pose, int side) {
        int chest = rig.parents[roles.girdle[side].length > 0 ? roles.girdle[side][0] : roles.upperArm[side]];
        return NpcPose.rotate(NpcPose.multiply(pose.worldRotation(chest), NpcPose.conjugate(new NpcPose(rig).worldRotation(chest))),
            new double[] {0, 1, 0});
    }

    // The bone shares the turn of a lead bone (the shoulder girdle with the upper arm) that this grab turns itself.
    private boolean follows(Grab grab, int bone) {
        int lead = limits.splitLead(bone);
        if (lead < 0 || lead == bone) {
            return false;
        }
        for (int n : grab.chain) {
            if (n == lead) {
                return true;
            }
        }
        return false;
    }

    // The largest distance of a grabbed part from its target.
    private double grabsMiss(NpcPose pose, float[] world) {
        double miss = 0;
        for (Grab grab : grabs.values()) {
            rig.worldsAlong(pose, grab.node, world);
            miss = Math.max(miss, NpcIk.length(NpcIk.minus(NpcIk.position(world, grab.node), grab.aim)));
        }
        return miss;
    }

    private void publishLocks() {
        int[] out = new int[locks.size()];
        int i = 0;
        for (int node : locks.keySet()) {
            if (!underShoulderLock(node)) {
                out[i++] = node;
            }
        }
        lockedNow = java.util.Arrays.copyOf(out, i);
    }

    // The shoulder is locked as a whole: its girdle is held, its upper arm turns in it.
    private boolean shoulderLocked(int side) {
        return roles.girdle[side].length > 0 && locks.containsKey(roles.upperArm[side]);
    }

    // A girdle bone past the collarbone, held by its shoulder's lock: not named or marked by itself.
    private boolean underShoulderLock(int node) {
        int side = shoulderSide(node);
        return side >= 0 && shoulderLocked(side) && node != roles.upperArm[side] && node != roles.girdle[side][0];
    }

    private void markLocked() {
        java.util.Arrays.fill(locked, false);
        for (int node : locks.keySet()) {
            int side = shoulderSide(node);
            locked[node] = side < 0 || node != roles.upperArm[side] || !shoulderLocked(side) || locks.containsKey(roles.forearm[side]);
        }
    }

    private void publishGrabs() {
        int[] out = new int[grabs.size()];
        int i = 0;
        for (Grab grab : grabs.values()) {
            out[i++] = grab.node;
        }
        grabbedNow = out;
    }

    // The head's front in its own frame: the figure's front (+z of the figure frame) through its rest world turn.
    private double[] frontOf(NpcPose pose, int head) {
        double[] front = glbDirection(headFront);
        NpcPose rest = new NpcPose(rig);
        return NpcPose.rotate(NpcPose.conjugate(rest.worldRotation(head)), front);
    }

    private double[] cameraPoint(NpcPose pose) {
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        double[] head = NpcIk.position(world, headChain[headChain.length - 1]);
        return new double[] {head[0] + cameraGlb[0] * 100, head[1] + cameraGlb[1] * 100, head[2] + cameraGlb[2] * 100};
    }

    double[] glbPoint(double[] figure) {
        float[] m = figureToGlb;
        double x = figure[0];
        double y = figure[1];
        double z = figure[2];
        return new double[] {m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]};
    }

    double[] figurePoint(double[] glb) {
        float[] inverse = GlbRig.invert(figureToGlb, 0);
        return new double[] {
            inverse[0] * glb[0] + inverse[4] * glb[1] + inverse[8] * glb[2] + inverse[12],
            inverse[1] * glb[0] + inverse[5] * glb[1] + inverse[9] * glb[2] + inverse[13],
            inverse[2] * glb[0] + inverse[6] * glb[1] + inverse[10] * glb[2] + inverse[14]
        };
    }

    private double[] glbDirection(double[] figure) {
        float[] m = figureToGlb;
        double[] d = {m[0] * figure[0] + m[4] * figure[1] + m[8] * figure[2], m[1] * figure[0] + m[5] * figure[1] + m[9] * figure[2],
            m[2] * figure[0] + m[6] * figure[1] + m[10] * figure[2]};
        double[] u = NpcTestMotion.unit(d);
        return u == null ? new double[] {0, 0, 1} : u;
    }

    // ---- commands ----

    // One npc line without "npc" ("play wave loop fade 0.5"), on the stepping thread.
    Result run(String line) {
        String[] w = line.trim().split("\\s+");
        String verb = w.length == 0 ? "" : w[0].toLowerCase(Locale.ROOT);
        try {
            switch (verb) {
                case "state":
                    return ok("");
                case "clips":
                    return new Result(true, null, "\"clips\":" + clipsJson());
                case "expressions":
                    return new Result(true, null, "\"expressions\":" + expressionsJson());
                case "joints":
                    return new Result(true, null, "\"joints\":" + jointsJson(w.length > 1 ? w[1] : ""));
                case "play":
                    return play(w);
                case "stop":
                    player.play(NpcMotion.REST, true, 1, number(w, "fade", DEFAULT_FADE));
                    return ok("");
                case "pause":
                    player.pause(true);
                    return ok("");
                case "resume":
                    player.pause(false);
                    return ok("");
                case "blend":
                    return blend(w);
                case "expression":
                    return expression(w);
                case "look-at":
                    return lookAt(w);
                case "pose":
                    return pose(w);
                case "reach":
                    return reach(w);
                case "blink":
                    if (w.length < 2 || (!"on".equals(w[1]) && !"off".equals(w[1]))) {
                        return error("say npc blink on or npc blink off");
                    }
                    blinkOn = "on".equals(w[1]);
                    return ok("");
                case "lock":
                    return lock(w, true);
                case "unlock":
                    return lock(w, false);
                case "reset":
                    remember();
                    clearLayers(number(w, "fade", DEFAULT_FADE));
                    return ok("");
                case "undo":
                    return history(undo, redo, "nothing to undo");
                case "redo":
                    return history(redo, undo, "nothing to redo");
                case "save-pose":
                    return savePose(w);
                case "hand":
                    return hand(w);
                case "root":
                case "foot":
                case "contact":
                case "floor":
                case "sequence": {
                    String wrong = free.run(w, number(w, "fade", DEFAULT_FADE));
                    return wrong == null ? ok("") : error(wrong);
                }
                default:
                    return error("unknown npc command " + verb + "; " + USAGE);
            }
        } catch (IllegalArgumentException wrong) {
            return error(wrong.getMessage());
        }
    }

    static final String USAGE = "say npc state, clips, expressions, joints [TEXT], play CLIP [loop|once] [speed S] [fade SEC], stop [fade SEC], "
        + "pause, resume, blend CLIP W|off, expression NAME W|off [fade SEC], look-at camera|X Y Z|off [weight W] [fade SEC], "
        + "pose JOINT RX RY RZ|off|clear [fade SEC], reach left|right X Y Z|off [fade SEC], blink on|off, lock JOINT, unlock JOINT|all, reset, undo, redo, "
        + "save-pose NAME, hand left|right relaxed|fist|point|grip|open [WEIGHT] [FADE]|off [FADE], " + NpcFreePose.USAGE;

    private Result play(String[] w) {
        if (w.length < 2) {
            return error("say npc play CLIP (npc clips lists them)");
        }
        NpcMotion motion = motion(w[1]);
        if (motion == null) {
            return error("no clip " + w[1] + "; clips: " + clipNames());
        }
        boolean once = has(w, "once");
        double speed = number(w, "speed", 1);
        if (!(speed > 0) || speed > 10) {
            return error("speed must be above 0 and at most 10");
        }
        player.play(motion, !once, speed, number(w, "fade", DEFAULT_FADE));
        player.pause(false);
        return ok("");
    }

    private Result blend(String[] w) {
        if (w.length < 3 && !(w.length == 2 && "off".equals(w[1]))) {
            return error("say npc blend CLIP WEIGHT (0 to 1) or npc blend off");
        }
        if ("off".equals(w[1])) {
            player.blend(null, 0);
            return ok("");
        }
        NpcMotion motion = motion(w[1]);
        if (motion == null) {
            return error("no clip " + w[1] + "; clips: " + clipNames());
        }
        double weight = parse(w[2], "weight");
        if (weight < 0 || weight > 1) {
            return error("the blend weight is 0 to 1");
        }
        player.blend(motion, weight);
        return ok("");
    }

    private Result expression(String[] w) {
        if (w.length < 3) {
            return error("say npc expression NAME WEIGHT (0 to 1) [fade SEC] or npc expression NAME off (npc expressions lists them)");
        }
        int morph = morph(w[1]);
        if (morph < 0) {
            return error("no expression " + w[1] + "; expressions: " + morphNames());
        }
        double fade = number(w, "fade", DEFAULT_FADE);
        remember();
        if ("off".equals(w[2])) {
            Layer layer = expressions.get(morph);
            if (layer != null) {
                layer.leaving = true;
                layer.fade = fade;
            }
            return ok("");
        }
        double weight = parse(w[2], "weight");
        if (weight < 0 || weight > 1) {
            return error("an expression weight is 0 to 1");
        }
        Layer layer = expressions.get(morph);
        if (layer == null) {
            layer = new Layer(new double[] {weight}, fade);
            layer.shown[0] = shown.weights[morph];
            expressions.put(morph, layer);
        }
        layer.target = new double[] {weight};
        layer.leaving = false;
        layer.fade = fade;
        return ok("");
    }

    private Result lookAt(String[] w) {
        if (w.length < 2) {
            return error("say npc look-at camera, npc look-at X Y Z (figure frame), or npc look-at off");
        }
        if (headChain.length == 0) {
            return error("this figure has no head joint to turn");
        }
        double fade = number(w, "fade", DEFAULT_FADE);
        if ("off".equals(w[1])) {
            remember();
            if (look != null) {
                look.leaving = true;
                look.fade = fade;
            }
            return ok("");
        }
        double[] target;
        boolean camera = "camera".equals(w[1]);
        if (camera) {
            target = new double[] {0, 0, 0};
        } else {
            if (w.length < 4) {
                return error("say npc look-at X Y Z: a point in the figure's frame (+x her left, +y up, +z her front, 1 = her height)");
            }
            target = glbPoint(new double[] {parse(w[1], "x"), parse(w[2], "y"), parse(w[3], "z")});
        }
        double weight = number(w, "weight", 1);
        remember();
        soften(shown, headChain);
        lookCamera = camera;
        if (look == null) {
            look = new Layer(target, fade);
        }
        look.target = target;
        if (look.strength == 0) {
            look.shown = target.clone();
        }
        look.leaving = false;
        look.fade = fade;
        look.goal = weight;
        lookWeight = weight;
        return ok("");
    }

    private double lookWeight = 1;

    private Result pose(String[] w) {
        if (w.length < 2) {
            return error("say npc pose JOINT RX RY RZ (degrees, about the parent's axes from the rest pose), npc pose JOINT off, or npc pose clear");
        }
        double fade = number(w, "fade", DEFAULT_FADE);
        if ("clear".equals(w[1])) {
            remember();
            for (Layer layer : poses.values()) {
                layer.leaving = true;
                layer.fade = fade;
            }
            return ok("");
        }
        int node = joint(w[1]);
        if (node < 0) {
            return error("no joint " + w[1] + "; npc joints lists them");
        }
        if (w.length >= 3 && "off".equals(w[2])) {
            remember();
            Layer layer = poses.get(node);
            if (layer != null) {
                layer.leaving = true;
                layer.fade = fade;
            }
            return ok("");
        }
        if (w.length < 5) {
            return error("say npc pose " + w[1] + " RX RY RZ (degrees)");
        }
        double[] target = euler(node, parse(w[2], "rx"), parse(w[3], "ry"), parse(w[4], "rz"));
        remember();
        soften(shown, node);
        Layer layer = poses.get(node);
        if (layer == null) {
            layer = new Layer(target, fade);
            poses.put(node, layer);
        }
        layer.target = target;
        layer.leaving = false;
        layer.fade = fade;
        return ok("");
    }

    // Rest rotation turned by x, then y, then z degrees about the parent's axes: Q(z) Q(y) Q(x) * rest.
    private double[] euler(int node, double x, double y, double z) {
        double[] q = NpcPose.multiply(NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(z)),
            NpcPose.multiply(NpcPose.axisAngle(new double[] {0, 1, 0}, Math.toRadians(y)), NpcPose.axisAngle(new double[] {1, 0, 0}, Math.toRadians(x))));
        double[] rest = {rig.restR[node * 4], rig.restR[node * 4 + 1], rig.restR[node * 4 + 2], rig.restR[node * 4 + 3]};
        return NpcPose.multiply(q, rest);
    }

    private Result reach(String[] w) {
        if (w.length < 3 || (!"left".equals(w[1]) && !"right".equals(w[1]))) {
            return error("say npc reach left|right X Y Z (figure frame) or npc reach left|right off");
        }
        int side = "left".equals(w[1]) ? 0 : 1;
        if (arms[side] == null) {
            return error("this figure has no " + w[1] + " arm joints (upper arm, forearm, hand)");
        }
        double fade = number(w, "fade", DEFAULT_FADE);
        if ("off".equals(w[2])) {
            remember();
            if (reach[side] != null) {
                reach[side].leaving = true;
                reach[side].fade = fade;
            }
            return ok("");
        }
        if (w.length < 5) {
            return error("say npc reach " + w[1] + " X Y Z");
        }
        double[] target = glbPoint(new double[] {parse(w[2], "x"), parse(w[3], "y"), parse(w[4], "z")});
        remember();
        soften(shown, arms[side]);
        if (reach[side] == null) {
            reach[side] = new Layer(target, fade);
        }
        reach[side].target = target;
        reach[side].leaving = false;
        reach[side].fade = fade;
        return ok("");
    }

    private Result lock(String[] w, boolean lock) {
        if (w.length < 2) {
            return error(lock ? "say npc lock JOINT" : "say npc unlock JOINT or npc unlock all");
        }
        if (!lock && "all".equals(w[1])) {
            remember();
            locks.clear();
            java.util.Arrays.fill(locked, false);
            publishLocks();
            return ok("");
        }
        int node = joint(w[1]);
        if (node < 0) {
            return error("no joint " + w[1] + "; npc joints lists them");
        }
        remember();
        int side = shoulderSide(node);
        if (side >= 0 && roles.girdle[side].length > 0) {
            // A fixed shoulder stays in its place; the arm still moves in it (user, 2027-01-01).
            node = roles.upperArm[side];
            for (int n : roles.girdle[side]) {
                if (lock) {
                    NpcPose within = new NpcPose(rig);
                    within.set(shown);
                    if (!limits.fixed(n)) {
                        limits.clampStrict(within, n);
                    }
                    locks.put(n, within.rotation(n));
                } else {
                    locks.remove(n);
                }
            }
        }
        if (lock) {
            // A lock lasts: it keeps only what a body can do, also when a clip holds the bone outside its limits.
            NpcPose within = new NpcPose(rig);
            within.set(shown);
            if (!limits.fixed(node)) {
                limits.clampStrict(within, node);
            }
            locks.put(node, within.rotation(node));
        } else {
            locks.remove(node);
        }
        // Shoulder and elbow both locked hold the whole arm, as it is now.
        for (int s = 0; s < 2 && lock; s++) {
            if (node == roles.forearm[s] && shoulderLocked(s)) {
                NpcPose within = new NpcPose(rig);
                within.set(shown);
                if (!limits.fixed(roles.upperArm[s])) {
                    limits.clampStrict(within, roles.upperArm[s]);
                }
                locks.put(roles.upperArm[s], within.rotation(roles.upperArm[s]));
            }
        }
        markLocked();
        publishLocks();
        return ok("");
    }

    private void clearLayers(double fade) {
        free.clear(fade);
        hands.clear(fade);
        for (Layer layer : poses.values()) {
            layer.leaving = true;
            layer.fade = fade;
        }
        for (Layer layer : expressions.values()) {
            layer.leaving = true;
            layer.fade = fade;
        }
        if (look != null) {
            look.leaving = true;
            look.fade = fade;
        }
        for (Layer layer : reach) {
            if (layer != null) {
                layer.leaving = true;
                layer.fade = fade;
            }
        }
        locks.clear();
        java.util.Arrays.fill(locked, false);
        grabs.clear();
        publishLocks();
        publishGrabs();
    }

    private Snapshot snapshot() {
        Snapshot s = new Snapshot();
        for (Map.Entry<Integer, Layer> e : poses.entrySet()) {
            if (!e.getValue().leaving) {
                s.poses.put(e.getKey(), e.getValue().target.clone());
            }
        }
        for (Map.Entry<Integer, Layer> e : expressions.entrySet()) {
            if (!e.getValue().leaving) {
                s.expressions.put(e.getKey(), e.getValue().target.clone());
            }
        }
        s.locks.putAll(locks);
        s.free = free.save();
        s.hands = hands.save();
        if (look != null && !look.leaving) {
            s.look = look.target.clone();
            s.lookCamera = lookCamera;
        }
        for (int side = 0; side < 2; side++) {
            if (reach[side] != null && !reach[side].leaving) {
                s.reach[side] = reach[side].target.clone();
            }
        }
        return s;
    }

    private void restore(Snapshot s) {
        if (s.free != null) {
            free.restore(s.free);
        }
        if (s.hands != null) {
            hands.restore(s.hands);
        }
        poses.clear();
        NpcPose restored = new NpcPose(rig);
        restored.set(shown);
        for (Map.Entry<Integer, double[]> e : s.poses.entrySet()) {
            Layer layer = new Layer(e.getValue(), DEFAULT_FADE);
            layer.strength = 1;
            poses.put(e.getKey(), layer);
            for (int i = 0; i < 4; i++) {
                restored.r[e.getKey() * 4 + i] = (float) e.getValue()[i];
            }
        }
        for (int node : s.poses.keySet()) {
            soften(restored, node);
        }
        if (s.look != null) {
            soften(shown, headChain);
        }
        for (int side = 0; side < 2; side++) {
            if (s.reach[side] != null) {
                soften(shown, arms[side]);
            }
        }
        expressions.clear();
        for (Map.Entry<Integer, double[]> e : s.expressions.entrySet()) {
            Layer layer = new Layer(e.getValue(), DEFAULT_FADE);
            layer.strength = 1;
            expressions.put(e.getKey(), layer);
        }
        locks.clear();
        java.util.Arrays.fill(locked, false);
        for (Map.Entry<Integer, double[]> e : s.locks.entrySet()) {
            locks.put(e.getKey(), e.getValue());
        }
        markLocked();
        grabs.clear();
        publishLocks();
        publishGrabs();
        look = null;
        if (s.look != null) {
            look = new Layer(s.look, DEFAULT_FADE);
            look.goal = lookWeight;
            look.strength = lookWeight;
            lookCamera = s.lookCamera;
        }
        for (int side = 0; side < 2; side++) {
            reach[side] = null;
            if (s.reach[side] != null) {
                reach[side] = new Layer(s.reach[side], DEFAULT_FADE);
                reach[side].strength = 1;
            }
        }
    }

    // What the user or the AI posed, for a view that closes by itself (resumePose on the same model's next animator); null
    // when nothing was changed. Only when no thread steps this animator any more.
    Object keptPose() {
        return undo.isEmpty() ? null : snapshot();
    }

    // Takes a keptPose of the same model over, as one step that Undo takes back; before the first step or on its thread.
    void resumePose(Object kept) {
        remember();
        restore((Snapshot) kept);
    }

    // Before a change to the layers: the state now goes on the undo stack, and the redo stack is cleared.
    private void remember() {
        undo.push(snapshot());
        while (undo.size() > HISTORY) {
            undo.removeLast();
        }
        redo.clear();
    }

    private Result history(Deque<Snapshot> from, Deque<Snapshot> to, String empty) {
        if (from.isEmpty()) {
            return error(empty);
        }
        to.push(snapshot());
        restore(from.pop());
        return ok("");
    }

    private Result savePose(String[] w) {
        if (w.length < 2 || !w[1].matches("[A-Za-z0-9_-]{1,40}")) {
            return error("say npc save-pose NAME (letters, digits, - and _; then npc play pose:NAME), or npc save-pose auto");
        }
        if (w[1].equals("auto")) {
            int number = saved.size() + 1;
            while (saved.containsKey(POSE_PREFIX + "pose-" + number)) {
                number++;
            }
            w = new String[] {w[0], "pose-" + number};
        }
        NpcPose copy = new NpcPose(rig);
        copy.set(shown);
        // A saved pose is played later as a trusted clip: only what a body can do goes in (bones a clip held outside their
        // limits are brought within; bones the table locks, such as the root and helper bones, are kept as they are).
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (!limits.fixed(n)) {
                limits.clampStrict(copy, n);
            }
        }
        saved.put(POSE_PREFIX + w[1], still(POSE_PREFIX + w[1], copy));
        return ok("\"saved\":" + quote(POSE_PREFIX + w[1]) + ",");
    }

    static NpcMotion still(String name, NpcPose pose) {
        return new NpcMotion() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public double duration() {
                return 0;
            }

            @Override
            public void pose(double seconds, NpcPose out) {
                out.set(pose);
            }
        };
    }

    // The saved poses as JSON text, to keep them between openings: {"NAME": {"t": [...], "r": [...], "s": [...]}}.
    String savedJson() {
        StringBuilder out = new StringBuilder("{");
        NpcPose pose = new NpcPose(rig);
        for (Map.Entry<String, NpcMotion> e : saved.entrySet()) {
            pose.rest();
            e.getValue().pose(0, pose);
            out.append(out.length() > 1 ? "," : "").append(quote(e.getKey().substring(POSE_PREFIX.length()))).append(":{\"t\":")
                .append(numbers(pose.t)).append(",\"r\":").append(numbers(pose.r)).append(",\"s\":").append(numbers(pose.s)).append('}');
        }
        return out.append('}').toString();
    }

    @SuppressWarnings("unchecked")
    void loadSaved(String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map)) {
            return;
        }
        for (Map.Entry<String, Object> e : ((Map<String, Object>) parsed).entrySet()) {
            if (!(e.getValue() instanceof Map)) {
                continue;
            }
            Map<String, Object> one = (Map<String, Object>) e.getValue();
            NpcPose pose = new NpcPose(rig);
            if (fill(one.get("t"), pose.t) && fill(one.get("r"), pose.r) && fill(one.get("s"), pose.s)) {
                saved.put(POSE_PREFIX + e.getKey(), still(POSE_PREFIX + e.getKey(), pose));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean fill(Object value, float[] into) {
        if (!(value instanceof List) || ((List<Object>) value).size() != into.length) {
            return false;
        }
        List<Object> list = (List<Object>) value;
        for (int i = 0; i < into.length; i++) {
            if (!(list.get(i) instanceof Double)) {
                return false;
            }
            into[i] = ((Double) list.get(i)).floatValue();
        }
        return true;
    }

    // ---- lookups ----

    NpcMotion motion(String name) {
        if (name.startsWith(POSE_PREFIX)) {
            return saved.get(name);
        }
        for (NpcMotion motion : motions) {
            if (motion.name().equalsIgnoreCase(name)) {
                return motion;
            }
        }
        return null;
    }

    private String clipNames() {
        StringBuilder out = new StringBuilder();
        for (NpcMotion motion : motions) {
            out.append(out.length() == 0 ? "" : ", ").append(motion.name());
        }
        for (String name : saved.keySet()) {
            out.append(", ").append(name);
        }
        return out.toString();
    }

    // The toe group's bend per foot now (degrees up).
    double[] toeBend() {
        return free.toes.shown();
    }

    // A joint by its bone name, else by its VRM role name (leftUpperArm, ...), -1 for none.
    int joint(String name) {
        for (int n = 0; n < rig.names.length; n++) {
            if (rig.names[n].equalsIgnoreCase(name)) {
                return n;
            }
        }
        return NpcRoles.of(rig).node(name);
    }

    // What the free-pose layers use of the animator.
    private final class FreeHost implements NpcFreePose.Host {
        @Override
        public void remember() {
            NpcAnimator.this.remember();
        }

        @Override
        public NpcPose shown() {
            return shown;
        }

        @Override
        public int joint(String name) {
            return NpcAnimator.this.joint(name);
        }

        @Override
        public double[] euler(int node, double x, double y, double z) {
            return NpcAnimator.this.euler(node, x, y, z);
        }

        @Override
        public void holdPose(int node, double[] q, double weight) {
            if (!poses.containsKey(node)) {
                soften(shown, node);
            }
            hold(node, q);
            poses.get(node).strength = Math.max(0, Math.min(1, weight));
            poses.get(node).goal = poses.get(node).strength;
        }

        @Override
        public void dropPose(int node) {
            poses.remove(node);
        }

        @Override
        public void hands(String side, List<Object[]> blend) {
            sequenceHands(side, blend);
        }
    }

    // A sequence's hand poses for a side (built with the hand poses).
    private void sequenceHands(String side, List<Object[]> blend) {
        int s = "left".equalsIgnoreCase(side) ? 0 : "right".equalsIgnoreCase(side) ? 1 : -1;
        if (s >= 0) {
            hands.hold(s, blend);
        }
    }

    // npc hand left|right relaxed|fist|point|grip|open [WEIGHT] [FADE], or off [FADE] (or weight W, fade SEC).
    private Result hand(String[] w) {
        if (w.length < 3 || (!"left".equalsIgnoreCase(w[1]) && !"right".equalsIgnoreCase(w[1]))) {
            return error("say npc hand left|right " + String.join("|", NpcHandPoses.NAMES) + "|off [WEIGHT 0-1] [FADE SEC]");
        }
        int side = "left".equalsIgnoreCase(w[1]) ? 0 : 1;
        int pose = NpcHandPoses.index(w[2]);
        if (pose < 0 && !"off".equalsIgnoreCase(w[2])) {
            return error("no hand pose " + w[2] + " (" + String.join(", ", NpcHandPoses.NAMES) + ", off)");
        }
        if (!hands.has(side)) {
            return error("this figure's " + w[1] + " hand has no finger bones");
        }
        int at = 3;
        double weight = 1;
        if (pose >= 0 && w.length > at && !isWord(w[at])) {
            weight = parse(w[at++], "weight");
        }
        weight = number(w, "weight", weight);
        double fade = number(w, "fade", w.length > at && !isWord(w[at]) ? parse(w[at], "fade") : DEFAULT_FADE);
        if (weight < 0 || weight > 1) {
            return error("weight must be 0 to 1");
        }
        if (fade > NpcHandPoses.MAX_FADE_S) {
            return error("fade must be 0 to " + (int) NpcHandPoses.MAX_FADE_S);
        }
        remember();
        hands.set(side, pose, weight, fade);
        return ok("");
    }

    private static boolean isWord(String text) {
        return !text.isEmpty() && Character.isLetter(text.charAt(0));
    }

    int morph(String name) {
        return morphNames.find(name);
    }

    private String morphNames() {
        StringBuilder out = new StringBuilder();
        for (int m = 0; m < rig.morphs.size(); m++) {
            if (rig.morphLead[m] == m) {
                out.append(out.length() == 0 ? "" : ", ").append(rig.morphs.get(m).name);
            }
        }
        return out.length() == 0 ? "(none in this file)" : out.toString();
    }

    private static boolean has(String[] w, String word) {
        for (int i = 2; i < w.length; i++) {
            if (w[i].equalsIgnoreCase(word)) {
                return true;
            }
        }
        return false;
    }

    // The number after a keyword (fade 0.5), else the fallback.
    private static double number(String[] w, String key, double fallback) {
        for (int i = 1; i + 1 < w.length; i++) {
            if (w[i].equalsIgnoreCase(key)) {
                double value = parse(w[i + 1], key);
                if (value < 0 || value > 60) {
                    throw new IllegalArgumentException(key + " must be 0 to 60");
                }
                return value;
            }
        }
        return fallback;
    }

    private static double parse(String text, String what) {
        try {
            double value = Double.parseDouble(text);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(what + " must be a number, not " + text);
        }
    }

    private Result ok(String extra) {
        return new Result(true, null, extra + stateJson());
    }

    private Result error(String why) {
        return new Result(false, why, stateJson());
    }

    // ---- JSON ----

    String stateJson() {
        StringBuilder out = new StringBuilder();
        out.append("\"playing\":").append(quote(player.playing())).append(",\"time\":").append(round(player.time()))
            .append(",\"loop\":").append(player.looping()).append(",\"speed\":").append(round(player.speed()))
            .append(",\"fading\":").append(player.fadeWeight() < 1).append(",\"paused\":").append(player.paused())
            .append(",\"blend\":").append(player.blended() == null ? "null" : "{\"clip\":" + quote(player.blended()) + ",\"weight\":" + round(player.blendWeight()) + "}");
        out.append(",\"expressions\":{");
        boolean first = true;
        for (Map.Entry<Integer, Layer> e : expressions.entrySet()) {
            if (!e.getValue().leaving) {
                out.append(first ? "" : ",").append(quote(rig.morphs.get(e.getKey()).name)).append(':').append(round(e.getValue().target[0]));
                first = false;
            }
        }
        out.append("},\"poses\":{");
        first = true;
        for (Map.Entry<Integer, Layer> e : poses.entrySet()) {
            if (!e.getValue().leaving) {
                out.append(first ? "" : ",").append(quote(rig.names[e.getKey()])).append(':').append(numbers(e.getValue().target));
                first = false;
            }
        }
        out.append("},\"locks\":[");
        first = true;
        for (int node : locks.keySet()) {
            out.append(first ? "" : ",").append(quote(rig.names[node]));
            first = false;
        }
        out.append("],\"grabbed\":[");
        first = true;
        for (Grab grab : grabs.values()) {
            out.append(first ? "" : ",").append(quote(rig.names[grab.node]));
            first = false;
        }
        out.append("],\"look_at\":");
        if (look == null || look.leaving) {
            out.append("null");
        } else if (lookCamera) {
            out.append("\"camera\"");
        } else {
            out.append(numbers(figurePoint(look.target)));
        }
        out.append(",\"reach\":{");
        first = true;
        for (int side = 0; side < 2; side++) {
            if (reach[side] != null && !reach[side].leaving) {
                out.append(first ? "" : ",").append(side == 0 ? "\"left\":" : "\"right\":").append("{\"target\":")
                    .append(numbers(figurePoint(reach[side].target))).append(",\"reached\":").append(reached[side]).append('}');
                first = false;
            }
        }
        out.append("},\"can_undo\":").append(!undo.isEmpty()).append(",\"can_redo\":").append(!redo.isEmpty())
            .append(",\"saved_poses\":[");
        first = true;
        for (String name : saved.keySet()) {
            out.append(first ? "" : ",").append(quote(name));
            first = false;
        }
        out.append("],\"hands\":").append(hands.json()).append(',').append(free.json()).append(",\"limits_rows\":").append(limits.rows).append(",\"correctives\":").append(correctives == null ? 0 : correctives.count())
            .append(",\"fps\":").append(quote(fps)).append(",\"blink\":").append(blinkOn).append(",\"blink_morphs\":").append(blinkMorphs.length);
        return out.toString();
    }

    String clipsJson() {
        StringBuilder out = new StringBuilder("[");
        for (NpcMotion motion : motions) {
            out.append(out.length() > 1 ? "," : "").append("{\"name\":").append(quote(motion.name())).append(",\"seconds\":").append(round(motion.duration())).append('}');
        }
        for (String name : saved.keySet()) {
            out.append(out.length() > 1 ? "," : "").append("{\"name\":").append(quote(name)).append(",\"seconds\":0}");
        }
        return out.append(']').toString();
    }

    String expressionsJson() {
        StringBuilder out = new StringBuilder("[");
        for (int m = 0; m < rig.morphs.size(); m++) {
            if (rig.morphLead[m] != m) {
                continue;
            }
            out.append(out.length() == 1 ? "" : ",").append("{\"name\":").append(quote(rig.morphs.get(m).name)).append(",\"weight\":").append(round(shown.weights[m]))
                .append(",\"driven\":").append(correctives != null && correctives.drives(m)).append('}');
        }
        return out.append(']').toString();
    }

    String jointsJson(String filter) {
        StringBuilder out = new StringBuilder("[");
        String f = filter.toLowerCase(Locale.ROOT);
        for (int n = 0; n < rig.names.length; n++) {
            if (!f.isEmpty() && !rig.names[n].toLowerCase(Locale.ROOT).contains(f)) {
                continue;
            }
            out.append(out.length() > 1 ? "," : "").append("{\"name\":").append(quote(rig.names[n])).append(",\"parent\":")
                .append(rig.parents[n] < 0 ? "null" : quote(rig.names[rig.parents[n]])).append(",\"limited\":").append(limits.limits(n))
                .append(",\"locked\":").append(locked[n]).append('}');
        }
        return out.append(']').toString();
    }

    NpcPose shown() {
        return shown;
    }

    static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20) {
                out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private static String round(double value) {
        return String.format(Locale.ROOT, "%.3f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String numbers(double[] values) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            out.append(i == 0 ? "" : ",").append(round(values[i]));
        }
        return out.append(']').toString();
    }

    private static String numbers(float[] values) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            out.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "%.5f", values[i]));
        }
        return out.append(']').toString();
    }
}
