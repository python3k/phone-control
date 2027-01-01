package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

// the figure's joint limits (NpcLimits read from the skeleton test's joint_ranges.json) against the bends the user could make
// in Pose mode before (2026-12-31): the shin folded by its lower dot, a sideways elbow, a combined shoulder extreme, the
// pelvis folded by a leg drag, the spine bent past its whole range by an arm drag, a straight-leg hip flexion past the
// hamstrings. Each extreme is shown reachable with no limits on those bones (as before) and cut back now; normal poses,
// the rest pose and the clips' sampled poses stay within. Plus Pose mode's grab targets without the helper bones.
// Then (2026-12-31) the foot as a ball joint with its abduction row, and no snapping: a bone a clip holds beyond its
// limits keeps that excess when grabbed or posed, never more, shrinking as it comes back in.
public final class NpcLimitsCheck {

    private static final Path FIGURE = NpcTestFigure.file("latest");
    private static final Path CLIPS = NpcTestFigure.file("latest");
    private static final Path TABLE = NpcTestFigure.file("data").resolve("joint_ranges.json");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        if (!Files.exists(FIGURE) || !Files.exists(TABLE)) {
            System.out.println("skipped: no test figure or no joint range table");
            System.out.println("checks 0, failures 0");
            return;
        }
        GlbRig rig = load(FIGURE);
        NpcLimits limits = NpcProfile.limits(rig, null);
        rest(rig, limits);
        helpers(rig, limits);
        shin(rig, limits);
        elbow(rig, limits);
        shoulder(rig, limits);
        spine(rig, limits);
        hamstring(rig, limits);
        normal(rig, limits);
        grabTargets(rig);
        foot(rig, parse(rig));
        softBounds(rig, parse(rig));
        footNoSnap(rig, 8);
        footNoSnap(rig, 15);
        clips(limits);
        clipNoSnap();
        fingers(rig, parse(rig));
        knee(rig, parse(rig));
        lockAndSave();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static NpcLimits parse(GlbRig rig) throws IOException {
        return NpcProfile.limits(rig, null);
    }

    private static GlbRig load(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        return MeshFiles.read(new java.io.ByteArrayInputStream(bytes), path.getFileName().toString(), bytes.length, null).glb.rig;
    }

    private static double[] restOf(GlbRig rig, int node) {
        return new double[] {rig.restR[node * 4], rig.restR[node * 4 + 1], rig.restR[node * 4 + 2], rig.restR[node * 4 + 3]};
    }

    // Degrees the bone is turned from its rest.
    static double fromRest(NpcPose pose, int node) {
        double[] off = NpcPose.multiply(NpcPose.conjugate(restOf(pose.rig, node)), pose.rotation(node));
        double sin = Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]);
        return Math.toDegrees(2 * Math.atan2(sin, Math.abs(off[3])));
    }

    // The bone turned from rest by degrees about an axis of its own rest frame (the table's convention).
    static void turnOwn(NpcPose pose, int node, double[] axis, double degrees) {
        double[] q = NpcPose.multiply(restOf(pose.rig, node), NpcPose.axisAngle(NpcTestMotion.unit(axis), Math.toRadians(degrees)));
        NpcApiCheck.setRotation(pose, node, q);
    }

    // How many degrees clamp would move the bone (0 within the limits).
    static double excess(NpcLimits limits, NpcPose pose, int node) {
        NpcPose copy = new NpcPose(pose.rig);
        copy.set(pose);
        if (!limits.clamp(copy, node)) {
            return 0;
        }
        double[] a = pose.rotation(node);
        double[] b = copy.rotation(node);
        double[] off = NpcPose.multiply(NpcPose.conjugate(a), b);
        return Math.toDegrees(2 * Math.atan2(Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]), Math.abs(off[3])));
    }

    // The direction of a bone's joint nearest an axis (own frame).
    static NpcLimits.Direction direction(NpcLimits limits, int node, double[] axis) {
        NpcLimits.Joint j = limits.joint(node);
        NpcLimits.Direction best = null;
        double bestDot = -2;
        double[] unit = NpcTestMotion.unit(axis);
        for (NpcLimits.Direction d : j.directions) {
            double dot = NpcIk.dot(d.axis, unit);
            if (dot > bestDot) {
                bestDot = dot;
                best = d;
            }
        }
        return best;
    }

    private static NpcAnimator animator(GlbRig rig, NpcLimits limits) {
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.limits(limits);
        a.step(0.016);
        return a;
    }

    private static double[] where(NpcAnimator a, int node) {
        return NpcIk.position(a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]), node);
    }

    private static void drag(NpcAnimator a, int node, double[] target, int steps) {
        a.grab(0, node, target);
        for (int i = 0; i < steps; i++) {
            a.step(1 / 30.0);
        }
        a.release(0);
    }

    private static void rest(GlbRig rig, NpcLimits limits) {
        NpcPose pose = new NpcPose(rig);
        int moved = 0;
        for (int n = 0; n < rig.nodeCount(); n++) {
            moved += excess(limits, pose, n) > 0 ? 1 : 0;
        }
        expect("rest: the figure's rest pose is within every limit", 0, moved);
    }

    private static void helpers(GlbRig rig, NpcLimits limits) {
        for (String side : new String[] {".L", ".R"}) {
            expect("locked: lowerleg02" + side + " (no row) is locked", true, limits.fixed(rig.node("lowerleg02" + side)));
            expect("locked: pelvis" + side + " (no row) is locked", true, limits.fixed(rig.node("pelvis" + side)));
            for (String twist : new String[] {"upperarm02", "lowerarm02", "upperleg02"}) {
                expect("twist only: " + twist + side, true, limits.twistOnly(rig.node(twist + side)));
            }
        }
        int upper = rig.node("upperarm02.L");
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, upper, new double[] {1, 0, 0}, 40);
        limits.clamp(pose, upper);
        expect("twist only: a swing of upperarm02 is undone", true, fromRest(pose, upper) < 0.5);
        turnOwn(pose, upper, new double[] {0, 1, 0}, 80);
        limits.clamp(pose, upper);
        expect("twist only: upperarm02 twists by its half of the shoulder's rotation", true, fromRest(pose, upper) > 30 && fromRest(pose, upper) < 46);
        expect("split: the arm raise is shared clavicle 20 %, shoulder01 13 %, upper arm 67 %", "[0.2, 0.13, 0.67]",
            Arrays.toString(limits.splitShares(rig.node("upperarm01.L"))));
    }

    // The foot pulled up behind the hip: before, lowerleg02 (free) folded the shin and pelvis.L folded the hip.
    private static void shin(GlbRig rig, NpcLimits limits) {
        int foot = rig.node("foot.L");
        int shin = rig.node("lowerleg02.L");
        int pelvis = rig.node("pelvis.L");
        int hip = rig.node("upperleg01.L");
        double[] results = new double[4];
        for (int run = 0; run < 2; run++) {
            NpcAnimator a = animator(rig, run == 0 ? NpcLimits.none(rig) : limits);
            double[] h = where(a, hip);
            double[] f = where(a, foot);
            double leg = NpcIk.length(NpcIk.minus(f, h));
            double[] target = {h[0] + 0.5 * leg, h[1] - 0.15 * leg, h[2] - 0.4 * leg};
            drag(a, foot, target, 15);
            results[run * 2] = fromRest(a.shown(), shin);
            results[run * 2 + 1] = fromRest(a.shown(), pelvis);
            if (run == 1) {
                boolean within = true;
                for (int n = foot; n >= 0; n = rig.parents[n]) {
                    within &= excess(limits, a.shown(), n) == 0;
                }
                expect("shin: every bone of the leg within its limits after the drag", true, within);
            }
        }
        System.out.println(String.format(Locale.ROOT, "foot pulled behind the hip: lowerleg02 %.1f deg, pelvis.L %.1f deg without limits; %.1f and %.1f now",
            results[0], results[1], results[2], results[3]));
        expect("shin: without limits the lower shin bone folds (as before)", true, results[0] > 10);
        expect("shin: now the shin stays straight", "0.0", String.format(Locale.ROOT, "%.1f", results[2]));
        expect("pelvis: it stays at rest on a foot drag", "0.0", String.format(Locale.ROOT, "%.1f", results[3]));
        double[] fold = new double[2];
        for (int run = 0; run < 2; run++) {
            NpcAnimator a = animator(rig, run == 0 ? NpcLimits.none(rig) : limits);
            double[] h = where(a, hip);
            drag(a, hip, new double[] {h[0] + 0.15, h[1] + 0.15, h[2] + 0.1}, 15);
            fold[run] = fromRest(a.shown(), pelvis);
        }
        System.out.println(String.format(Locale.ROOT, "hip dot dragged: pelvis.L %.1f deg without limits, %.1f now", fold[0], fold[1]));
        expect("pelvis: without limits dragging the hip folds the pelvis bone (as before)", true, fold[0] > 20);
        expect("pelvis: now it stays at rest, the hip stops", "0.0", String.format(Locale.ROOT, "%.1f", fold[1]));
    }

    private static void elbow(GlbRig rig, NpcLimits limits) {
        int elbow = rig.node("lowerarm01.L");
        NpcLimits.Joint j = limits.joint(elbow);
        double[] hinge = j.directions.get(0).axis;
        double[] side = NpcTestMotion.cross(hinge, j.along);
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, elbow, side, 40);
        expect("elbow: a sideways bend of 40 degrees is cut back", true, limits.clamp(pose, elbow));
        expect("elbow: no sideways bend left", "0.0", String.format(Locale.ROOT, "%.1f", fromRest(pose, elbow)));
        NpcAnimator a = animator(rig, limits);
        expect("elbow: the AI's pose command", true, a.run("pose lowerarm01.L 0 0 60 fade 0").ok);
        a.step(1 / 30.0);
        double[] st = limits.swingTwist(a.shown(), elbow);
        expect("elbow: a posed elbow keeps no sideways bend", "0.0", String.format(Locale.ROOT, "%.1f", Math.abs(NpcIk.dot(Arrays.copyOf(st, 3), side))));
    }

    private static void shoulder(GlbRig rig, NpcLimits limits) {
        int upper = rig.node("upperarm01.L");
        NpcLimits.Joint j = limits.joint(upper);
        // The two neighbouring directions the furthest apart: flexion (16 deg) and adduction (159 deg) on a real figure.
        NpcLimits.Direction flexion = direction(limits, upper, new double[] {0.26802, 0, 0.96341});
        NpcLimits.Direction adduction = direction(limits, upper, new double[] {0.35625, 0, -0.93439});
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, upper, flexion.axis, 0.95 * flexion.max);
        expect("shoulder: 95 % of flexion alone is allowed", false, limits.clamp(pose, upper));
        turnOwn(pose, upper, adduction.axis, 0.95 * adduction.max);
        // The direction table allows it, but with the arm not flexed forward it swings the elbow across the trunk line,
        // which the cross-body joint rule cuts back (NpcLimits.crossBody; checked in detail in NpcCollisionCheck).
        expect("shoulder: 95 % of adduction alone, the arm not flexed: the cross-body rule cuts it back", true, limits.clamp(pose, upper));
        expect("shoulder: and then it is within every rule", false, limits.clamp(pose, upper));
        // Two ways about square to each other, each with a range worth testing, whatever this figure's axes are.
        double square = 1;
        for (NpcLimits.Direction one : j.directions) {
            for (NpcLimits.Direction two : j.directions) {
                double d = Math.abs(NpcIk.dot(one.axis, two.axis));
                if (one.max > 30 && two.max > 30 && d < square) {
                    square = d;
                    flexion = one;
                    adduction = two;
                }
            }
        }
        double[] both = NpcIk.minus(new double[] {flexion.axis[0] * 0.8 * flexion.max, flexion.axis[1] * 0.8 * flexion.max, flexion.axis[2] * 0.8 * flexion.max},
            new double[] {-adduction.axis[0] * 0.8 * adduction.max, -adduction.axis[1] * 0.8 * adduction.max, -adduction.axis[2] * 0.8 * adduction.max});
        turnOwn(pose, upper, both, NpcIk.length(both));
        double before = fromRest(pose, upper);
        expect("shoulder: 80 % of both at once (each within its own range, as before) is cut back", true, limits.clamp(pose, upper));
        System.out.println(String.format(Locale.ROOT, "shoulder: flexion and adduction at 80 %% each, %.0f deg from rest, cut back to %.0f deg", before, fromRest(pose, upper)));
        expect("shoulder: the twist has a range of its own", true, j.twistMax > 30 && j.twistMin < -40);
        // An arm pulled straight up: the girdle shares the raise.
        NpcAnimator a = animator(rig, limits);
        int wrist = rig.node("wrist.L");
        double[] w = where(a, wrist);
        double[] s = where(a, upper);
        double arm = NpcIk.length(NpcIk.minus(w, s));
        drag(a, wrist, new double[] {s[0], s[1] + arm, s[2]}, 20);
        int clavicle = rig.node("clavicle.L");
        int girdle = rig.node("shoulder01.L");
        System.out.println(String.format(Locale.ROOT, "arm pulled up: clavicle %.1f, shoulder01 %.1f, upperarm01 %.1f deg; hand %.2f of the arm below the target",
            fromRest(a.shown(), clavicle), fromRest(a.shown(), girdle), fromRest(a.shown(), upper),
            NpcIk.length(NpcIk.minus(where(a, wrist), new double[] {s[0], s[1] + arm, s[2]})) / arm));
        expect("shoulder: the clavicle and shoulder01 share the raise", true, fromRest(a.shown(), clavicle) > 3 && fromRest(a.shown(), girdle) > 2);
        expect("shoulder: each within its limits", "0.0 0.0 0.0", String.format(Locale.ROOT, "%.1f %.1f %.1f", excess(limits, a.shown(), clavicle),
            excess(limits, a.shown(), girdle), excess(limits, a.shown(), upper)));
    }

    private static final String[] SPINE = {"spine05", "spine04", "spine03", "spine02", "spine01"};

    private static void spine(GlbRig rig, NpcLimits limits) {
        int wrist = rig.node("wrist.R");
        double[] totals = new double[2];
        for (int run = 0; run < 2; run++) {
            NpcLimits used = run == 0 ? NpcLimits.none(rig) : limits;
            NpcAnimator a = animator(rig, used);
            double[] start = where(a, wrist);
            drag(a, wrist, new double[] {start[0] - 0.6, start[1] + 0.9, start[2] + 0.3}, 15);
            double total = 0;
            for (String name : SPINE) {
                total += fromRest(a.shown(), rig.node(name));
                if (run == 1) {
                    expect("spine: " + name + " within its limits after a far arm drag", "0.0", String.format(Locale.ROOT, "%.1f", excess(limits, a.shown(), rig.node(name))));
                }
            }
            totals[run] = total;
        }
        System.out.println(String.format(Locale.ROOT, "arm dragged far beyond reach: spine bent %.1f deg in all without limits, %.1f deg now", totals[0], totals[1]));
        expect("spine: the trunk follows less than without limits", true, totals[1] < totals[0]);
        expect("spine: now the whole spine stays within the table's largest range (70)", true, totals[1] <= 70.5);
        // A reachable drag: the limb alone moves.
        NpcAnimator a = animator(rig, limits);
        double[] start = where(a, wrist);
        drag(a, wrist, new double[] {start[0], start[1] + 0.05 * 1.7, start[2] + 0.05 * 1.7}, 15);
        double bend = 0;
        for (String name : SPINE) {
            bend += fromRest(a.shown(), rig.node(name));
        }
        expect("spine: a drag the arm can reach leaves the trunk still", "0.0", String.format(Locale.ROOT, "%.1f", bend));
        expect("spine: the hand got there", true, NpcIk.length(NpcIk.minus(where(a, wrist), new double[] {start[0], start[1] + 0.085, start[2] + 0.085})) < 0.02);
        // Per bone: bend and twist together are cut back as a whole.
        int s3 = rig.node("spine03");
        NpcPose pose = new NpcPose(rig);
        NpcLimits.Direction flex = direction(limits, s3, new double[] {1, 0, 0});
        NpcLimits.Direction side = direction(limits, s3, new double[] {0, 0, -1});
        double[] both = {flex.axis[0] * flex.max * 0.9 + side.axis[0] * side.max * 0.9, flex.axis[1] * flex.max * 0.9 + side.axis[1] * side.max * 0.9,
            flex.axis[2] * flex.max * 0.9 + side.axis[2] * side.max * 0.9};
        turnOwn(pose, s3, both, NpcIk.length(both));
        expect("spine: 90 % flexion and 90 % side bend on one bone at once is cut back", true, limits.clamp(pose, s3));
    }

    private static void hamstring(GlbRig rig, NpcLimits limits) {
        int hip = rig.node("upperleg01.L");
        int knee = rig.node("lowerleg01.L");
        NpcLimits.Joint j = limits.joint(hip);
        expect("hamstring: the hip knows its knee", knee, j.knee);
        NpcLimits.Direction flexion = j.directions.get(j.flexion);
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, hip, flexion.axis, 100);
        expect("hamstring: 100 degrees of hip flexion with the knee nearly straight is cut back", true, limits.clamp(pose, hip));
        double allowed = Math.min(125, 80 + 0.4 * j.kneeBind) - j.flexionBind;
        expect("hamstring: to 80 + 0.4 x knee flexion (anatomical)", String.format(Locale.ROOT, "%.1f", allowed),
            String.format(Locale.ROOT, "%.1f", fromRest(pose, hip)));
        NpcLimits.Direction bend = limits.joint(knee).directions.get(0).max > 90 ? limits.joint(knee).directions.get(0) : limits.joint(knee).directions.get(1);
        turnOwn(pose, knee, bend.axis, 100);
        turnOwn(pose, hip, flexion.axis, 100);
        expect("hamstring: with the knee bent 100 more the hip may flex 100", false, limits.clamp(pose, hip));
        turnOwn(pose, knee, bend.axis, 0);
        limits.clamp(pose, knee);
        expect("hamstring: straightening the knee brings the hip back too", String.format(Locale.ROOT, "%.1f", allowed),
            String.format(Locale.ROOT, "%.1f", fromRest(pose, hip)));
    }

    private static void normal(GlbRig rig, NpcLimits limits) {
        Object[][] poses = {
            {"lowerarm01.L", new double[] {0.95444, 0, -0.29841}, 90.0, "elbow bent 90"},
            {"lowerleg01.L", new double[] {1, 0, 0.01}, 90.0, "knee bent 90"},
            {"upperarm01.L", new double[] {0.26802, 0, 0.96341}, 90.0, "upper arm forward 90"},
            {"upperarm01.L", new double[] {0.01535, 0, 0.99988}, 80.0, "upper arm out 80"},
            {"upperleg01.L", new double[] {-1, 0, 0.08}, 60.0, "hip flexed 60 with the knee straight"},
            {"upperleg01.L", new double[] {0.12, 0, -0.99}, 30.0, "hip out 30"},
            {"spine03", new double[] {1, 0, 0}, 12.0, "spine bone bent 12"},
            {"head", new double[] {1, 0, 0}, 10.0, "head nod 10"},
            {"neck02", new double[] {0.08, 0.96, -0.27}, 15.0, "neck turn 15"},
            {"lowerarm01.L", new double[] {0, 1, 0}, 20.0, "forearm twist 20"},
            {"wrist.L", new double[] {-0.07, 0, -1}, 60.0, "wrist flexed 60"},
            {"foot.L", new double[] {0.76, 0, 0.65}, 40.0, "ankle pointed 40"},
            {"clavicle.L", new double[] {0.03646, 0, 0.99933}, 20.0, "shoulder shrug 20"},
        };
        for (Object[] p : poses) {
            NpcPose pose = new NpcPose(rig);
            int node = rig.node((String) p[0]);
            double[] axis = (double[]) p[1];
            NpcLimits.Joint j = limits.joint(node);
            boolean twist = Math.abs(NpcIk.dot(NpcTestMotion.unit(axis), j.along)) > 0.9;
            turnOwn(pose, node, twist ? j.along : direction(limits, node, axis).axis, (Double) p[2]);
            expect("normal pose stays: " + p[3], false, limits.clamp(pose, node));
        }
    }

    private static void grabTargets(GlbRig rig) {
        boolean[] parts = NpcPoseGestures.grabbable(rig);
        for (String name : new String[] {"lowerleg02.L", "upperleg02.R", "lowerarm02.L", "upperarm02.R", "shoulder01.L", "pelvis.R"}) {
            expect("grab targets: no dot on the helper bone " + name, false, parts[rig.node(name)]);
        }
        for (String name : new String[] {"foot.L", "lowerleg01.L", "upperleg01.L", "wrist.R", "lowerarm01.R", "upperarm01.R", "clavicle.R"}) {
            expect("grab targets: the joint " + name, true, parts[rig.node(name)]);
        }
        int[] links = NpcPoseGestures.links(rig, parts);
        expect("grab targets: the shin runs from the knee to the ankle", "lowerleg01.L", rig.names[links[rig.node("foot.L")]]);
        expect("grab targets: the thigh from the hip to the knee", "upperleg01.L", rig.names[links[rig.node("lowerleg01.L")]]);
        expect("grab targets: the upper arm from the clavicle past shoulder01", "clavicle.L", rig.names[links[rig.node("upperarm01.L")]]);
        expect("grab targets: the hip has no bone above it to land on (the pelvis is not one)", -1, links[rig.node("upperleg01.L")]);
    }

    // The 8 clips (trusted, not limited), sampled: how far each limited bone a drag or pose can move lies outside.
    private static void clips(NpcLimits limitsOfShip) throws IOException {
        if (!Files.exists(CLIPS)) {
            System.out.println("clips: skipped, no " + CLIPS);
            return;
        }
        GlbRig rig = load(CLIPS);
        NpcLimits limits = NpcProfile.limits(rig, null);
        NpcPose pose = new NpcPose(rig);
        for (GlbClip clip : rig.clips) {
            Map<String, Double> worst = new TreeMap<>();
            for (int k = 0; k <= 20; k++) {
                pose.rest();
                clip.pose(clip.duration() * k / 20, pose);
                for (int n = 0; n < rig.nodeCount(); n++) {
                    String name = rig.names[n].toLowerCase(Locale.ROOT);
                    if (!limits.limits(n) || limits.fixed(n) || name.contains("finger") || name.contains("toe")) {
                        continue;
                    }
                    double e = excess(limits, pose, n);
                    if (e > 1) {
                        worst.merge(rig.names[n], e, Math::max);
                    }
                }
            }
            StringBuilder line = new StringBuilder();
            for (Map.Entry<String, Double> e : worst.entrySet()) {
                line.append(String.format(Locale.ROOT, " %s %.0f", e.getKey(), e.getValue()));
            }
            System.out.println("clip " + clip.name() + " beyond the limits (deg):" + (line.length() == 0 ? " none" : line.toString()));
            if (Arrays.asList("idle", "walk", "wave", "look", "nod").contains(clip.name())) {
                List<String> far = new ArrayList<>();
                for (Map.Entry<String, Double> e : worst.entrySet()) {
                    // A clip's hanging arm straightens the outward lean its forearm was modelled with (the carrying
                    // angle), which the elbow's hinge does not have; clips play as made.
                    if (e.getValue() > (e.getKey().startsWith("lowerarm01") ? Math.max(5, leanAtRest(rig, e.getKey())) : 5) && !e.getKey().startsWith("foot")) {
                        far.add(e.getKey());
                    }
                }
                expect("clip " + clip.name() + ": every limited bone but the foot within 5 degrees", "[]", far.toString());
            }
        }
    }

    // The bend between upper arm and forearm in the rest pose, degrees.
    private static double leanAtRest(GlbRig rig, String fore) {
        float[] w = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        String side = fore.substring(fore.length() - 2);
        double[] elbow = NpcIk.position(w, rig.node(fore));
        double[] upper = NpcTestMotion.unit(NpcIk.minus(elbow, NpcIk.position(w, rig.node("upperarm01" + side))));
        double[] lower = NpcTestMotion.unit(NpcIk.minus(NpcIk.position(w, rig.node("wrist" + side)), elbow));
        return Math.toDegrees(Math.acos(Math.min(1, NpcIk.dot(upper, lower))));
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    // Degrees between two rotations.
    static double between(double[] a, double[] b) {
        double[] off = NpcPose.multiply(NpcPose.conjugate(a), b);
        return Math.toDegrees(2 * Math.atan2(Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]), Math.abs(off[3])));
    }

    // The foot: a cone of dorsi/plantarflexion and inversion/eversion, and a twist about the shin (abduction 10 out,
    // adduction 20 in) that was locked at 0 before.
    private static void foot(GlbRig rig, NpcLimits limits) {
        for (String side : new String[] {".L", ".R"}) {
            int foot = rig.node("foot" + side);
            NpcLimits.Joint j = limits.joint(foot);
            expect("foot" + side + ": the twist range is abduction 10 out, adduction 20 in", "-20.0 10.0", f1(j.twistMin) + " " + f1(j.twistMax));
            expect("foot" + side + ": four swing directions (a cone)", 4, j.directions.size());
            NpcPose pose = new NpcPose(rig);
            turnOwn(pose, foot, j.along, 8);
            expect("foot" + side + ": 8 degrees out (the clips) is allowed", false, limits.clamp(pose, foot));
            turnOwn(pose, foot, j.along, 15);
            expect("foot" + side + ": 15 out is cut back", true, limits.clamp(pose, foot));
            expect("foot" + side + ": to 10", "10.0", f1(limits.swingTwist(pose, foot)[3]));
            turnOwn(pose, foot, j.along, -30);
            limits.clamp(pose, foot);
            expect("foot" + side + ": 30 in is cut back to 20", "-20.0", f1(limits.swingTwist(pose, foot)[3]));
        }
        int foot = rig.node("foot.L");
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, foot, new double[] {-0.12891, -0.89081, 0.43571}, 30);
        expect("foot: 30 of inversion is allowed", false, limits.clamp(pose, foot));
        turnOwn(pose, foot, new double[] {0.12891, 0.89081, -0.43571}, 25);
        expect("foot: 25 of eversion is cut back", true, limits.clamp(pose, foot));
    }

    // The allowance itself on one bone: kept, never further out, shrinking as the bone comes back in, both twist sides
    // and the swing, and a locked bone; a new start sets it again.
    private static void softBounds(GlbRig rig, NpcLimits limits) {
        int foot = rig.node("foot.L");
        double[] along = limits.joint(foot).along;
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, foot, along, 15);
        limits.soften(pose, foot);
        expect("soft: a foot taken over at 15 out (range 10) stays", false, limits.clamp(pose, foot));
        turnOwn(pose, foot, along, 20);
        limits.clamp(pose, foot);
        expect("soft: but not further out (20 back to 15)", "15.0", f1(limits.swingTwist(pose, foot)[3]));
        turnOwn(pose, foot, along, 12);
        expect("soft: coming back in (12) is fine", false, limits.clamp(pose, foot));
        turnOwn(pose, foot, along, 15);
        limits.clamp(pose, foot);
        expect("soft: the allowance shrank to 12", "12.0", f1(limits.swingTwist(pose, foot)[3]));
        turnOwn(pose, foot, along, 5);
        limits.clamp(pose, foot);
        turnOwn(pose, foot, along, 14);
        limits.clamp(pose, foot);
        expect("soft: once within, the range itself counts again (14 back to 10)", "10.0", f1(limits.swingTwist(pose, foot)[3]));
        turnOwn(pose, foot, along, 15);
        limits.soften(pose, foot);
        expect("soft: a new start allows the pose of that moment again", false, limits.clamp(pose, foot));
        turnOwn(pose, foot, along, -28);
        limits.soften(pose, foot);
        turnOwn(pose, foot, along, -35);
        limits.clamp(pose, foot);
        expect("soft: the other twist side the same (-35 back to -28)", "-28.0", f1(limits.swingTwist(pose, foot)[3]));
        // The swing: a sideways elbow (no sideways range) taken over at 20 keeps 20, not 30.
        int elbow = rig.node("lowerarm01.L");
        NpcLimits.Joint j = limits.joint(elbow);
        double[] side = NpcTestMotion.cross(j.directions.get(0).axis, j.along);
        turnOwn(pose, elbow, side, 20);
        limits.soften(pose, elbow);
        expect("soft: a sideways elbow at 20 stays", false, limits.clamp(pose, elbow));
        turnOwn(pose, elbow, side, 30);
        limits.clamp(pose, elbow);
        expect("soft: but not 30", "20.0", f1(fromRest(pose, elbow)));
        turnOwn(pose, elbow, side, 10);
        limits.clamp(pose, elbow);
        turnOwn(pose, elbow, side, 20);
        limits.clamp(pose, elbow);
        expect("soft: and once at 10, not back to 20", "10.0", f1(fromRest(pose, elbow)));
        // A locked bone (no row) a clip turned 6 degrees.
        int shin = rig.node("lowerleg02.L");
        turnOwn(pose, shin, new double[] {1, 0, 0}, 6);
        limits.soften(pose, shin);
        expect("soft: a locked bone at 6 from rest stays", false, limits.clamp(pose, shin));
        turnOwn(pose, shin, new double[] {1, 0, 0}, 9);
        limits.clamp(pose, shin);
        expect("soft: but not 9", "6.0", f1(fromRest(pose, shin)));
    }

    // A still "clip" that holds a pose (an idle the animator starts in).
    private static NpcMotion still(String name, java.util.function.Consumer<NpcPose> poser) {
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
                poser.accept(out);
            }
        };
    }

    // A clip turns the foot out by degrees; grabbing the ankle (and posing the foot) does not snap it, and it never gets
    // further out than it was.
    private static void footNoSnap(GlbRig rig, double degrees) throws IOException {
        NpcLimits limits = parse(rig);
        int foot = rig.node("foot.L");
        double[] along = limits.joint(foot).along;
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(still("idle", p -> turnOwn(p, foot, along, degrees)))));
        a.limits(limits);
        a.step(1 / 30.0);
        double[] before = a.shown().rotation(foot);
        double[] ankle = where(a, foot);
        a.grab(0, foot, ankle);
        double worst = 0;
        double out = 0;
        for (int i = 0; i < 10; i++) {
            a.drag(0, new double[] {ankle[0] + 0.01 * i, ankle[1] + 0.02 * i, ankle[2] + 0.01 * i});
            a.step(1 / 30.0);
            worst = Math.max(worst, between(before, a.shown().rotation(foot)));
            out = Math.max(out, limits.swingTwist(a.shown(), foot)[3]);
        }
        a.release(0);
        String label = String.format(Locale.ROOT, "no snap: a clip's foot %.0f out, ankle grabbed", degrees);
        System.out.println(String.format(Locale.ROOT, "%s and dragged: the foot turned %.2f deg, at most %.1f out", label, worst, out));
        expect(label + ": the foot does not jump", true, worst < 0.1);
        expect(label + ": nor turns further out", true, out <= degrees + 0.05);
        a.grab(0, foot, ankle);
        a.step(1 / 30.0);
        a.release(0);
        expect(label + ": released and grabbed again, still no jump", true, between(before, a.shown().rotation(foot)) < 0.1);
        NpcAnimator b = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(still("idle", p -> turnOwn(p, foot, along, degrees)))));
        b.limits(parse(rig));
        b.step(1 / 30.0);
        expect(label + ": the AI poses the foot back to rest over a second", true, b.run("pose foot.L 0 0 0 fade 1").ok);
        b.step(1 / 30.0);
        double first = between(before, b.shown().rotation(foot));
        expect(label + ": its first frame turns it a little, no jump (" + f1(first) + " deg)", true, first < 1);
    }

    // A clip that holds an upper arm, and one that holds a thigh, far outside the table (twist and swing; the clips'
    // frame most outside for each, as clips are regenerated: get_up held both until 2026-12-31 10:53); grabbing the wrist
    // or the ankle in that pose does not snap them, and dragging around never takes them further out than they were.
    private static void clipNoSnap() throws IOException {
        if (!Files.exists(CLIPS)) {
            System.out.println("clip no snap: skipped, no " + CLIPS);
            return;
        }
        GlbRig rig = load(CLIPS);
        NpcLimits strict = parse(rig);
        int upper = rig.node("upperarm01.L");
        int thigh = rig.node("upperleg01.L");
        for (Object[] c : new Object[][] {{"wrist.L", rig.node("lowerarm01.L"), "elbow"}, {"wrist.R", rig.node("lowerarm01.R"), "elbow"},
            {"wrist.L", upper, "upper arm"}, {"foot.L", thigh, "thigh"}}) {
            int part = rig.node((String) c[0]);
            int bone = (Integer) c[1];
            GlbClip found = null;
            double at = 0;
            double most = -1;
            NpcPose pose = new NpcPose(rig);
            for (GlbClip one : rig.clips) {
                for (int k = 0; k <= 40; k++) {
                    pose.rest();
                    one.pose(one.duration() * k / 40, pose);
                    double e = excess(strict, pose, bone);
                    if (e > most) {
                        most = e;
                        at = one.duration() * k / 40;
                        found = one;
                    }
                }
            }
            final GlbClip clip = found;
            final double time = at;
            // No clip takes this bone outside: held 12 degrees past the end of its narrowest way.
            final NpcPose held = new NpcPose(rig);
            final boolean made = most <= 5;
            if (made) {
                NpcLimits.Direction narrow = strict.joint(bone).directions.get(0);
                for (NpcLimits.Direction d : strict.joint(bone).directions) {
                    narrow = d.max < narrow.max ? d : narrow;
                }
                turnOwn(held, bone, narrow.axis, narrow.max + 12);
            }
            NpcLimits limits = parse(rig);
            NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(still("idle", p -> {
                if (made) {
                    p.set(held);
                } else {
                    clip.pose(time, p);
                }
            }))));
            a.limits(limits);
            a.step(1 / 30.0);
            double[] before = a.shown().rotation(bone);
            double start = excess(strict, a.shown(), bone);
            double[] st0 = strict.swingTwist(a.shown(), bone);
            double[] p0 = where(a, part);
            a.grab(0, part, p0);
            a.step(1 / 30.0);
            double jump = between(before, a.shown().rotation(bone));
            double grew = 0;
            double[][] moves = {{0.3, 0, 0}, {-0.3, 0, 0}, {0, 0.3, 0}, {0, -0.3, 0}, {0, 0, 0.3}, {0, 0, -0.3}};
            for (double[] m : moves) {
                a.drag(0, new double[] {p0[0] + m[0], p0[1] + m[1], p0[2] + m[2]});
                for (int i = 0; i < 6; i++) {
                    a.step(1 / 30.0);
                    grew = Math.max(grew, excess(strict, a.shown(), bone) - start);
                }
            }
            a.release(0);
            String label = "no snap: " + (made ? "held" : clip.name() + " at " + f1(time) + " s") + ", the " + c[2] + " " + f1(start) + " deg outside (twist " + f1(st0[3]) + ")";
            System.out.println(String.format(Locale.ROOT, "%s: grabbing %s moved it %.2f deg; dragging around took it %.2f deg further out",
                label, c[0], jump, grew));
            expect(label + ": it is outside to begin with", true, start > 5);
            expect(label + ": grabbing " + c[0] + " does not jump it", true, jump < 0.5);
            expect(label + ": dragging never takes it further out", true, grew < 0.1);
        }
    }

    // Fingers 2, 4 and 5 borrow finger 3's hinges carried into their own frames: a sideways curl (about the axis across
    // finger 3's hinge and the bone, in the world) is cut back; a curl about the carried hinge stays.
    private static void fingers(GlbRig rig, NpcLimits limits) {
        NpcPose rest = new NpcPose(rig);
        for (int f : new int[] {2, 4, 5}) {
            for (int k = 2; k <= 3; k++) {
                String name = "finger" + f + "-" + k + ".L";
                int node = rig.node(name);
                int model = rig.node("finger3-" + k + ".L");
                double[] hinge3 = NpcPose.rotate(rest.worldRotation(model), direction(limits, model, new double[] {1, 0, 0}).axis);
                double[] bone = NpcPose.rotate(rest.worldRotation(node), new double[] {0, 1, 0});
                double[] sideWorld = NpcTestMotion.unit(NpcTestMotion.cross(hinge3, bone));
                double[] side = NpcPose.rotate(NpcPose.conjugate(rest.worldRotation(node)), sideWorld);
                NpcPose pose = new NpcPose(rig);
                for (int sign = -1; sign <= 1; sign += 2) {
                    turnOwn(pose, node, side, 40 * sign);
                    limits.clamp(pose, node);
                    expect("fingers: " + name + " curled 40 sideways (" + sign + ") is cut back", true, fromRest(pose, node) < 3);
                }
                double[] hinge = NpcPose.rotate(NpcPose.conjugate(rest.worldRotation(node)), hinge3);
                turnOwn(pose, node, direction(limits, node, hinge).axis, 60);
                expect("fingers: " + name + " curled 60 the way finger 3 bends stays", false, limits.clamp(pose, node));
            }
        }
    }

    // The knee's bind offset from the joint centres (not by the bones' own axes): hyperextension stops 2 deg past straight.
    private static void knee(GlbRig rig, NpcLimits limits) {
        int knee = rig.node("lowerleg01.L");
        int hip = rig.node("upperleg01.L");
        int foot = rig.node("foot.L");
        NpcLimits.Joint j = limits.joint(knee);
        NpcLimits.Direction straighten = j.directions.get(0).max < 30 ? j.directions.get(0) : j.directions.get(1);
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, knee, straighten.axis, 30);
        limits.clamp(pose, knee);
        float[] w = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        double[] h = NpcIk.position(w, hip);
        double[] k = NpcIk.position(w, knee);
        double[] f = NpcIk.position(w, foot);
        double[] thigh = NpcTestMotion.unit(NpcIk.minus(k, h));
        double[] shin = NpcTestMotion.unit(NpcIk.minus(f, k));
        double bend = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(thigh, shin)))));
        double[] forward = NpcPose.rotate(new NpcPose(rig).worldRotation(knee), straighten.axis);
        // past straight: the shin swung beyond the thigh's line the straightening way (sign by the bend's plane)
        double sign = Math.signum(NpcIk.dot(NpcTestMotion.cross(thigh, shin), forward));
        System.out.println(String.format(Locale.ROOT, "knee straightened as far as it goes: %.1f deg between thigh and shin (joint centres)", bend));
        expect("knee: hyperextension stops within 2-5 degrees past straight", true, bend <= 5);
        float[] r = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        double atRest = Math.toDegrees(Math.acos(Math.min(1, NpcIk.dot(NpcTestMotion.unit(NpcIk.minus(NpcIk.position(r, knee), NpcIk.position(r, hip))),
            NpcTestMotion.unit(NpcIk.minus(NpcIk.position(r, foot), NpcIk.position(r, knee)))))));
        expect("knee: the bind offset is the joint centres'", f1(atRest), f1(j.kneeBind == 0 ? limits.joint(hip).kneeBind : j.kneeBind));
        expect("knee: and the straightening stop is the -2 limit (" + f1(sign * bend) + ")", true, bend >= 1);
    }

    // lie_down at about 4.1 s holds an upper arm, a thigh and a foot far outside the table: locked there, they keep only
    // what a body can do; a saved pose from there likewise.
    private static void lockAndSave() throws IOException {
        if (!Files.exists(CLIPS)) {
            System.out.println("lock and save: skipped, no " + CLIPS);
            return;
        }
        GlbRig rig = load(CLIPS);
        GlbClip lie = null;
        for (GlbClip clip : rig.clips) {
            if (clip.name().equals("lie_down")) {
                lie = clip;
            }
        }
        if (lie == null) {
            System.out.println("lock and save: skipped, no lie_down");
            return;
        }
        final GlbClip clip = lie;
        final double time = Math.min(4.1, lie.duration());
        String[] bones = {"upperarm01.L", "upperleg01.L", "foot.L"};
        NpcLimits strict = parse(rig);
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(still("idle", p -> clip.pose(time, p)))));
        a.limits(parse(rig));
        a.step(1 / 30.0);
        StringBuilder before = new StringBuilder();
        for (String b : bones) {
            before.append(' ').append(f1(excess(strict, a.shown(), rig.node(b))));
        }
        expect("lock and save: save-pose", true, a.run("save-pose lying").ok);
        for (String b : bones) {
            expect("lock: " + b, true, a.run("lock " + b).ok);
        }
        a.run("stop fade 0");
        for (int i = 0; i < 5; i++) {
            a.step(1 / 30.0);
        }
        StringBuilder after = new StringBuilder();
        for (String b : bones) {
            after.append(' ').append(f1(excess(strict, a.shown(), rig.node(b))));
        }
        System.out.println("lie_down at " + f1(time) + " s, beyond the limits (deg):" + before + "; locked there and stopped:" + after);
        expect("lock: lie_down's bones were outside", true, excess(strict, stillPose(rig, clip, time), rig.node(bones[0])) > 5);
        expect("lock: locked from lie_down, then stopped: all within", " 0.0 0.0 0.0", after.toString());
        NpcAnimator b = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        b.limits(parse(rig));
        b.step(1 / 30.0);
        a.run("unlock all");
        expect("save: playing the saved pose", true, a.run("play pose:lying fade 0").ok);
        for (int i = 0; i < 3; i++) {
            a.step(1 / 30.0);
        }
        StringBuilder saved = new StringBuilder();
        for (String bone : bones) {
            saved.append(' ').append(f1(excess(strict, a.shown(), rig.node(bone))));
        }
        expect("save: the saved pose from lie_down is within", " 0.0 0.0 0.0", saved.toString());
    }

    private static NpcPose stillPose(GlbRig rig, GlbClip clip, double time) {
        NpcPose pose = new NpcPose(rig);
        clip.pose(time, pose);
        return pose;
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
