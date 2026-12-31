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

// The generic humanoid profile (NpcGenericProfile by role, NpcProfile merging a model's own table over it): Riley with
// only the generic profile against her hand-measured table, motion by motion (how far each row's motion reaches under
// either; the differences printed), her table as an override (the merged limits act as the table on every bone it
// names); and two skeletons made in code (NpcSyntheticRig: Mixamo names with their own bone frames, VRM names with
// identity rest rotations, and meaningless names with a role map) whose limits, IK and body collisions work by role,
// alike in either frame convention.
public final class NpcProfileCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");
    private static final Path TABLE = Paths.get("/mnt/sdcard/3d-models/riley/skeleton_test/data/joint_ranges.json");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        synthetic();
        roleMap();
        plugInFiles();
        morphNames();
        if (Files.exists(RILEY) && Files.exists(TABLE)) {
            riley();
        } else {
            System.out.println("riley: skipped, no Riley or no joint range table");
        }
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // ---- skeletons made in code ----

    private static void synthetic() {
        double[][] reach = new double[2][];
        int k = 0;
        for (String style : new String[] {NpcSyntheticRig.MIXAMO, NpcSyntheticRig.VRM}) {
            NpcSyntheticRig made = NpcSyntheticRig.of(style);
            GlbRig rig = made.rig;
            NpcRoles roles = NpcRoles.of(rig);
            expect(style + ": a humanoid by its names", true, roles.humanoid());
            expect(style + ": spine of three", 3, roles.spine.length);
            expect(style + ": one girdle bone a side", 1, roles.girdle[0].length);
            int fingers = 0;
            for (int s = 0; s < 2; s++) {
                for (int[] f : roles.fingers[s]) {
                    for (int n : f) {
                        fingers += n >= 0 ? 1 : 0;
                    }
                }
            }
            expect(style + ": all 30 finger bones found", 30, fingers);
            NpcLimits limits = NpcProfile.limits(rig, null);
            expect(style + ": generic rows made", true, limits.rows > 40);
            int l = NpcRoles.LEFT;
            expect(style + ": elbow is a hinge", "hinge", limits.type(roles.forearm[l]));
            expect(style + ": knee is a hinge", "hinge", limits.type(roles.shin[l]));
            expect(style + ": shoulder is a ball", "ball", limits.type(roles.upperArm[l]));
            expect(style + ": hip is a ball", "ball", limits.type(roles.thigh[l]));
            expect(style + ": ankle is a ball", "ball", limits.type(roles.foot[l]));
            expect(style + ": wrist is a ball", "ball", limits.type(roles.hand[l]));
            expect(style + ": a spine bone is a ball", "ball", limits.type(roles.spine[1]));
            expect(style + ": the toes are a hinge", "hinge", limits.type(roles.toes[l]));
            expect(style + ": a finger's middle phalanx is a hinge", "hinge", limits.type(roles.fingers[l][2][1]));
            expect(style + ": the hips are fixed for the limits (the root moves them)", "fixed", limits.type(roles.hips));
            NpcRestFrame frame = new NpcRestFrame(rig, roles);
            reach[k++] = anatomical(rig, roles, limits, frame, style);
            ik(rig, roles, limits, style);
            collisions(made, roles, style);
        }
        double worst = 0;
        for (int i = 0; i < reach[0].length; i++) {
            worst = Math.max(worst, Math.abs(reach[0][i] - reach[1][i]));
        }
        System.out.println(String.format(Locale.ROOT, "mixamo vs vrm frames: the same motions reach within %.2f deg", worst));
        expect("mixamo and vrm frames give the same anatomical limits", true, worst < 1.5);
    }

    // How far each anatomical motion reaches (degrees from rest), pushed far past it in the world and clamped:
    // elbow flexion and hyperextension, knee flexion and hyperextension, shoulder flexion and abduction, hip flexion with
    // a bent knee, neck rotation; checked against the generic ranges and returned for the frame comparison.
    private static double[] anatomical(GlbRig rig, NpcRoles roles, NpcLimits limits, NpcRestFrame f, String style) {
        int l = NpcRoles.LEFT;
        double[] down = NpcRestFrame.scale(f.up, -1);
        List<Double> out = new ArrayList<>();
        double elbowBind = bend(f, roles.upperArm[l], roles.forearm[l], roles.hand[l]);
        double[] elbowAxis = NpcTestMotion.unit(NpcTestMotion.cross(f.direction(roles.upperArm[l], roles.forearm[l]), f.direction(roles.forearm[l], roles.hand[l])));
        double flex = pushed(rig, limits, roles.forearm[l], elbowAxis, 170);
        double hyper = pushed(rig, limits, roles.forearm[l], elbowAxis, -60);
        report(style + ": elbow flexes " + f1(flex) + " deg from its rest bend " + f1(elbowBind) + " (150 - bind), straightens " + f1(hyper) + " (bind + 5)");
        expect(style + ": elbow flexion stops at 150 anatomical", true, Math.abs(flex - (150 - elbowBind)) < 2);
        expect(style + ": elbow no more than 5 past straight", true, Math.abs(hyper - (elbowBind + 5)) < 2);
        out.add(flex);
        out.add(hyper);
        double[] kneeAxis = NpcTestMotion.unit(NpcTestMotion.cross(down, NpcRestFrame.scale(f.front, -1)));
        double kneeBind = bend(f, roles.thigh[l], roles.shin[l], roles.foot[l]);
        double kneeFlex = pushed(rig, limits, roles.shin[l], kneeAxis, 170);
        double kneeHyper = pushed(rig, limits, roles.shin[l], kneeAxis, -40);
        report(style + ": knee bends " + f1(kneeFlex) + " deg, backwards " + f1(kneeHyper) + " (rest bend " + f1(kneeBind) + ")");
        expect(style + ": knee bends to 142 anatomical", true, Math.abs(kneeFlex - (142 - kneeBind)) < 3);
        expect(style + ": knee no more than 2 past straight", true, kneeHyper < kneeBind + 2 + 1);
        out.add(kneeFlex);
        out.add(kneeHyper);
        double[] armFlexAxis = NpcTestMotion.cross(down, f.front);
        double armForward = pushed(rig, limits, roles.upperArm[l], armFlexAxis, 100);
        report(style + ": the upper arm alone swings forward " + f1(armForward) + " deg of a 100 deg push (its share of the raise)");
        expect(style + ": the upper arm alone takes its share of a forward raise", true, armForward > 60 && armForward < 100.5);
        out.add(armForward);
        double[] hipFlexAxis = NpcTestMotion.cross(down, f.front);
        double hipStraight = pushed(rig, limits, roles.thigh[l], hipFlexAxis, 150);
        report(style + ": hip flexes " + f1(hipStraight) + " deg with a straight knee (hamstrings: 80 anatomical)");
        expect(style + ": hamstrings hold a straight-leg hip near 80", true, Math.abs(hipStraight - (80 - angleFrom(f, roles.thigh[l], roles.shin[l], f.front))) < 4);
        out.add(hipStraight);
        int[] neck = Arrays.copyOf(roles.neckChain, roles.neckChain.length + 1);
        neck[neck.length - 1] = roles.head;
        double turned = 0;
        NpcPose pose = new NpcPose(rig);
        for (int n : neck) {
            pose.turnInWorld(n, f.up, Math.toRadians(120.0 / neck.length));
            limits.clamp(pose, n);
        }
        double[] front = NpcPose.rotate(pose.worldRotation(roles.head), f.local(roles.head, f.front));
        turned = Math.toDegrees(Math.atan2(NpcIk.dot(front, f.left), NpcIk.dot(front, f.front)));
        report(style + ": head turned " + f1(turned) + " deg of a 120 deg push (73 allowed)");
        expect(style + ": neck rotation within 73", true, Math.abs(turned) < 74 && Math.abs(turned) > 60);
        out.add(turned);
        double[] result = new double[out.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = out.get(i);
        }
        return result;
    }

    // The arm reaches a point in front with the two-bone IK, the elbow within its hinge.
    private static void ik(GlbRig rig, NpcRoles roles, NpcLimits limits, String style) {
        NpcPose pose = new NpcPose(rig);
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        int l = NpcRoles.LEFT;
        double[] shoulder = NpcIk.position(world, roles.upperArm[l]);
        double[] target = {shoulder[0] + 0.05, shoulder[1] - 0.15, shoulder[2] + 0.35};
        boolean reached = NpcIk.reach(pose, roles.upperArm[l], roles.forearm[l], roles.hand[l], target, 1, limits, null);
        rig.worlds(pose, world);
        double miss = NpcIk.length(NpcIk.minus(NpcIk.position(world, roles.hand[l]), target));
        report(style + ": hand reaches a point in front, " + f1(miss * 100) + " cm off");
        expect(style + ": IK reaches by role", true, reached && miss < 0.02);
        expect(style + ": the reaching elbow stays within its limits", false, limits.clamp(pose, roles.forearm[l]));
    }

    // The body's capsules fit to the skin by role; a hand dragged into the chest stays outside it.
    private static void collisions(NpcSyntheticRig made, NpcRoles roles, String style) {
        GlbRig rig = made.rig;
        NpcBody body = NpcBodyFit.fit(rig, made.positions, made.groups);
        expect(style + ": capsules fitted by role", true, body.capsules.size() >= 15);
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.body(body);
        a.step(1 / 30.0);
        int hand = roles.hand[NpcRoles.LEFT];
        float[] world = rig.worlds(a.shown(), new float[rig.nodeCount() * 16]);
        double[] chest = NpcIk.position(world, roles.spine[2]);
        a.grab(0, hand, NpcIk.position(world, hand));
        a.drag(0, new double[] {chest[0], chest[1], chest[2]});
        for (int i = 0; i < 40; i++) {
            a.step(1 / 30.0);
        }
        double excess = a.collisions().excess(a.shown());
        report(style + ": hand dragged into the chest: deepest overlap " + f1(excess * 100) + " cm");
        expect(style + ": the body keeps out of itself by role", true, excess < 0.01);
    }

    // A rig with meaningless bone names is found through its role map.
    private static void roleMap() {
        NpcSyntheticRig made = NpcSyntheticRig.of(NpcSyntheticRig.UNKNOWN);
        expect("unknown names: no humanoid by names alone", false, NpcRoles.of(made.rig).humanoid());
        StringBuilder json = new StringBuilder("{\"roles\": {");
        boolean first = true;
        for (Map.Entry<String, String> e : made.roleNames.entrySet()) {
            json.append(first ? "" : ",").append('"').append(e.getKey()).append("\":\"").append(e.getValue()).append('"');
            first = false;
        }
        json.append("}}");
        NpcRoles.map(made.rig, NpcRoles.mapping(json.toString()));
        NpcRoles roles = NpcRoles.of(made.rig);
        expect("unknown names with a role map: a humanoid", true, roles.humanoid());
        expect("role map: leftIndexDistal found", true, roles.node("leftIndexDistal") >= 0);
        NpcLimits limits = NpcProfile.limits(made.rig, null);
        expect("role map: the elbow is a hinge", "hinge", limits.type(roles.forearm[NpcRoles.RIGHT]));
        NpcRoles.map(made.rig, null);
    }

    // The plug-in files are told apart by their top-level key and kept per model.
    private static void plugInFiles() throws IOException {
        expect("plug-in kind: joint table", NpcRigData.LIMITS, NpcRigData.kind("{\"rows\": []}"));
        expect("plug-in kind: drivers", NpcRigData.CORRECTIVES, NpcRigData.kind("{\"drivers\": []}"));
        expect("plug-in kind: role map", NpcRigData.ROLES, NpcRigData.kind("{\"roles\": {}}"));
        expect("plug-in kind: shape names", NpcRigData.SHAPES, NpcRigData.kind("{\"shapes\": {}}"));
        expect("plug-in kind: anything else", null, NpcRigData.kind("{\"x\": 1}"));
        Path dir = Files.createTempDirectory("npc-rig");
        NpcRigData data = new NpcRigData(dir.toFile());
        data.keep("abc123", NpcRigData.LIMITS, "{\"rows\": []}");
        expect("plug-in file kept for its model", "{\"rows\": []}", data.read("abc123", NpcRigData.LIMITS));
        expect("another model has none", null, data.read("def456", NpcRigData.LIMITS));
        expect("no path tricks in a model key", false, NpcRigData.validModel("../x"));
    }

    // Expressions by ARKit name, our own, or the plug-in's shape names; the blink finds either name.
    private static void morphNames() {
        GlbRig arkit = NpcEyesCheck.rig("eyeBlinkLeft", "eyeBlinkRight", "Joy");
        NpcMorphNames names = new NpcMorphNames(arkit);
        expect("our blink_L finds ARKit's eyeBlinkLeft", 0, names.find("blink_L"));
        expect("unknown smile without a plug-in", -1, names.find("smile"));
        java.util.Map<String, String> shapes = new java.util.LinkedHashMap<>();
        shapes.put("smile", "Joy");
        names.shapes(shapes);
        expect("the plug-in names smile", 2, names.find("smile"));
        expect("ARKit's mouthSmile through our smile", 2, names.find("mouthSmile"));
        NpcAnimator a = new NpcAnimator(arkit, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        expect("the automatic blink drives ARKit lids", true, a.stateJson().contains("\"blink_morphs\":2"));
    }

    // ---- Riley ----

    @SuppressWarnings("unchecked")
    private static void riley() throws IOException {
        byte[] bytes = Files.readAllBytes(RILEY);
        GlbRig rig = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb.rig;
        String json = new String(Files.readAllBytes(TABLE), StandardCharsets.UTF_8);
        NpcLimits table = NpcLimits.parse(rig, json);
        NpcProfile.limits(rig, null);
        long started = System.nanoTime();
        NpcLimits generic = NpcProfile.limits(rig, null);
        System.out.println(String.format(Locale.ROOT, "Riley: the generic profile built in %.1f ms (once, when the NPC loads)", (System.nanoTime() - started) / 1e6));
        NpcLimits merged = NpcProfile.limits(rig, json);
        Map<String, Object> parsed = (Map<String, Object>) JsonText.parse(json.trim());
        System.out.println("Riley, generic profile vs her table: how far each row's motion reaches (degrees from rest, + and - along the table's axis)");
        double worst = 0;
        String worstRow = "";
        int rows = 0;
        int within10 = 0;
        int mergedOff = 0;
        double toeWorst = 0;
        int toeBones = 0;
        for (Object item : (List<Object>) parsed.get("rows")) {
            Map<String, Object> row = (Map<String, Object>) item;
            if (!(row.get("axes") instanceof Map)) {
                continue;
            }
            for (Map.Entry<String, Object> e : ((Map<String, Object>) row.get("axes")).entrySet()) {
                int node = rig.node(e.getKey());
                List<Object> v = (List<Object>) e.getValue();
                double[] axis = {(Double) v.get(0), (Double) v.get(1), (Double) v.get(2)};
                if (node < 0) {
                    continue;
                }
                for (double push : new double[] {170, -170}) {
                    double t = ownPushed(rig, table, node, axis, push);
                    double g = ownPushed(rig, generic, node, axis, push);
                    double m = ownPushed(rig, merged, node, axis, push);
                    rows++;
                    double d = Math.abs(t - g);
                    within10 += d <= 10 ? 1 : 0;
                    if (String.valueOf(row.get("joint")).startsWith("toes")) {
                        toeWorst = Math.max(toeWorst, d);
                        toeBones++;
                    }
                    mergedOff += Math.abs(t - m) > 0.5 ? 1 : 0;
                    if (d > worst) {
                        worst = d;
                        worstRow = row.get("side") + " " + row.get("joint") + " " + row.get("motion") + " " + e.getKey() + (push > 0 ? " +" : " -");
                    }
                    if (d > 10) {
                        System.out.println(String.format(Locale.ROOT, "  %-2s %-28s %-36s %-14s %s  table %6.1f  generic %6.1f  diff %5.1f", row.get("side"), row.get("joint"),
                            row.get("motion"), e.getKey(), push > 0 ? "+" : "-", t, g, d));
                    }
                }
            }
        }
        System.out.println(String.format(Locale.ROOT, "Riley: %d of %d row motions within 10 deg of her table; the largest difference %.1f deg (%s)", within10, rows,
            worst, worstRow));
        expect("Riley generic: most motions within 10 deg of her table", true, within10 >= rows * 0.8);
        expect("Riley with her table as the override acts as her table on every bone it names", 0, mergedOff);
        // Every toe (the role and its four siblings, per side) gets its own generic hinge: up and down as her table.
        System.out.println(String.format(Locale.ROOT, "Riley: generic toes vs her table: %d toe motions, the largest difference %.1f deg", toeBones, toeWorst));
        expect("Riley generic: all ten toes bend up and down as her table (within 2 deg)", true, toeBones == 20 && toeWorst <= 2);
        NpcRoles roles = NpcRoles.of(rig);
        for (int[] pair : new int[][] {{roles.forearm[0], 0}, {roles.shin[0], 0}, {roles.upperArm[0], 0}, {roles.thigh[0], 0}, {roles.hand[0], 0}, {roles.foot[0], 0}}) {
            expect("Riley generic vs table: same joint type for " + rig.names[pair[0]], table.type(pair[0]), generic.type(pair[0]));
        }
        expect("Riley generic: the hamstring rule by role", roles.shin[0], generic.kneeOf(roles.thigh[0]));
        expect("Riley generic: the arm-raise split by role", true, generic.splitNodes(roles.upperArm[0]) != null && generic.splitNodes(roles.upperArm[0]).length == 3);
        expect("Riley generic: rest pose within the limits", 0, outside(rig, generic));
    }

    private static int outside(GlbRig rig, NpcLimits limits) {
        NpcPose pose = new NpcPose(rig);
        int moved = 0;
        for (int n = 0; n < rig.nodeCount(); n++) {
            moved += limits.clamp(pose, n) ? 1 : 0;
        }
        return moved;
    }

    // ---- helpers ----

    // Degrees the bone stays turned from rest after turning by push degrees about a world axis and being clamped.
    private static double pushed(GlbRig rig, NpcLimits limits, int node, double[] worldAxis, double push) {
        NpcPose pose = new NpcPose(rig);
        pose.turnInWorld(node, NpcTestMotion.unit(worldAxis), Math.toRadians(push));
        limits.clamp(pose, node);
        return NpcLimitsCheck.fromRest(pose, node);
    }

    // The same about an axis in the bone's own rest frame, signed along it.
    private static double ownPushed(GlbRig rig, NpcLimits limits, int node, double[] axis, double push) {
        NpcPose pose = new NpcPose(rig);
        double[] unit = NpcTestMotion.unit(axis);
        NpcLimitsCheck.turnOwn(pose, node, unit, push);
        limits.clamp(pose, node);
        double[] rest = {rig.restR[node * 4], rig.restR[node * 4 + 1], rig.restR[node * 4 + 2], rig.restR[node * 4 + 3]};
        double[] rel = NpcPose.multiply(NpcPose.conjugate(rest), pose.rotation(node));
        if (rel[3] < 0) {
            rel = new double[] {-rel[0], -rel[1], -rel[2], -rel[3]};
        }
        return NpcLimits.twistDegrees(rel, unit);
    }

    private static double bend(NpcRestFrame f, int a, int b, int c) {
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(f.direction(a, b), f.direction(b, c))))));
    }

    private static double angleFrom(NpcRestFrame f, int a, int b, double[] towards) {
        double[] d = f.direction(a, b);
        return Math.toDegrees(Math.atan2(NpcIk.dot(d, towards), -NpcIk.dot(d, f.up)));
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static void report(String line) {
        System.out.println(line);
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (want == null ? got != null : !want.equals(got)) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
