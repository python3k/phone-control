package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

// Body self-collision (NpcBody, NpcBodyFit, NpcCollisions), the shoulder's cross-body rule and the hip couplings
// (NpcCouplings) on a real figure: the impossible poses the attack test found (arm through the ribs, hand inside the belly, leg
// through leg, arm through head or arm) now keep the overlap within about the tolerance; normal poses stay as they were
// (clips untouched, hands on hips, arms crossed in front); a pose in contact from a clip does not snap; locks hold; the
// knee follows the hip and the knees come to the chest; the cost per frame. Skipped without the figure's files.
public final class NpcCollisionCheck {

    private static final Path CLIPS = NpcTestFigure.file("latest");
    // Within the tolerance, plus a millimetre for the last turn's rounding.
    private static final double KEPT = NpcCollisions.TOLERANCE + 0.001;

    private static int checks;
    private static int failures;
    private static GlbRig rig;
    private static NpcLimits limits;
    private static NpcBody body;
    private static float[] figureToGlb;
    private static List<NpcMotion> clips = new ArrayList<>();

    public static void main(String[] args) throws IOException {
        geometry();
        if (!Files.exists(CLIPS)) {
            System.out.println("skipped figure: no model or joint table");
        } else {
            byte[] bytes = Files.readAllBytes(CLIPS);
            GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb;
            rig = model.rig;
            // The limits the app itself gives this figure (the old joint table was made for an earlier skeleton).
            limits = NpcProfile.limits(rig, null);
            System.out.println("limit rows " + ((java.util.List<?>) NpcGenericProfile.table(rig, NpcRoles.of(rig)).get("rows")).size());
            long started = System.nanoTime();
            body = NpcBodyFit.fit(rig, model.mesh);
            System.out.println(String.format(Locale.ROOT, "figure body: %d capsules, %d pairs, fitted in %.0f ms", body.capsules.size(), body.pairs.size(),
                (System.nanoTime() - started) / 1e6));
            figureToGlb = NpcTestFigure.frame(model);
            clips.addAll(rig.clips);
            fit();
            crossBody();
            repros();
            normal();
            noSnap();
            locks();
            knees();
            cost();
            keepsPose();
            armGivesWay();
        limbAlone();
            shoulders();
            airTouches();
            armsFold();
            armsAcross();
            heldJoint();
            standsStill();
        }
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // ---- geometry without a model ----

    private static void geometry() {
        double[] st = new double[2];
        double d = NpcBody.closest(0, 0, 0, 1, 0, 0, 0.5, 1, -1, 0.5, 1, 1, st);
        expect("segments: crossing a unit above", "1.000 0.50 0.50", String.format(Locale.ROOT, "%.3f %.2f %.2f", d, st[0], st[1]));
        d = NpcBody.closest(0, 0, 0, 1, 0, 0, 2, 0.5, 0, 3, 0.5, 0, st);
        expect("segments: end to end", "1.118 1.00 0.00", String.format(Locale.ROOT, "%.3f %.2f %.2f", d, st[0], st[1]));
        NpcBody.Capsule a = new NpcBody.Capsule(NpcBody.UPPER_ARM, 0, 0, new double[3], 0, new double[3], 0.1);
        NpcBody.Capsule b = new NpcBody.Capsule(NpcBody.FOREARM, 0, 0, new double[3], 0, new double[3], 0.1);
        NpcBody.Capsule c = new NpcBody.Capsule(NpcBody.CHEST, -1, 0, new double[3], 0, new double[3], 0.1);
        NpcBody.Capsule p = new NpcBody.Capsule(NpcBody.PELVIS, -1, 0, new double[3], 0, new double[3], 0.1);
        NpcBody.Capsule t = new NpcBody.Capsule(NpcBody.THIGH, 1, 0, new double[3], 0, new double[3], 0.1);
        expect("pairs: upper arm and forearm are neighbours", true, NpcBody.neighbours(a, b));
        expect("pairs: the upper arm meets the chest (the girdle lies between)", false, NpcBody.neighbours(a, c));
        expect("pairs: the trunk's parts among themselves are neighbours", true, NpcBody.neighbours(c, p));
        expect("pairs: the thigh hangs from the pelvis", true, NpcBody.neighbours(t, p));
        expect("pairs: the forearm meets the chest", false, NpcBody.neighbours(b, c));
        // A two-bone body: point (0, 0.5, 0) pushed out of a capsule of radius 0.1 round the y axis.
        NpcBody.Capsule axis = new NpcBody.Capsule(NpcBody.CHEST, -1, 0, new double[] {0, 0, 0}, 0, new double[] {0, 1, 0}, 0.1);
        expect("roles: a two-bone rig is no humanoid", false, NpcRoles.of(tiny()).humanoid());
        expect("no body: empty", true, NpcBody.none().empty());
        expect("capsule names", "chest upper arm.L", axis.name() + " " + a.name());
    }

    private static GlbRig tiny() {
        float[] t = new float[6];
        float[] r = {0, 0, 0, 1, 0, 0, 0, 1};
        float[] s = {1, 1, 1, 1, 1, 1};
        return new GlbRig(new String[] {"root", "head"}, new int[] {-1, 0}, t, r, s, new float[2][], new int[] {0, 1}, new float[32], null, 2,
            new short[4], new float[] {1, 0, 0, 0}, null, new ArrayList<GlbRig.Morph>(), new float[0], new int[] {-1, -1}, new int[2],
            new ArrayList<GlbClip>());
    }

    // ---- A real figure ----

    private static NpcAnimator animator(boolean withBody, boolean withClips) {
        List<NpcMotion> motions = new ArrayList<>();
        motions.add(NpcMotion.REST);
        if (withClips) {
            motions.addAll(clips);
        }
        NpcAnimator a = new NpcAnimator(rig, motions);
        a.limits(limits);
        if (withBody) {
            a.body(body);
        }
        a.view(figureToGlb, new double[] {0, 0, 1});
        a.random(new Random(1));
        a.step(0.016);
        return a;
    }

    private static void steps(NpcAnimator a, int frames) {
        for (int i = 0; i < frames; i++) {
            a.step(1 / 30.0);
        }
    }

    // The deepest overlap of any body pair in the pose (metres; negative: a gap), and its pair's names.
    // Metres of a person 1.7 m tall, as this figure's own length.
    private static double size(double metres) {
        return metres * figureToGlb[5] / 1.7;
    }

    private static double deepest(NpcPose pose, String[] name) {
        NpcCollisions probe = new NpcCollisions(rig, body, limits);
        int[] which = new int[1];
        double d = probe.deepest(pose, which);
        if (name != null) {
            NpcBody.Pair p = body.pairs.get(which[0]);
            name[0] = body.capsules.get(p.a).name() + " x " + body.capsules.get(p.b).name();
        }
        return d;
    }

    // How far any pair is beyond what it may overlap (soft parts more than hard ones).
    private static double tooDeep(NpcPose pose) {
        return new NpcCollisions(rig, body, limits).excess(pose);
    }

    // A knee dragged up pushes a held arm in its way aside, smoothly, and the arm stays there; a locked arm stops the leg.
    private static void armGivesWay() {
        for (String side : new String[] {"L", "R"}) {
            double clear = kneeUp(side, false, false)[0];
            double[] free = kneeUp(side, true, false);
            System.out.println(String.format(Locale.ROOT, "arm gives way %s: thigh %.0f deg, without the arm there %.0f", side, free[0], clear));
            expect("arm gives way " + side + ": the thigh goes as high as without the arm there (6 degrees)", true, free[0] > clear - 6);
            expect("arm gives way " + side + ": no jump (under 6 cm a frame)", true, free[1] < 0.06);
            expect("arm gives way " + side + ": the knee stays up after letting go (2 cm)", true, free[2] < 0.02);
            double[] held = kneeUp(side, true, true);
            expect("locked arm " + side + ": the leg stops earlier", true, held[0] < free[0] - 5);
            expect("locked arm " + side + ": and stays there after letting go (2 cm)", true, held[2] < 0.02);
        }
    }

    // {the thigh's raise in degrees, the wrist's largest step in a frame, the knee's sag after letting go}
    private static double[] kneeUp(String side, boolean armThere, boolean lock) {
        NpcAnimator a = animator(true, false);
        String wrist = "wrist." + side;
        String knee = "lowerleg01." + side;
        double[] hip = at(a.shown(), "upperleg01." + side);
        double[] w = at(a.shown(), wrist);
        double[] goal = {hip[0] + (side.equals("L") ? 0.02 : -0.02), hip[1] - 0.1, hip[2] + 0.14};
        if (armThere) {
            pull(a, wrist, NpcIk.minus(goal, w), 30, wrist);
        }
        steps(a, 20);
        for (int n = rig.node(wrist); lock && rig.names[n].endsWith("." + side); n = rig.parents[n]) {
            a.run("lock " + rig.names[n]);
        }
        double jump = pull(a, knee, new double[] {0, 0.365, 0}, 45, wrist);
        double[] up = at(a.shown(), knee);
        steps(a, 30);
        double[] thigh = NpcIk.minus(at(a.shown(), knee), at(a.shown(), "upperleg01." + side));
        return new double[] {Math.toDegrees(Math.acos(-thigh[1] / NpcIk.length(thigh))), jump, NpcIk.length(NpcIk.minus(at(a.shown(), knee), up))};
    }

    private static double pull(NpcAnimator a, String node, double[] by, int frames, String watched) {
        double[] from = at(a.shown(), node);
        double jump = 0;
        a.grab(0, rig.node(node), from);
        for (int f = 1; f <= frames; f++) {
            double[] was = at(a.shown(), watched);
            a.drag(0, new double[] {from[0] + by[0] * f / frames, from[1] + by[1] * f / frames, from[2] + by[2] * f / frames});
            a.step(1 / 30.0);
            jump = Math.max(jump, NpcIk.length(NpcIk.minus(at(a.shown(), watched), was)));
        }
        steps(a, 5);
        a.release(0);
        return jump;
    }

    // A page closed under the viewer: the pose moves to the same model's next animator, and one Undo takes it back.
    private static void keepsPose() {
        NpcAnimator first = animator(true, false);
        expect("kept pose: nothing when nothing was changed", null, first.keptPose());
        double[] rest = at(first.shown(), "lowerleg01.L");
        first.grab(0, rig.node("lowerleg01.L"), rest);
        for (int f = 1; f <= 30; f++) {
            first.drag(0, new double[] {rest[0], rest[1] + 0.2 * f / 30, rest[2]});
            first.step(1 / 30.0);
        }
        first.release(0);
        steps(first, 30);
        double[] posed = at(first.shown(), "lowerleg01.L");
        expect("kept pose: the knee was moved", true, NpcIk.length(NpcIk.minus(posed, rest)) > 0.1);
        NpcAnimator next = new NpcAnimator(rig, java.util.Collections.singletonList(NpcMotion.REST));
        next.limits(limits);
        next.body(body);
        next.view(figureToGlb, new double[] {0, 0, 1});
        next.resumePose(first.keptPose());
        steps(next, 40);
        expect("kept pose: the knee is back within 5 mm", true, NpcIk.length(NpcIk.minus(at(next.shown(), "lowerleg01.L"), posed)) < 0.005);
    }

    private static double[] at(NpcPose pose, String node) {
        return NpcIk.position(rig.worlds(pose, new float[rig.nodeCount() * 16]), rig.node(node));
    }

    private static void fit() {
        expect("fit: the figure is a humanoid", true, NpcRoles.of(rig).humanoid());
        boolean[] roles = new boolean[NpcBody.ROLE_NAMES.length];
        boolean sized = true;
        for (NpcBody.Capsule c : body.capsules) {
            roles[c.role] = true;
            sized &= c.radius > 0.005 && c.radius < 0.15;
        }
        boolean all = true;
        for (boolean r : roles) {
            all &= r;
        }
        expect("fit: a capsule for every role", true, all);
        expect("fit: radii between 0.5 and 15 cm (a foot is thin)", true, sized);
        expect("fit: tens to a few hundred pairs", true, body.pairs.size() >= 40 && body.pairs.size() <= 400);
        String[] name = new String[1];
        double rest = deepest(new NpcPose(rig), name);
        System.out.println(String.format(Locale.ROOT, "rest pose: deepest pair %s %.1f cm", name[0], rest * 100));
        expect("fit: the rest pose lies within the tolerance", true, rest <= NpcCollisions.TOLERANCE);
        // The capsules lie inside the skin: the forearm thinner than the thigh, the chest the thickest.
        double forearm = 0;
        double thigh = 0;
        double chest = 0;
        for (NpcBody.Capsule c : body.capsules) {
            forearm = c.role == NpcBody.FOREARM ? c.radius : forearm;
            thigh = c.role == NpcBody.THIGH ? c.radius : thigh;
        }
        // The chest may be two capsules side by side: as wide as they are together.
        float[] atRest = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        double[] placed = new double[body.capsules.size() * 6];
        body.place(atRest, placed);
        for (int i = 0; i < body.capsules.size(); i++) {
            for (int k = 0; k < body.capsules.size(); k++) {
                if (body.capsules.get(i).role == NpcBody.CHEST && body.capsules.get(k).role == NpcBody.CHEST) {
                    double apart = NpcIk.length(new double[] {placed[i * 6] - placed[k * 6], placed[i * 6 + 1] - placed[k * 6 + 1], placed[i * 6 + 2] - placed[k * 6 + 2]});
                    chest = Math.max(chest, (apart + body.capsules.get(i).radius + body.capsules.get(k).radius) / 2);
                }
            }
        }
        expect("fit: forearm < thigh < chest", true, forearm < thigh && thigh < chest);
    }

    private static void crossBody() {
        int arm = rig.node("upperarm01.L");
        NpcPose pose = new NpcPose(rig);
        double[] rest = limits.crossBody(pose, arm);
        expect("cross-body: at rest the arm hangs outwards (A pose)", true, rest[1] < -20);
        // Swung straight in (about the figure's front axis) far past the trunk line: back to the line.
        pose.turnInWorld(arm, new double[] {0, 0, 1}, Math.toRadians(-80));
        limits.clamp(pose, arm);
        double[] in = limits.crossBody(pose, arm);
        expect("cross-body: hanging down, not past the trunk line", true, in[1] <= 0.5);
        expect("cross-body: share 0 hanging, 1 flexed 45 or more, half between", "0.00 0.50 1.00 1.00",
            String.format(Locale.ROOT, "%.2f %.2f %.2f %.2f", limits.crossShare(10), limits.crossShare(35), limits.crossShare(60), limits.crossShare(-60)));
    }

    private static void repro(String what, String commands, String grabNode, double[] dragTo) {
        NpcAnimator before = animator(false, false);
        NpcAnimator after = animator(true, false);
        for (NpcAnimator a : new NpcAnimator[] {before, after}) {
            for (String c : commands.split(";")) {
                if (!c.trim().isEmpty()) {
                    a.run(c.trim());
                }
            }
            if (grabNode != null) {
                drag(a, grabNode, dragTo, 20);
            }
            steps(a, 20);
        }
        String[] name = new String[1];
        double was = deepest(before.shown(), null);
        double now = deepest(after.shown(), name);
        System.out.println(String.format(Locale.ROOT, "%s: deepest %.1f cm without the body, %.1f cm with it (%s)", what, was * 100, now * 100, name[0]));
        expect(what + ": kept within the tolerance", true, tooDeep(after.shown()) <= 0.001);
    }

    // Grabs the node where it is and drags it to target (glTF) over frames, then lets go.
    private static void drag(NpcAnimator a, String node, double[] target, int frames) {
        int n = rig.node(node);
        double[] from = at(a.shown(), node);
        a.grab(0, n, from);
        for (int k = 1; k <= frames; k++) {
            double t = k / (double) frames;
            a.drag(0, new double[] {from[0] + (target[0] - from[0]) * t, from[1] + (target[1] - from[1]) * t, from[2] + (target[2] - from[2]) * t});
            a.step(1 / 30.0);
        }
        a.release(0);
    }

    private static void repros() {
        repro("#1 upper arm swung into the ribs (pose)", "pose upperarm01.L 0 0 -75 fade 0", null, null);
        repro("#1 elbow to the far side (reach)", "reach left -5 0.8 0 fade 0", null, null);
        repro("#2 hand inside the belly (reach)", "reach left 0 0.62 0 fade 0", null, null);
        double[] leftKnee = at(new NpcPose(rig), "lowerleg01.L");
        repro("#3 right knee dragged across the left leg", "", "lowerleg01.R", new double[] {leftKnee[0] + 0.15, leftKnee[1], leftKnee[2]});
        repro("#3 thigh posed through the other leg", "pose upperleg01.L 135 0 0 fade 0", null, null);
        double[] head = at(new NpcPose(rig), "head");
        repro("#4 hand dragged through the head", "", "wrist.L", new double[] {head[0] - 0.05, head[1] + 0.06, head[2]});
        double[] chest = at(new NpcPose(rig), "spine01");
        repro("#4 arm through the other arm", "reach right 0.05 0.72 0.12 fade 0", "wrist.L", new double[] {chest[0] - 0.35, chest[1], chest[2] + 0.12});
    }

    private static void normal() {
        // Clips play as made: the same pose with or without the body.
        for (String clip : new String[] {"idle", "wave", "walk"}) {
            NpcAnimator plain = animator(false, true);
            NpcAnimator bodied = animator(true, true);
            if (!plain.run("play " + clip + " fade 0").ok) {
                System.out.println("no clip " + clip);
                continue;
            }
            bodied.run("play " + clip + " fade 0");
            steps(plain, 25);
            steps(bodied, 25);
            double most = 0;
            for (int i = 0; i < plain.shown().r.length; i++) {
                most = Math.max(most, Math.abs(plain.shown().r[i] - bodied.shown().r[i]));
            }
            expect("clips as made: " + clip, true, most < 1e-6);
        }
        // Hands on the hips (beside the thigh joints, as far out as the hand is from there) and arms crossed in front of the chest: reached, nothing pushed off.
        NpcAnimator hips = animator(true, false);
        hips.run("reach left 0.115 0.56 0.0 fade 0");
        hips.run("reach right -0.115 0.56 0.0 fade 0");
        steps(hips, 20);
        String state = hips.run("state").json;
        System.out.println("hands on hips: " + state.replaceAll(".*\"reach\":", "").replaceAll(",\"can_undo.*", ""));
        expect("hands on hips: both reached", true, state.contains("\"left\":{\"target\":[0.115,0.56,0],\"reached\":true}")
            && state.contains("\"reached\":true}}"));
        expect("hands on hips: no overlap beyond the tolerance", true, tooDeep(hips.shown()) <= 0.001);
        NpcAnimator crossed = animator(true, false);
        // As a user would: the elbows forward first, then the hands across.
        double[] elbowL = at(crossed.shown(), "lowerarm01.L");
        double[] elbowR = at(crossed.shown(), "lowerarm01.R");
        drag(crossed, "lowerarm01.L", new double[] {elbowL[0] - size(0.10), elbowL[1] - size(0.02), elbowL[2] + size(0.22)}, 15);
        drag(crossed, "lowerarm01.R", new double[] {elbowR[0] + size(0.10), elbowR[1] - size(0.04), elbowR[2] + size(0.28)}, 15);
        // The left hand lies on the chest, the right one in front of the left forearm: as deep as this figure's own are.
        double[] placed = new double[body.capsules.size() * 6];
        body.place(rig.worlds(crossed.shown(), new float[rig.nodeCount() * 16]), placed);
        double chestFront = 0;
        double fore = 0;
        for (int i = 0; i < body.capsules.size(); i++) {
            NpcBody.Capsule c = body.capsules.get(i);
            if (c.role == NpcBody.CHEST) {
                chestFront = Math.max(chestFront, Math.max(placed[i * 6 + 2], placed[i * 6 + 5]) + c.radius);
            } else if (c.role == NpcBody.FOREARM) {
                fore = Math.max(fore, c.radius);
            }
        }
        double nearZ = (chestFront + fore) / figureToGlb[5];
        double farZ = nearZ + 2.5 * fore / figureToGlb[5];
        crossed.run(String.format(Locale.ROOT, "reach left -0.07 0.74 %.4f fade 0", nearZ));
        crossed.run(String.format(Locale.ROOT, "reach right 0.07 0.71 %.4f fade 0", farZ));
        steps(crossed, 20);
        double[] l = at(crossed.shown(), "wrist.L");
        double[] r = at(crossed.shown(), "wrist.R");
        double[] wantL = crossed.glbPoint(new double[] {-0.07, 0.74, nearZ});
        double[] wantR = crossed.glbPoint(new double[] {0.07, 0.71, farZ});
        double missL = NpcIk.length(NpcIk.minus(l, wantL));
        double missR = NpcIk.length(NpcIk.minus(r, wantR));
        System.out.println(String.format(Locale.ROOT, "arms crossed in front: targets at depth %.3f and %.3f, hands %.1f and %.1f cm from them, %.1f cm too deep", nearZ, farZ, missL * 100, missR * 100, tooDeep(crossed.shown()) * 100));
        expect("arms crossed in front: the hands get there (within 6 cm: the forearms rest on the breasts, which the chest capsule leaves out)", true, missL < size(0.06) && missR < size(0.06));
        expect("arms crossed in front: no overlap beyond what the app lets these parts touch", true, tooDeep(crossed.shown()) <= 0.001);
    }

    // A clip that holds the left arm deep across the chest.
    private static NpcMotion intoChest() {
        NpcPose held = new NpcPose(rig);
        held.turnInWorld(rig.node("upperarm01.L"), new double[] {0, 0, 1}, Math.toRadians(-70));
        held.turnInWorld(rig.node("lowerarm01.L"), new double[] {0, 1, 0}, Math.toRadians(-60));
        return NpcAnimator.still("into-chest", held);
    }

    private static void noSnap() {
        NpcMotion clip = intoChest();
        List<NpcMotion> motions = new ArrayList<>();
        motions.add(clip);
        NpcAnimator a = new NpcAnimator(rig, motions);
        a.limits(limits);
        a.body(body);
        a.view(figureToGlb, new double[] {0, 0, 1});
        a.run("play into-chest fade 0");
        a.step(0.016);
        double inClip = deepest(a.shown(), null);
        System.out.println(String.format(Locale.ROOT, "clip in contact: %.1f cm deep", inClip * 100));
        expect("no snap: the clip pose lies in contact", true, inClip > 0.03);
        int shoulder = rig.node("upperarm01.L");
        double[] q0 = a.shown().rotation(shoulder);
        int hand = rig.node("wrist.L");
        double[] p0 = at(a.shown(), "wrist.L");
        a.grab(0, hand, p0);
        a.step(1 / 30.0);
        double[] q1 = a.shown().rotation(shoulder);
        double turned = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(q0[0] * q1[0] + q0[1] * q1[1] + q0[2] * q1[2] + q0[3] * q1[3]))));
        System.out.println(String.format(Locale.ROOT, "no snap: the shoulder turned %.2f deg when grabbed", turned));
        expect("no snap: grabbing does not move the arm out", true, turned < 1);
        expect("no snap: no deeper on the grab", true, deepest(a.shown(), null) <= inClip + 0.001);
        // Pulled further in: not deeper than it was.
        double[] chest = at(a.shown(), "spine02");
        double deepestSeen = 0;
        for (int k = 1; k <= 15; k++) {
            double t = k / 15.0;
            a.drag(0, new double[] {p0[0] + (chest[0] - p0[0]) * t, p0[1] + (chest[1] - p0[1]) * t, p0[2] + (chest[2] - p0[2]) * t});
            a.step(1 / 30.0);
            deepestSeen = Math.max(deepestSeen, deepest(a.shown(), null));
        }
        expect("no snap: pulled in, never deeper than the clip had it", true, deepestSeen <= inClip + 0.002);
        // Pulled out and back in: the allowance shrank, so it stops near the tolerance.
        double[] away = {p0[0] + 0.35, p0[1], p0[2] + 0.25};
        for (int k = 1; k <= 20; k++) {
            a.drag(0, away);
            a.step(1 / 30.0);
        }
        double out = deepest(a.shown(), null);
        for (int k = 1; k <= 20; k++) {
            a.drag(0, chest);
            a.step(1 / 30.0);
        }
        double back = deepest(a.shown(), null);
        System.out.println(String.format(Locale.ROOT, "no snap: pulled out to %.1f cm, back in to %.1f cm", out * 100, back * 100));
        expect("no snap: back in after coming out, kept near the tolerance", true, back <= Math.max(out, 0) + KEPT);
        a.release(0);
    }

    private static void locks() {
        NpcAnimator a = animator(true, false);
        // The shoulder's lock holds its place (the girdle); the arm still turns in it.
        int upper = rig.node("clavicle.L");
        a.run("lock upperarm01.L");
        double[] locked = a.shown().rotation(upper);
        a.run("reach left 0 0.62 0.02 fade 0");
        steps(a, 20);
        double[] now = a.shown().rotation(upper);
        double moved = 0;
        for (int i = 0; i < 4; i++) {
            moved = Math.max(moved, Math.abs(now[i] - locked[i]));
        }
        expect("locks: a locked upper arm is not pushed", true, moved < 1e-5);
        expect("locks: what moves still keeps out within the tolerance", true, deepest(a.shown(), null) <= KEPT + 0.005);
    }

    // The hip's own flexion axis (its rest frame) as npc pose angles (x, y, z about the parent, Q(z) Q(y) Q(x) * rest).
    private static double[] eulerFor(int node, double[] axis, double degrees) {
        double[] rest = {rig.restR[node * 4], rig.restR[node * 4 + 1], rig.restR[node * 4 + 2], rig.restR[node * 4 + 3]};
        double[] world = NpcPose.multiply(NpcPose.multiply(rest, NpcPose.axisAngle(axis, Math.toRadians(degrees))), NpcPose.conjugate(rest));
        double x = world[0];
        double y = world[1];
        double z = world[2];
        double w = world[3];
        double m00 = 1 - 2 * (y * y + z * z);
        double m10 = 2 * (x * y + z * w);
        double m20 = 2 * (x * z - y * w);
        double m21 = 2 * (y * z + x * w);
        double m22 = 1 - 2 * (x * x + y * y);
        return new double[] {Math.toDegrees(Math.atan2(m21, m22)), Math.toDegrees(-Math.asin(Math.max(-1, Math.min(1, m20)))), Math.toDegrees(Math.atan2(m10, m00))};
    }

    private static String poseLine(String bone, double[] e) {
        return String.format(Locale.ROOT, "pose %s %.2f %.2f %.2f fade 0", bone, e[0], e[1], e[2]);
    }

    // A dragged limb leaves the trunk alone: a leg always, an arm until it is at its full length; and a knee dragged up
    // seen from the side rises as far whatever the camera's height (user, 2027-01-01).
    private static void limbAlone() {
        double first = 0;
        for (double up : new double[] {0, 13, 25}) {
            NpcAnimator a = animator(true, false);
            a.run(poseLine("upperleg01.L", eulerFor(rig.node("upperleg01.L"), limits.joint(rig.node("upperleg01.L")).directions.get(flexionIndex(rig.node("upperleg01.L"))).axis, 100)));
            steps(a, 5);
            NpcPose before = new NpcPose(rig);
            before.set(a.shown());
            int knee = rig.node("lowerleg01.R");
            double[] k = at(a.shown(), "lowerleg01.R");
            double e = Math.toRadians(up);
            a.grab(0, knee, k);
            a.seenFrom(0, new double[] {-Math.cos(e), Math.sin(e), 0});
            for (int i = 1; i <= 60; i++) {
                double m = 0.2 * i / 60;
                a.drag(0, new double[] {k[0] + Math.sin(e) * m, k[1] + Math.cos(e) * m, k[2] + 0.1 * i / 60});
                a.step(1 / 30.0);
            }
            a.release(0);
            double rise = at(a.shown(), "lowerleg01.R")[1] - k[1];
            first = up == 0 ? rise : first;
            System.out.println(String.format(Locale.ROOT, "knee from the side, camera %.0f deg up: rises %.1f cm, back turns %.2f deg", up, rise * 100, backTurn(before, a.shown())));
            expect("knee from the side: rises, camera " + up, true, rise > 0.1 && rise > first - 0.01);
            expect("knee from the side: the back stays, camera " + up, true, backTurn(before, a.shown()) < 0.5);
        }
        for (boolean far : new boolean[] {false, true}) {
            NpcAnimator a = animator(true, false);
            NpcPose before = new NpcPose(rig);
            before.set(a.shown());
            double[] w = at(a.shown(), "wrist.L");
            double[] s = at(a.shown(), "upperarm01.L");
            // Near: into the chest, where the body stops it; far: forward beyond the arm's length.
            double[] to = far ? new double[] {s[0], s[1], s[2] + 0.5} : new double[] {s[0] - 0.09, s[1] - 0.05, s[2] - 0.01};
            drag(a, "wrist.L", to, 60);
            System.out.println(String.format(Locale.ROOT, "hand %s: back turns %.2f deg", far ? "beyond the arm's length" : "stopped by the body", backTurn(before, a.shown())));
            expect("arm " + (far ? "at full length: the back helps" : "blocked: the back stays"), true, far == backTurn(before, a.shown()) > 1);
        }
    }

    // Hands pulled forward leave the shoulders as wide as they were; two shoulders pulled apart turn down and pushed together up, like clock hands, without the back,
    // the posed hands staying; the collarbone's inner end pulls its shoulder too (user, 2027-01-01).
    private static void shoulders() {
        for (String part : new String[] {"upperarm01.", "clavicle."}) {
            NpcAnimator a = animator(true, false);
            steps(a, 3);
            double rest = shoulderWidth(a);
            NpcPose before = new NpcPose(rig);
            before.set(a.shown());
            for (String s : new String[] {"L", "R"}) {
                double[] shoulder = at(a.shown(), "upperarm01." + s);
                drag(a, "wrist." + s, new double[] {shoulder[0] * 0.9, shoulder[1] - 0.14, shoulder[2] + 0.17}, 45);
            }
            double forward = shoulderWidth(a);
            double shoulderY = at(a.shown(), "upperarm01.L")[1];
            double[] hand = at(a.shown(), "wrist.L");
            double[] l = at(a.shown(), part + "L");
            double[] r = at(a.shown(), part + "R");
            a.grab(0, rig.node(part + "L"), l);
            a.grab(1, rig.node(part + "R"), r);
            for (int i = 1; i <= 40; i++) {
                double m = 0.1 * Math.min(1, i / 30.0);
                a.drag(0, new double[] {l[0] + m, l[1], l[2]});
                a.drag(1, new double[] {r[0] - m, r[1], r[2]});
                a.step(1 / 30.0);
            }
            a.release(0);
            a.release(1);
            double apart = shoulderWidth(a);
            double lowered = at(a.shown(), "upperarm01.L")[1] - shoulderY;
            double moved = NpcIk.length(NpcIk.minus(at(a.shown(), "wrist.L"), hand));
            System.out.println(String.format(Locale.ROOT, "shoulders by %s: rest %.1f cm, hands forward %.1f, pulled apart %.1f; back turns %.2f deg, hand moves %.1f cm",
                part, rest * 100, forward * 100, apart * 100, backTurn(before, a.shown()), moved * 100));
            expect("shoulders: hands forward do not draw them together", true, forward > rest * 0.98);
            expect("shoulders by " + part + ": pulled apart they turn down", true, lowered < -0.01);
            expect("shoulders by " + part + ": they get no wider", true, apart < rest + 0.003);
            NpcAnimator in = animator(true, false);
            steps(in, 3);
            l = at(in.shown(), part + "L");
            r = at(in.shown(), part + "R");
            double y = at(in.shown(), "upperarm01.L")[1];
            double yr = at(in.shown(), "upperarm01.R")[1];
            in.grab(0, rig.node(part + "L"), l);
            in.grab(1, rig.node(part + "R"), r);
            for (int i = 1; i <= 40; i++) {
                double m = 0.06 * Math.min(1, i / 30.0);
                in.drag(0, new double[] {l[0] - m, l[1], l[2]});
                in.drag(1, new double[] {r[0] + m, r[1], r[2]});
                in.step(1 / 30.0);
            }
            in.release(0);
            in.release(1);
            double rise = at(in.shown(), "upperarm01.L")[1] - y;
            double riseR = at(in.shown(), "upperarm01.R")[1] - yr;
            System.out.println(String.format(Locale.ROOT, "shoulders by %s: apart lowers %.1f cm, together raises L %.1f R %.1f cm", part, -lowered * 100, rise * 100, riseR * 100));
            expect("shoulders by " + part + ": pushed together both turn up", true, rise > 0.03 && riseR > 0.03);
            expect("shoulders by " + part + ": the back stays", true, backTurn(before, a.shown()) < 0.5);
            expect("shoulders by " + part + ": the posed hand stays (4 cm)", true, moved < 0.04);
        }
        NpcAnimator up = animator(true, false);
        double[] s = at(up.shown(), "upperarm01.L");
        NpcPose zero = new NpcPose(rig);
        drag(up, "wrist.L", new double[] {s[0] + 0.03, s[1] + 0.25, s[2] + 0.05}, 60);
        double[] w = at(up.shown(), "wrist.L");
        System.out.println(String.format(Locale.ROOT, "arm raised overhead: the hand %.0f cm above the shoulder", (w[1] - at(up.shown(), "upperarm01.L")[1]) * 100));
        expect("arm raised overhead: the shoulder girdle still helps", true, w[1] - s[1] > 0.22 && !java.util.Arrays.equals(zero.rotation(rig.node("clavicle.L")), up.shown().rotation(rig.node("clavicle.L"))));
    }

    // Pose mode: a finger on the face takes the head at any zoom, every joint on screen can be taken, and a finger in the
    // air beside the head takes nothing (user, 2027-01-01).
    private static void airTouches() {
        NpcAnimator a = animator(true, false);
        steps(a, 3);
        float[] world = rig.worlds(a.shown(), new float[rig.nodeCount() * 16]);
        NpcBody.Capsule face = a.body().touchHead.get(0);
        double[] ends = new double[6];
        NpcBody.point(world, face.nodeA, face.localA, ends, 0);
        NpcBody.point(world, face.nodeB, face.localB, ends, 3);
        double[] mid = {(ends[0] + ends[3]) / 2, (ends[1] + ends[4]) / 2, (ends[2] + ends[5]) / 2};
        double wide = 0;
        for (NpcBody.Capsule c : a.body().touchHead) {
            double[] e = new double[6];
            NpcBody.point(world, c.nodeA, c.localA, e, 0);
            wide = Math.max(wide, Math.abs(e[0] - mid[0]) + c.radius);
        }
        System.out.println(String.format(Locale.ROOT, "head for touches: %d part(s), %.1f cm to the side", a.body().touchHead.size(), wide * 100));
        for (double k : new double[] {1800, 4500}) {
            float[] m = new float[16];
            m[0] = (float) (2 * k / 1080);
            m[5] = (float) (2 * k / 2400);
            m[10] = -0.3f;
            m[12] = (float) (-mid[0] * m[0]);
            m[13] = (float) (-mid[1] * m[5]);
            m[15] = 1;
            NpcScreen s = new NpcScreen(m, 1080, 2400, world);
            NpcPoseGestures g = new NpcPoseGestures(rig, a.body(), 2.8125f, null);
            g.frame(s);
            float[] at = s.screen(mid[0], mid[1], mid[2]);
            expect("touch at " + k + ": the face takes the head", NpcRoles.of(rig).head, g.hit(at[0], at[1]));
            float beside = at[0] + (float) (wide * k) + 30 * 2.8125f;
            expect("touch at " + k + ": the air beside the head takes nothing", -1, g.hit(beside, at[1]));
            boolean all = true;
            for (int n = 0; n < rig.nodeCount(); n++) {
                float[] p = s.node(n);
                all &= !g.grabbable[n] || p[0] < 0 || p[0] > 1080 || p[1] < 0 || p[1] > 2400 || g.hidden(s, n, p[0], p[1], p[2]) || g.hit(p[0], p[1]) >= 0;
            }
            expect("touch at " + k + ": every joint in view can be taken", true, all);
        }
    }

    // With Pose on the standing motion pauses, so a held knee does not go along with the swaying hips; it goes on without
    // a jump afterwards, and a walk plays on meanwhile (user, 2027-01-01).
    private static void standsStill() {
        NpcAnimator a = animator(true, true);
        expect("stands: it starts with the standing motion", "idle", clips.get(NpcAnimator.startIndex(clips)).name().toLowerCase(Locale.ROOT));
        steps(a, 30);
        double swayed = wander(a, 90);
        a.still(true);
        steps(a, 1);
        double stood = wander(a, 90);
        String s = "L";
        double[] held = at(a.shown(), "lowerleg01." + s);
        double[] from = at(a.shown(), "foot." + s);
        double length = NpcIk.length(NpcIk.minus(from, held));
        a.grab(1, rig.node("foot." + s), from, rig.node("lowerleg01." + s));
        a.seenFrom(1, new double[] {0, 0, 1});
        double strayed = 0;
        for (int f = 1; f <= 70; f++) {
            a.drag(1, new double[] {from[0], from[1] + 0.75 * length * Math.min(1, f / 45.0), from[2]});
            a.step(1 / 30.0);
            strayed = Math.max(strayed, NpcIk.length(NpcIk.minus(at(a.shown(), "lowerleg01." + s), held)));
        }
        a.release(1);
        double raised = at(a.shown(), "foot." + s)[1] - from[1];
        steps(a, 10);
        double after = wander(a, 90);
        NpcPose last = new NpcPose(rig);
        last.set(a.shown());
        a.still(false);
        a.step(1 / 30.0);
        double jump = apart(last, a.shown());
        double again = wander(a, 90);
        System.out.println(String.format(Locale.ROOT, "stands: sways %.2f cm, with Pose on %.3f cm; held knee strays %.3f cm while the foot rises %.1f cm; posed %.3f cm; Pose off: first step %.3f cm, sways %.2f cm",
            swayed * 100, stood * 100, strayed * 100, raised * 100, after * 100, jump * 100, again * 100));
        expect("stands: it sways by itself", true, swayed > 0.001);
        expect("stands: still with Pose on", true, stood < 1e-4 && after < 1e-4);
        expect("stands: the held knee stays", true, strayed < 0.002 && raised > 0.5 * length);
        expect("stands: Pose off goes on without a jump, and sways again", true, jump < 0.002 && again > 0.001);
        for (NpcMotion m : clips) {
            if (m.name().equalsIgnoreCase("walk")) {
                NpcPlayer p = new NpcPlayer(rig);
                p.play(m, true, 1, 0);
                p.still(true);
                p.step(0.3);
                expect("stands: a walk plays on with Pose on", "true true", (p.time() > 0.29) + " " + p.moving());
            }
        }
    }

    // How far any joint gets from where it is now, in so many frames.
    private static double wander(NpcAnimator a, int frames) {
        NpcPose first = new NpcPose(rig);
        first.set(a.shown());
        double most = 0;
        for (int f = 0; f < frames; f++) {
            a.step(1 / 30.0);
            most = Math.max(most, apart(first, a.shown()));
        }
        return most;
    }

    private static double apart(NpcPose p, NpcPose q) {
        float[] v = rig.worlds(p, new float[rig.nodeCount() * 16]);
        float[] w = rig.worlds(q, new float[rig.nodeCount() * 16]);
        double most = 0;
        for (int n = 0; n < rig.nodeCount(); n++) {
            most = Math.max(most, NpcIk.length(NpcIk.minus(NpcIk.position(v, n), NpcIk.position(w, n))));
        }
        return most;
    }

    // A straight arm folds again when its hand comes nearer, and a hand dragged from the front over a raised leg passes
    // in front of it, without jumping (user, 2027-01-01).
    // One finger on the elbow or knee, the other drags the hand or foot: only what is below the joint moves (user, 2027-01-01).
    private static void heldJoint() {
        for (String s : new String[] {"L", "R"}) {
            double x = s.equals("L") ? 1 : -1;
            // {across to the body's middle, up} from the elbow, in forearm lengths; how near the hand must get.
            double[][] arm = {{-0.85, 0}, {-0.6, 0.6}, {0, 0.9}, {0.3, -0.9}};
            String[] to = {"across the body", "to the chest", "up", "back down"};
            NpcAnimator a = animator(true, false);
            steps(a, 5);
            below(a, "elbow " + s, "upperarm01." + s, "lowerarm01." + s, "wrist." + s, x, arm, to, new double[] {0, 0, 1}, 0.3);
            // From her side: the shin back and up.
            double[][] leg = {{-0.7, -0.7}, {-0.95, 0}, {0, -1}};
            String[] where = {"half bent", "bent", "down again"};
            NpcAnimator k = animator(true, false);
            steps(k, 5);
            below(k, "knee " + s, "upperleg01." + s, "lowerleg01." + s, "foot." + s, 1, leg, where, new double[] {x, 0, 0}, 0.25);
        }
    }

    private static void below(NpcAnimator a, String name, String root, String middle, String end, double x, double[][] goals, String[] to, double[] toward, double near) {
        double[] rootAt = at(a.shown(), root);
        double[] held = at(a.shown(), middle);
        double[] from = at(a.shown(), end);
        double length = NpcIk.length(NpcIk.minus(from, held));
        expect(name + " held: the part below it can be taken", true, a.grab(1, rig.node(end), from, rig.node(middle)));
        a.seenFrom(1, toward);
        double[] finger = from;
        for (int g = 0; g < goals.length; g++) {
            // Across the picture: x seen from the front, z seen from the side.
            double[] goal = toward[2] != 0 ? new double[] {held[0] + x * goals[g][0] * length, held[1] + goals[g][1] * length, from[2]}
                : new double[] {from[0], held[1] + goals[g][1] * length, held[2] + goals[g][0] * length};
            double strayed = 0;
            double biggest = 0;
            double[] last = at(a.shown(), end);
            for (int f = 1; f <= 70; f++) {
                double m = Math.min(1, f / 45.0);
                a.drag(1, new double[] {finger[0] + (goal[0] - finger[0]) * m, finger[1] + (goal[1] - finger[1]) * m, finger[2] + (goal[2] - finger[2]) * m});
                a.step(1 / 30.0);
                strayed = Math.max(strayed, Math.max(NpcIk.length(NpcIk.minus(at(a.shown(), middle), held)), NpcIk.length(NpcIk.minus(at(a.shown(), root), rootAt))));
                double[] now = at(a.shown(), end);
                biggest = Math.max(biggest, NpcIk.length(NpcIk.minus(now, last)));
                last = now;
            }
            finger = goal;
            double[] miss = NpcIk.minus(last, goal);
            double off = toward[2] != 0 ? Math.hypot(miss[0], miss[1]) : Math.hypot(miss[1], miss[2]);
            System.out.println(String.format(Locale.ROOT, "%s held, end %s: misses by %.1f cm, held joints strayed %.2f cm, biggest step %.1f cm, %.1f cm too deep", name, to[g],
                off * 100, strayed * 100, biggest * 100, tooDeep(a.shown()) * 100));
            expect(name + " held, end " + to[g] + ": it and the joint above stay in their place", true, strayed < 0.002);
            expect(name + " held, end " + to[g] + ": the end goes there", true, off < near * length);
            expect(name + " held, end " + to[g] + ": no jump", true, biggest < 0.05);
        }
        double[] last = at(a.shown(), end);
        a.release(1);
        steps(a, 10);
        System.out.println(String.format(Locale.ROOT, "%s let go: the end moves %.2f cm", name, 100 * NpcIk.length(NpcIk.minus(at(a.shown(), end), last))));
        expect(name + " let go: it stays so", true, NpcIk.length(NpcIk.minus(at(a.shown(), end), last)) < 0.005);
    }

    // A hand dragged across the picture, seen from the front, goes round the body: to the waist and the other shoulder,
    // with the shoulder itself in its place, locked or not (user, 2027-01-01).
    private static void armsAcross() {
        double[][] goals = {{0.02, 0.13}, {-0.06, 0.215}, {-0.10, 0.13}};
        String[] names = {"waist", "other shoulder", "other side"};
        double[] most = {0.015, 0.02, 0.12};
        for (String s : new String[] {"L", "R"}) {
            double x = s.equals("L") ? 1 : -1;
            NpcPose bent = new NpcPose(rig);
            double[] hang = at(bent, "wrist." + s);
            NpcIk.fold(bent, rig.node("upperarm01." + s), rig.node("lowerarm01." + s), rig.node("wrist." + s),
                new double[] {at(bent, "upperarm01." + s)[0], at(bent, "upperarm01." + s)[1] - 0.18, at(bent, "upperarm01." + s)[2]}, new float[rig.nodeCount() * 16], limits);
            expect("elbow " + s + " folds forward, not out", true, at(bent, "wrist." + s)[2] > hang[2] + 0.08 && x * at(bent, "wrist." + s)[0] < x * hang[0]);
            for (boolean lock : new boolean[] {false, true}) {
                for (int g = 0; g < goals.length; g++) {
                    NpcAnimator d = animator(true, false);
                    steps(d, 5);
                    if (lock) {
                        d.run("lock upperarm01." + s);
                    }
                    double[] shoulder = at(d.shown(), "upperarm01." + s);
                    double[] w = at(d.shown(), "wrist." + s);
                    double[] to = {x * goals[g][0], goals[g][1]};
                    expect("a hand can be taken, shoulder locked " + lock, true, d.grab(0, rig.node("wrist." + s), w));
                    d.seenFrom(0, new double[] {0, 0, 1});
                    double[] last = w;
                    double biggest = 0;
                    for (int f = 1; f <= 130; f++) {
                        double m = Math.min(1, f / 75.0);
                        d.drag(0, new double[] {w[0] + (to[0] - w[0]) * m, w[1] + (to[1] - w[1]) * m, w[2]});
                        d.step(1 / 30.0);
                        double[] now = at(d.shown(), "wrist." + s);
                        biggest = Math.max(biggest, NpcIk.length(NpcIk.minus(now, last)));
                        last = now;
                    }
                    d.release(0);
                    steps(d, 10);
                    last = at(d.shown(), "wrist." + s);
                    double miss = Math.hypot(last[0] - to[0], last[1] - to[1]);
                    String name = "hand " + s + " to the " + names[g] + (lock ? ", shoulder locked" : "");
                    System.out.println(String.format(Locale.ROOT, "%s: misses by %.1f cm, biggest step %.1f cm", name, miss * 100, biggest * 100));
                    expect(name + ": gets there without a jump", true, miss < most[g] && biggest < 0.04);
                    expect(name + ": the shoulder stays in its place", true, NpcIk.length(NpcIk.minus(at(d.shown(), "upperarm01." + s), shoulder)) < 0.001);
                }
            }
        }
    }

    private static void armsFold() {
        for (String s : new String[] {"L", "R"}) {
            double x = s.equals("L") ? 1 : -1;
            NpcAnimator a = animator(true, false);
            steps(a, 3);
            double[] shoulder = at(a.shown(), "upperarm01." + s);
            drag(a, "wrist." + s, new double[] {shoulder[0] + x * 0.05, shoulder[1] - 0.05, shoulder[2] + 0.6}, 60);
            double straight = elbow(a, s);
            shoulder = at(a.shown(), "upperarm01." + s);
            double[] near = {shoulder[0] + x * 0.03, shoulder[1] - 0.05, shoulder[2] + 0.17};
            drag(a, "wrist." + s, near, 60);
            double miss = NpcIk.length(NpcIk.minus(at(a.shown(), "wrist." + s), near));
            System.out.println(String.format(Locale.ROOT, "arm %s: stretched, elbow %.0f deg; brought back, elbow %.0f deg, misses by %.1f cm", s, straight, elbow(a, s), miss * 100));
            expect("arm " + s + ": stretched it is straight", true, straight < 15);
            expect("arm " + s + ": brought back the elbow folds", true, elbow(a, s) > 50 && miss < 0.01);

            NpcAnimator quick = animator(true, false);
            steps(quick, 3);
            double[] from = at(quick.shown(), "wrist." + s);
            double lag = 0;
            quick.grab(0, rig.node("wrist." + s), from);
            for (int i = 1; i <= 12; i++) {
                double[] to = {from[0] + x * 0.015 * i, from[1] + 0.02 * i, from[2] + 0.005 * i};
                quick.drag(0, to);
                quick.step(1 / 60.0);
                lag = Math.max(lag, NpcIk.length(NpcIk.minus(at(quick.shown(), "wrist." + s), to)));
            }
            System.out.println(String.format(Locale.ROOT, "hand %s swiped 30 cm in 0.2 s: at most %.1f cm behind", s, lag * 100));
            expect("hand " + s + " swiped quickly stays under the finger", true, lag < 0.04);

            NpcAnimator k = animator(true, false);
            steps(k, 3);
            double[] knee = at(k.shown(), "lowerleg01." + s);
            drag(k, "lowerleg01." + s, new double[] {knee[0], knee[1] + 0.3, knee[2] + 0.02}, 60);
            knee = at(k.shown(), "lowerleg01." + s);
            double[] foot = at(k.shown(), "foot." + s);
            double[] w = at(k.shown(), "wrist." + s);
            double[] goal = {knee[0] * 0.8 + foot[0] * 0.2, knee[1] * 0.8 + foot[1] * 0.2, w[2]};
            double leg = knee[2] * 0.8 + foot[2] * 0.2;
            k.grab(0, rig.node("wrist." + s), w);
            k.seenFrom(0, new double[] {0, 0, 1});
            double[] last = w;
            double biggest = 0;
            for (int i = 1; i <= 110; i++) {
                double m = Math.min(1, i / 70.0);
                k.drag(0, new double[] {w[0] + (goal[0] - w[0]) * m, w[1] + (goal[1] - w[1]) * m, w[2]});
                k.step(1 / 30.0);
                double[] now = at(k.shown(), "wrist." + s);
                biggest = Math.max(biggest, NpcIk.length(NpcIk.minus(now, last)));
                last = now;
            }
            k.release(0);
            steps(k, 5);
            double[] after = at(k.shown(), "wrist." + s);
            System.out.println(String.format(Locale.ROOT, "hand %s over the shin: %.1f cm in front of the bone, biggest step %.1f cm, after letting go %.1f cm", s,
                (last[2] - leg) * 100, biggest * 100, NpcIk.length(NpcIk.minus(after, last)) * 100));
            expect("hand " + s + " over the shin: it lies in front", true, last[2] > leg + 0.01);
            expect("hand " + s + " over the shin: no jump (7 cm a frame)", true, biggest < 0.07);
            expect("hand " + s + " over the shin: it stays when let go", true, NpcIk.length(NpcIk.minus(after, last)) < 0.02);
        }
    }

    private static double elbow(NpcAnimator a, String s) {
        double[] e = at(a.shown(), "lowerarm01." + s);
        double[] u = NpcIk.minus(e, at(a.shown(), "upperarm01." + s));
        double[] v = NpcIk.minus(at(a.shown(), "wrist." + s), e);
        return Math.toDegrees(Math.acos(Math.min(1, NpcIk.dot(u, v) / NpcIk.length(u) / NpcIk.length(v))));
    }

    private static double shoulderWidth(NpcAnimator a) {
        return NpcIk.length(NpcIk.minus(at(a.shown(), "upperarm01.L"), at(a.shown(), "upperarm01.R")));
    }

    private static double backTurn(NpcPose a, NpcPose b) {
        double most = 0;
        for (String n : new String[] {"root", "spine05", "spine04", "spine03", "spine02", "spine01"}) {
            double[] p = a.rotation(rig.node(n));
            double[] q = b.rotation(rig.node(n));
            most = Math.max(most, Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(p[0] * q[0] + p[1] * q[1] + p[2] * q[2] + p[3] * q[3])))));
        }
        return most;
    }

    private static void knees() {
        NpcCouplings couplings = new NpcCouplings(rig, limits);
        int hipL = rig.node("upperleg01.L");
        int hipR = rig.node("upperleg01.R");
        double[] flexL = limits.joint(hipL).directions.get(flexionIndex(hipL)).axis;
        double[] flexR = limits.joint(hipR).directions.get(flexionIndex(hipR)).axis;
        // The knee follows the hip: posing the hip high bends the knee enough.
        NpcAnimator a = animator(true, false);
        a.run(poseLine("upperleg01.L", eulerFor(hipL, flexL, 125)));
        steps(a, 5);
        double hip = limits.hipFlexion(a.shown(), hipL);
        double knee = limits.kneeFlexion(a.shown(), hipL);
        System.out.println(String.format(Locale.ROOT, "knee follows: hip %.0f deg, knee %.0f deg, lower spine %.0f deg", hip, knee, couplings.lumbarFlexion(a.shown())));
        expect("knee follows: the hip goes past the straight-knee limit", true, hip > 110);
        expect("knee follows: the knee bends as the hamstring rule needs", true, knee >= limits.kneeNeeded(hipL, hip) - 1);
        expect("curl: past 110 deg the lower spine rounds", true, couplings.lumbarFlexion(a.shown()) > 5);
        // A locked knee does not bend: the hip stops at the rule.
        NpcAnimator l = animator(true, false);
        l.run("lock lowerleg01.L");
        l.run(poseLine("upperleg01.L", eulerFor(hipL, flexL, 125)));
        steps(l, 5);
        double lockedKnee = limits.kneeFlexion(l.shown(), hipL);
        double lockedHip = limits.hipFlexion(l.shown(), hipL);
        expect("knee follows: a locked knee stays", true, Math.abs(lockedKnee - limits.kneeFlexion(new NpcPose(rig), hipL)) < 0.5);
        expect("knee follows: then the hip stops at the rule", true, lockedHip <= 80 + 0.4 * lockedKnee + 1.5);
        // Knees to the chest, arms round the legs: by npc pose, then by drag.
        NpcAnimator curl = animator(true, false);
        curl.run(poseLine("upperleg01.L", eulerFor(hipL, flexL, 125)));
        curl.run(poseLine("upperleg01.R", eulerFor(hipR, flexR, 125)));
        steps(curl, 5);
        double[] elbowL = at(curl.shown(), "lowerarm01.L");
        double[] elbowR = at(curl.shown(), "lowerarm01.R");
        drag(curl, "lowerarm01.L", new double[] {elbowL[0] + size(0.08), elbowL[1] - size(0.05), elbowL[2] + size(0.25)}, 15);
        drag(curl, "lowerarm01.R", new double[] {elbowR[0] - size(0.08), elbowR[1] - size(0.05), elbowR[2] + size(0.25)}, 15);
        double[] shinL = at(curl.shown(), "lowerleg02.L");
        double[] shinR = at(curl.shown(), "lowerleg02.R");
        double[] figL = curl.figurePoint(new double[] {shinL[0], shinL[1], shinL[2] + size(0.06)});
        double[] figR = curl.figurePoint(new double[] {shinR[0], shinR[1], shinR[2] + size(0.06)});
        curl.run(String.format(Locale.ROOT, "reach left %.3f %.3f %.3f fade 0", figL[0], figL[1], figL[2]));
        curl.run(String.format(Locale.ROOT, "reach right %.3f %.3f %.3f fade 0", figR[0], figR[1], figR[2]));
        steps(curl, 20);
        String[] name = new String[1];
        double deep = deepest(curl.shown(), name);
        double hipCurl = limits.hipFlexion(curl.shown(), hipL);
        double[] knee3 = at(curl.shown(), "lowerleg01.L");
        double[] chest = at(curl.shown(), "spine02");
        System.out.println(String.format(Locale.ROOT, "knees to chest (pose): hip %.0f, knee %.0f, lower spine %.0f deg, knee %.0f cm from the chest, deepest %s %.1f cm; %s",
            hipCurl, limits.kneeFlexion(curl.shown(), hipL), couplings.lumbarFlexion(curl.shown()), NpcIk.length(NpcIk.minus(knee3, chest)) * 100, name[0], deep * 100,
            curl.run("state").json.replaceAll(".*\"reach\":", "").replaceAll(",\"can_undo.*", "")));
        expect("knees to chest (pose): the thighs come up", true, hipCurl > 110);
        expect("knees to chest (pose): contact allowed, no overlap beyond what the app lets these parts touch", true, tooDeep(curl.shown()) <= 0.001);
        expect("knees to chest (pose): the hands round the shins", true, curl.run("state").json.contains("\"reached\":true"));
        savePose("knees_to_chest_pose", curl.shown());
        // By drag: each knee pulled up to the chest.
        NpcAnimator dragged = animator(true, false);
        double[] chest0 = at(dragged.shown(), "spine02");
        drag(dragged, "lowerleg01.L", new double[] {chest0[0] + size(0.1), chest0[1] - size(0.1), chest0[2] + size(0.3)}, 40);
        drag(dragged, "lowerleg01.R", new double[] {chest0[0] - size(0.1), chest0[1] - size(0.1), chest0[2] + size(0.3)}, 40);
        steps(dragged, 5);
        double dragHip = limits.hipFlexion(dragged.shown(), hipL);
        double dragKnee = limits.kneeFlexion(dragged.shown(), hipL);
        double dragDeep = deepest(dragged.shown(), name);
        System.out.println(String.format(Locale.ROOT, "knees to chest (drag): hip L %.0f R %.0f, knee %.0f, lower spine %.0f deg, deepest %s %.1f cm", dragHip,
            limits.hipFlexion(dragged.shown(), hipR), dragKnee, couplings.lumbarFlexion(dragged.shown()), name[0], dragDeep * 100));
        expect("knees to chest (drag): the hip goes past the straight-knee limit", true, dragHip > 100);
        expect("knees to chest (drag): the knee bent for it", true, dragKnee >= limits.kneeNeeded(hipL, dragHip) - 2);
        expect("knees to chest (drag): no overlap beyond the tolerance", true, dragDeep <= KEPT);
        savePose("knees_to_chest_drag", dragged.shown());
    }

    // For the independent judge (scratch harness): the pose as rotations, when asked for.
    private static void savePose(String name, NpcPose pose) throws RuntimeException {
        String folder = System.getProperty("npc.posedump");
        if (folder == null) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (float x : pose.r) {
            out.append(x).append('\n');
        }
        try {
            Files.write(Paths.get(folder, name + ".txt"), out.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // The direction of the hip's swing that is its flexion (the forward one: the knee comes to the front).
    private static int flexionIndex(int hip) {
        NpcLimits.Joint j = limits.joint(hip);
        int best = 0;
        double bestZ = -1e9;
        int knee = rig.node(rig.names[hip].replace("upperleg01", "lowerleg01"));
        for (int d = 0; d < j.directions.size(); d++) {
            NpcPose p = new NpcPose(rig);
            double[] rest = {rig.restR[hip * 4], rig.restR[hip * 4 + 1], rig.restR[hip * 4 + 2], rig.restR[hip * 4 + 3]};
            double[] q = NpcPose.multiply(rest, NpcPose.axisAngle(j.directions.get(d).axis, Math.toRadians(60)));
            for (int i = 0; i < 4; i++) {
                p.r[hip * 4 + i] = (float) q[i];
            }
            double z = NpcIk.position(rig.worlds(p, new float[rig.nodeCount() * 16]), knee)[2];
            if (z > bestZ) {
                bestZ = z;
                best = d;
            }
        }
        return best;
    }

    private static void cost() {
        // A drag of the hand into the belly and a held reach, frames timed with and without the body (after warming up).
        // The fastest of a few rounds: other work on the phone only ever adds time.
        double[] costs = {Double.MAX_VALUE, Double.MAX_VALUE};
        for (int round = 0; round < 5; round++) {
            for (int b = 0; b < 2; b++) {
                NpcAnimator a = animator(b == 1, false);
                a.run("reach right 0 0.62 0.05 fade 0");
                double[] from = at(a.shown(), "wrist.L");
                double[] chest = at(a.shown(), "spine03");
                a.grab(0, rig.node("wrist.L"), from);
                long start = System.nanoTime();
                int frames = 60;
                for (int k = 1; k <= frames; k++) {
                    double t = Math.min(1, k / 30.0);
                    a.drag(0, new double[] {from[0] + (chest[0] - from[0]) * t, from[1] + (chest[1] - from[1]) * t, from[2] + (chest[2] - from[2]) * t});
                    a.step(1 / 30.0);
                }
                costs[b] = Math.min(costs[b], (System.nanoTime() - start) / 1e6 / frames);
            }
        }
        System.out.println(String.format(Locale.ROOT, "cost per frame (drag + reach, this JVM): %.2f ms without the body, %.2f ms with it (+%.2f ms)", costs[0], costs[1],
            costs[1] - costs[0]));
        expect("cost: collisions add at most 1.5 ms a frame here", true, costs[1] - costs[0] <= 1.5);
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
