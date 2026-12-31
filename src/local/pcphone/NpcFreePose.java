package local.pcphone;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// The free-pose layers of an NPC (user, 2026-12-31) and their npc verbs, for the animator (NpcAnimator), which owns the
// other layers and the order of a frame:
//   npc root lower H | shift X Z | tilt FORWARD [SIDE] | turn DEG | off  [fade SEC]   the whole body (NpcRootControl);
//   npc foot left|right plant | lift [X Y Z] [fade SEC]                           foot locking (NpcContacts);
//   npc contact PART X Y Z | PART off | clear [fade SEC]                          full-body IK with contacts;
//   npc floor on|off                                                              the floor as a limit (NpcFloor);
//   npc sequence BASE64 [speed S] | stop                                          a pose timeline (NpcSequence);
// and the toe group, bent at the ball of the foot while the body is posed on the floor (NpcToeGroup).
// The root's first move plants the feet that have no contact, so they stay put while the body moves; a drag of a foot
// lifts it. A sequence's samples go through the same layers. Positions in the figure frame. One job: these layers'
// state, verbs and frame steps. Plain Java.
final class NpcFreePose {

    // What the free-pose layers need from the animator.
    interface Host {
        void remember();

        NpcPose shown();

        int joint(String name);

        // The rest rotation turned by x, y, z degrees about the parent's axes (as npc pose).
        double[] euler(int node, double x, double y, double z);

        // A joint pose of the sequence at a weight (0 to 1), at once.
        void holdPose(int node, double[] q, double weight);

        void dropPose(int node);

        // A side's hand poses with weights (part of a sequence), at once.
        void hands(String side, List<Object[]> blend);
    }

    static final String USAGE = "root lower H|shift X Z|tilt F [S]|turn DEG|off [fade SEC], foot left|right plant|lift [X Y Z], "
        + "contact PART X Y Z|PART off|clear [fade SEC] (parts: left-hand, right-hand, left-foot, right-foot, left-knee, right-knee), floor on|off, "
        + "sequence BASE64 [speed S]|stop";

    final NpcRootControl root = new NpcRootControl();
    final NpcContacts contacts;
    final NpcFloor floor = new NpcFloor();
    final NpcToeGroup toes;
    private final GlbRig rig;
    private final NpcRoles roles;
    private final Host host;
    private NpcFigureAxes axes = new NpcFigureAxes(GlbReader.identity());
    private NpcBody body;
    private double[] ends = new double[0];
    private NpcSequence sequence;
    private double sequenceTime;
    private double sequenceSpeed = 1;
    private final Set<Integer> sequenceJoints = new HashSet<>();
    private final Set<String> sequenceSides = new HashSet<>();
    // The hips handle in Pose mode: the finger, where it took hold (figure frame) and the root's offsets then.
    private int dragFinger = -1;
    private double[] dragStart;
    private double[] dragRoot;

    NpcFreePose(GlbRig rig, Host host) {
        this.rig = rig;
        this.roles = NpcRoles.of(rig);
        this.host = host;
        this.contacts = new NpcContacts(rig);
        this.toes = new NpcToeGroup(rig);
        toes.rest(axes);
        contacts.lifts(null, axes);
        floor.rest(rig, null, axes, contacts.jointsForFloor());
    }

    void axes(NpcFigureAxes axes) {
        this.axes = axes;
        contacts.lifts(body, axes);
        floor.rest(rig, body, axes, contacts.jointsForFloor());
        toes.rest(axes);
    }

    NpcFigureAxes axes() {
        return axes;
    }

    void body(NpcBody body) {
        this.body = body;
        this.ends = body == null ? new double[0] : new double[body.capsules.size() * 6];
        contacts.lifts(body, axes);
        floor.rest(rig, body, axes, contacts.jointsForFloor());
    }

    int hips() {
        return roles.hips;
    }

    // The root, contacts or a sequence act now (then the floor holds too).
    boolean acting() {
        return root.active() || contacts.any() || sequence != null || dragFinger >= 0;
    }

    boolean moving() {
        return root.fading() || contacts.busy() || sequence != null || toes.moving();
    }

    // ---- the frame ----

    void step(double dt) {
        if (sequence != null) {
            sequenceTime += dt * sequenceSpeed;
            playSequence(sequence.sample(sequenceTime));
            if (!sequence.loop && sequenceTime >= sequence.duration()) {
                sequence = null;
            }
        }
        root.advance(dt);
        contacts.advance(dt);
        toes.advance(dt);
    }

    // Before the joint layers: the root's offsets.
    void beforeLayers(NpcPose pose) {
        root.apply(pose, roles.hips, axes);
    }

    // After the limbs' own layers: contacts and planted feet solved with the floor.
    void afterLayers(NpcPose pose, NpcLimits limits, boolean[] locked) {
        boolean floorNow = acting();
        if (contacts.busy() || floorNow) {
            contacts.solve(pose, limits, locked, floor, body, ends, axes, floorNow);
        }
        toes.apply(pose, limits, locked, axes, floorNow && floor.on);
    }

    void mark(boolean[] movable, boolean[] active) {
        contacts.mark(movable, active);
    }

    // ---- the hips handle and drags ----

    // A finger takes the hips: the root follows it (the feet stay planted). One undo step.
    void grabHips(int finger, double[] targetGlb) {
        host.remember();
        plantFeet();
        dragFinger = finger;
        dragStart = axes.figure(targetGlb);
        dragRoot = root.target();
    }

    boolean dragsHips(int finger) {
        return finger == dragFinger;
    }

    void dragHips(double[] targetGlb) {
        double[] now = axes.figure(targetGlb);
        double[] values = dragRoot.clone();
        values[NpcRootControl.SHIFT_X] += now[0] - dragStart[0];
        values[NpcRootControl.LOWER] -= now[1] - dragStart[1];
        values[NpcRootControl.SHIFT_Z] += now[2] - dragStart[2];
        root.jump(values);
    }

    void releaseHips() {
        dragFinger = -1;
    }

    // A drag takes a part: a contact or plant on it lets go.
    void grabbed(int node) {
        int part = contacts.partOf(node);
        if (part >= 0 && contacts.has(part)) {
            contacts.release(part, 0);
        }
    }

    // A drag's target, kept above the floor while the free-pose layers act.
    double[] aboveFloor(double[] target) {
        return acting() ? floor.raise(target, 0, axes) : target;
    }

    private void plantFeet() {
        for (String foot : new String[] {"left-foot", "right-foot"}) {
            int part = contacts.part(foot);
            if (part >= 0 && !contacts.has(part)) {
                contacts.plant(part, host.shown());
            }
        }
    }

    // ---- verbs ----

    // One verb's words (without "npc"); null when done, else the error. Throws IllegalArgumentException for bad numbers.
    String run(String[] w, double fade) {
        switch (w[0].toLowerCase(Locale.ROOT)) {
            case "root":
                return root(w, fade);
            case "foot":
                return foot(w, fade);
            case "contact":
                return contact(w, fade);
            case "floor":
                if (w.length < 2 || (!"on".equals(w[1]) && !"off".equals(w[1]))) {
                    return "say npc floor on or npc floor off";
                }
                floor.on = "on".equals(w[1]);
                return null;
            case "sequence":
                return sequence(w);
            default:
                return "unknown verb " + w[0];
        }
    }

    static boolean handles(String verb) {
        return verb.equals("root") || verb.equals("foot") || verb.equals("contact") || verb.equals("floor") || verb.equals("sequence");
    }

    private String root(String[] w, double fade) {
        if (w.length < 2) {
            return "say npc root lower H, shift X Z, tilt FORWARD [SIDE], turn DEG (figure frame, 1 = its height; degrees) or off";
        }
        String what = w[1].toLowerCase(Locale.ROOT);
        if (what.equals("off")) {
            host.remember();
            root.setAll(new double[NpcRootControl.COUNT], fade);
            return null;
        }
        host.remember();
        if (!root.active()) {
            plantFeet();
        }
        switch (what) {
            case "lower":
                need(w, 3, "npc root lower H (a share of its height, 0 standing)");
                root.set(NpcRootControl.LOWER, number(w[2]), fade);
                return null;
            case "shift":
                need(w, 4, "npc root shift X Z (its left and its front, shares of its height)");
                root.set(NpcRootControl.SHIFT_X, number(w[2]), fade);
                root.set(NpcRootControl.SHIFT_Z, number(w[3]), fade);
                return null;
            case "tilt":
                need(w, 3, "npc root tilt FORWARD [SIDE] (degrees; side: to its left)");
                root.set(NpcRootControl.TILT_FORWARD, number(w[2]), fade);
                if (w.length > 3 && !w[3].equalsIgnoreCase("fade")) {
                    root.set(NpcRootControl.TILT_SIDE, number(w[3]), fade);
                }
                return null;
            case "turn":
                need(w, 3, "npc root turn DEG (to its left)");
                root.set(NpcRootControl.TURN, number(w[2]), fade);
                return null;
            default:
                return "say npc root lower H, shift X Z, tilt FORWARD [SIDE], turn DEG or off";
        }
    }

    private String foot(String[] w, double fade) {
        if (w.length < 3 || (!"left".equals(w[1]) && !"right".equals(w[1]))) {
            return "say npc foot left|right plant, or npc foot left|right lift [X Y Z]";
        }
        int part = contacts.part(w[1] + "-foot");
        if (part < 0) {
            return "this figure has no " + w[1] + " leg (upper leg, lower leg, foot)";
        }
        host.remember();
        if ("plant".equals(w[2])) {
            contacts.plant(part, host.shown());
            return null;
        }
        if (!"lift".equals(w[2])) {
            return "say npc foot " + w[1] + " plant or lift [X Y Z]";
        }
        if (w.length >= 6 && !w[3].equalsIgnoreCase("fade")) {
            contacts.pin(part, axes.glb(new double[] {number(w[3]), number(w[4]), number(w[5])}), floor, axes, fade);
        } else {
            contacts.release(part, fade);
        }
        return null;
    }

    private String contact(String[] w, double fade) {
        if (w.length < 2) {
            return "say npc contact PART X Y Z, npc contact PART off or npc contact clear (parts: " + String.join(", ", NpcContacts.PARTS) + ")";
        }
        if ("clear".equals(w[1])) {
            host.remember();
            contacts.clear(fade);
            return null;
        }
        int part = contacts.part(w[1]);
        if (part < 0) {
            return "no part " + w[1] + " (parts: " + String.join(", ", NpcContacts.PARTS) + ")";
        }
        if (w.length >= 3 && "off".equals(w[2])) {
            host.remember();
            contacts.release(part, fade);
            return null;
        }
        need(w, 5, "npc contact " + w[1] + " X Y Z (figure frame: +x its left, +y up, +z its front, 1 = its height)");
        host.remember();
        contacts.pin(part, axes.glb(new double[] {number(w[2]), number(w[3]), number(w[4])}), floor, axes, fade);
        return null;
    }

    private String sequence(String[] w) {
        if (w.length < 2) {
            return "say npc sequence BASE64 [speed S] (a timeline as JSON, base64) or npc sequence stop";
        }
        if ("stop".equals(w[1])) {
            sequence = null;
            return null;
        }
        NpcSequence parsed;
        try {
            parsed = NpcSequence.parse(new String(java.util.Base64.getDecoder().decode(w[1]), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return "sequence: " + e.getMessage();
        }
        for (NpcSequence.Key key : parsed.keys) {
            for (String joint : key.poses.keySet()) {
                if (host.joint(joint) < 0) {
                    return "sequence: no joint " + joint + " (bone or VRM role names; npc joints lists them)";
                }
            }
            for (String part : key.contacts.keySet()) {
                if (contacts.part(part) < 0) {
                    return "sequence: no part " + part;
                }
            }
        }
        double speed = 1;
        for (int i = 2; i + 1 < w.length; i++) {
            if (w[i].equalsIgnoreCase("speed")) {
                speed = number(w[i + 1]);
            }
        }
        if (!(speed > 0) || speed > 10) {
            return "speed must be above 0 and at most 10";
        }
        host.remember();
        sequence = parsed;
        sequenceTime = 0;
        sequenceSpeed = speed;
        return null;
    }

    // One sample of the timeline into the layers.
    private void playSequence(NpcSequence.Frame f) {
        root.jump(f.root);
        Set<Integer> now = new HashSet<>();
        for (Map.Entry<String, double[][]> e : f.poses.entrySet()) {
            int node = host.joint(e.getKey());
            double[] a = e.getValue()[0];
            double[] b = e.getValue()[1];
            double s = e.getValue()[2][0];
            double[] qa = a == null ? null : host.euler(node, a[0], a[1], a[2]);
            double[] qb = b == null ? null : host.euler(node, b[0], b[1], b[2]);
            double[] q;
            double weight;
            if (qa != null && qb != null) {
                float[] fa = {(float) qa[0], (float) qa[1], (float) qa[2], (float) qa[3]};
                NpcPose.slerp(fa, 0, new float[] {(float) qb[0], (float) qb[1], (float) qb[2], (float) qb[3]}, 0, (float) s, fa, 0);
                q = new double[] {fa[0], fa[1], fa[2], fa[3]};
                weight = 1;
            } else {
                q = qa != null ? qa : qb;
                weight = qa != null ? 1 - s : s;
            }
            host.holdPose(node, q, weight);
            now.add(node);
        }
        for (int node : sequenceJoints) {
            if (!now.contains(node)) {
                host.dropPose(node);
            }
        }
        sequenceJoints.clear();
        sequenceJoints.addAll(now);
        for (String part : f.plants) {
            int p = contacts.part(part);
            if (p >= 0 && !contacts.planted(p)) {
                contacts.plant(p, host.shown());
            }
        }
        for (Map.Entry<String, double[]> e : f.contacts.entrySet()) {
            int p = contacts.part(e.getKey());
            double[] c = e.getValue();
            contacts.hold(p, axes.glb(new double[] {c[0], c[1], c[2]}), c[3], floor, axes);
        }
        for (String side : sequenceSides) {
            if (!f.hands.containsKey(side)) {
                host.hands(side, java.util.Collections.<Object[]>emptyList());
            }
        }
        sequenceSides.clear();
        for (Map.Entry<String, List<Object[]>> e : f.hands.entrySet()) {
            host.hands(e.getKey(), e.getValue());
            sequenceSides.add(e.getKey());
        }
    }

    // ---- undo, reset, state ----

    static final class Saved {
        final double[] root;
        final Map<Integer, double[][]> contacts;

        Saved(double[] root, Map<Integer, double[][]> contacts) {
            this.root = root;
            this.contacts = contacts;
        }
    }

    Saved save() {
        return new Saved(root.target(), contacts.save());
    }

    void restore(Saved saved) {
        sequence = null;
        dragFinger = -1;
        root.jump(saved.root);
        contacts.restore(saved.contacts);
    }

    // Reset: the root back, contacts and plants let go, a sequence stopped.
    void clear(double fade) {
        sequence = null;
        dragFinger = -1;
        root.setAll(new double[NpcRootControl.COUNT], fade);
        contacts.clear(fade);
    }

    String json() {
        return "\"root\":" + root.json() + ",\"contacts\":" + contacts.json(axes) + ",\"floor\":" + floor.on + ",\"sequence\":"
            + (sequence == null ? "null" : String.format(Locale.ROOT, "{\"time\":%.2f,\"seconds\":%.2f,\"loop\":%s}", sequenceTime, sequence.duration(), sequence.loop));
    }

    private static void need(String[] w, int count, String usage) {
        if (w.length < count) {
            throw new IllegalArgumentException("say " + usage);
        }
    }

    private static double number(String text) {
        try {
            double v = Double.parseDouble(text);
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                throw new NumberFormatException();
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a number: " + text);
        }
    }
}
