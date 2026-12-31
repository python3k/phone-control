package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

// Riley's joint limits (NpcLimits read from the skeleton test's joint_ranges.json) against the bends the user could make
// in Pose mode before (2026-12-31): the shin folded by its lower dot, a sideways elbow, a combined shoulder extreme, the
// pelvis folded by a leg drag, the spine bent past its whole range by an arm drag, a straight-leg hip flexion past the
// hamstrings. Each extreme is shown reachable with no limits on those bones (as before) and cut back now; normal poses,
// the rest pose and the clips' sampled poses stay within. Plus Pose mode's grab targets without the helper bones.
public final class NpcLimitsCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");
    private static final Path CLIPS = Paths.get("/mnt/sdcard/3d-models/riley/clips/riley_full_smile_anim.glb");
    private static final Path TABLE = Paths.get("/mnt/sdcard/3d-models/riley/skeleton_test/data/joint_ranges.json");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        if (!Files.exists(RILEY) || !Files.exists(TABLE)) {
            System.out.println("skipped: no Riley or no joint range table");
            System.out.println("checks 0, failures 0");
            return;
        }
        GlbRig rig = load(RILEY);
        NpcLimits limits = NpcLimits.parse(rig, new String(Files.readAllBytes(TABLE), StandardCharsets.UTF_8));
        rest(rig, limits);
        helpers(rig, limits);
        shin(rig, limits);
        elbow(rig, limits);
        shoulder(rig, limits);
        spine(rig, limits);
        hamstring(rig, limits);
        normal(rig, limits);
        grabTargets(rig);
        clips(limits);
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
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
        expect("rest: Riley's rest pose is within every limit", 0, moved);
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
        expect("twist only: a swing of upperarm02 is undone", "0.0", String.format(Locale.ROOT, "%.1f", fromRest(pose, upper)));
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
        // The two neighbouring directions the furthest apart: flexion (16 deg) and adduction (159 deg) on Riley.
        NpcLimits.Direction flexion = direction(limits, upper, new double[] {0.26802, 0, 0.96341});
        NpcLimits.Direction adduction = direction(limits, upper, new double[] {0.35625, 0, -0.93439});
        NpcPose pose = new NpcPose(rig);
        turnOwn(pose, upper, flexion.axis, 0.95 * flexion.max);
        expect("shoulder: 95 % of flexion alone is allowed", false, limits.clamp(pose, upper));
        turnOwn(pose, upper, adduction.axis, 0.95 * adduction.max);
        expect("shoulder: 95 % of adduction alone is allowed", false, limits.clamp(pose, upper));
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
        double allowed = Math.min(125, 80 + 0.4 * 17.9) - 11.2;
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
        NpcLimits limits = NpcLimits.parse(rig, new String(Files.readAllBytes(TABLE), StandardCharsets.UTF_8));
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
                    if (e.getValue() > 5 && !e.getKey().startsWith("foot")) {
                        far.add(e.getKey());
                    }
                }
                expect("clip " + clip.name() + ": every limited bone but the foot within 5 degrees", "[]", far.toString());
            }
        }
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
