package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

// Free poses (NpcFreePose): the root lowered, tilted, turned and shifted with the feet planted (foot locking), a foot
// lifted to a point and a dragged foot let go, full-body IK with contacts (all fours from hands and knees), the floor as
// a limit, a pose timeline (npc sequence) and the hips handle; undo and reset; and the frame cost with contacts. On a
// skeleton made in code (NpcSyntheticRig, with its body fitted) and, when present, on a real figure.
public final class NpcFreePoseCheck {

    private static final Path FIGURE = NpcTestFigure.file("latest");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        NpcSyntheticRig made = NpcSyntheticRig.of(NpcSyntheticRig.MIXAMO);
        NpcBody body = NpcBodyFit.fit(made.rig, made.positions, made.groups);
        run("synthetic", made.rig, body);
        if (Files.exists(FIGURE)) {
            byte[] bytes = Files.readAllBytes(FIGURE);
            GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb;
            frame = NpcTestFigure.frame(model);
            run("figure", model.rig, NpcBodyFit.fit(model.rig, model.mesh));
        } else {
            System.out.println("figure: skipped");
        }
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void run(String who, GlbRig rig, NpcBody body) {
        NpcRoles roles = NpcRoles.of(rig);
        root(who, rig, body, roles);
        footLift(who, rig, body, roles);
        allFours(who, rig, body, roles);
        floor(who, rig, body, roles);
        sequence(who, rig, body, roles);
        hipsHandle(who, rig, body, roles);
        undoReset(who, rig, body, roles);
    }

    // The figure's frame in its file (the made skeleton's is the identity): commands take figure heights, the checks below
    // measure in the file's units.
    private static float[] frame = GlbReader.identity();

    private static double share(double glb) {
        return glb / frame[5];
    }

    private static NpcAnimator animator(GlbRig rig, NpcBody body) {
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.body(body);
        a.view(frame, new double[] {0, 0, 1});
        a.step(1 / 30.0);
        return a;
    }

    private static void steps(NpcAnimator a, int frames) {
        for (int i = 0; i < frames; i++) {
            a.step(1 / 30.0);
        }
    }

    private static double[] at(NpcAnimator a, int node) {
        return NpcIk.position(a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]), node);
    }

    private static double height(NpcAnimator a) {
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        float[] w = a.rig.worlds(new NpcPose(a.rig), new float[a.rig.nodeCount() * 16]);
        for (int n = 0; n < a.rig.nodeCount(); n++) {
            low = Math.min(low, w[n * 16 + 13]);
            high = Math.max(high, w[n * 16 + 13]);
        }
        return high - low;
    }

    private static double distance(double[] p, double[] q) {
        return NpcIk.length(NpcIk.minus(p, q));
    }

    // Along the floor only (a planted foot may lift its heel and rest on its ball).
    private static double along(double[] p, double[] q) {
        return Math.hypot(p[0] - q[0], p[2] - q[2]);
    }

    // Bones the limits would move now (0: every bone within its limits).
    private static int outside(NpcAnimator a) {
        NpcPose copy = new NpcPose(a.rig);
        copy.set(a.shown());
        NpcLimits limits = NpcProfile.limits(a.rig, null);
        int moved = 0;
        NpcRoles roles = NpcRoles.of(a.rig);
        for (int n = 0; n < a.rig.nodeCount(); n++) {
            if (n != roles.hips && limits.limits(n) && !limits.fixed(n) && NpcLimitsCheck.excess(limits, copy, n) > 1) {
                moved++;
            }
        }
        return moved;
    }

    private static double kneeBend(NpcAnimator a, NpcRoles roles, int s) {
        double[] h = at(a, roles.thigh[s]);
        double[] k = at(a, roles.shin[s]);
        double[] f = at(a, roles.foot[s]);
        double[] u = NpcTestMotion.unit(NpcIk.minus(k, h));
        double[] l = NpcTestMotion.unit(NpcIk.minus(f, k));
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(u, l)))));
    }

    private static void root(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double[] footL = at(a, roles.foot[0]);
        double[] footR = at(a, roles.foot[1]);
        double[] hips = at(a, roles.hips);
        double[] head = at(a, roles.head);
        expect(who + ": npc root lower answers", true, a.run(String.format(Locale.ROOT, "root lower %.4f fade 0.2", share(0.2 * tall))).ok);
        steps(a, 30);
        double drop = hips[1] - at(a, roles.hips)[1];
        double feet = Math.max(along(footL, at(a, roles.foot[0])), along(footR, at(a, roles.foot[1])));
        report(who + ": root lowered " + f2(drop / tall) + " of the height; the planted feet slid " + f2(feet * 100) + " cm along the floor; knees bent "
            + f1(kneeBend(a, roles, 0)) + " deg");
        expect(who + ": the hips came down", true, drop > 0.15 * tall);
        expect(who + ": the planted feet stayed (foot locking)", true, feet < 0.01 * tall);
        expect(who + ": the knees bent to let the hips down", true, kneeBend(a, roles, 0) > 40);
        expect(who + ": crouched within the joint limits", 0, outside(a));
        a.run("root off fade 0");
        a.run("root tilt 30 fade 0.2");
        steps(a, 30);
        double forward = at(a, roles.head)[2] - head[2];
        feet = Math.max(distance(footL, at(a, roles.foot[0])), along(footR, at(a, roles.foot[1])));
        report(who + ": tilted forward: the head went " + f2(forward / tall) + " of the height forward, the feet moved " + f2(feet * 100) + " cm");
        expect(who + ": tilt brings the head forward", true, forward > 0.1 * tall);
        expect(who + ": the feet stay planted through the tilt", true, feet < 0.02 * tall);
        a.run("root turn 25 fade 0");
        steps(a, 5);
        feet = Math.max(along(footL, at(a, roles.foot[0])), along(footR, at(a, roles.foot[1])));
        expect(who + ": the feet stay planted through a turn", true, feet < 0.03 * tall);
        expect(who + ": the state names the root", true, a.stateJson().contains("\"root\":{\"lower\":"));
        a.run("root off fade 0");
        steps(a, 40);
        double back = distance(hips, at(a, roles.hips));
        report(who + ": root off: the hips are back within " + f2(back * 100) + " cm");
        expect(who + ": root off brings the hips back", true, back < 0.01 * tall);
    }

    private static void footLift(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double[] foot = at(a, roles.foot[0]);
        double[] target = {foot[0] + 0.05 * tall, foot[1] + 0.25 * tall, foot[2] + 0.15 * tall};
        expect(who + ": npc foot lift answers", true, a.run(String.format(Locale.ROOT, "foot left lift %.4f %.4f %.4f fade 0", share(target[0]), share(target[1] - frame[13]), share(target[2]))).ok);
        steps(a, 20);
        double miss = distance(target, at(a, roles.foot[0]));
        report(who + ": the lifted foot reaches its point within " + f2(miss * 100) + " cm");
        expect(who + ": a foot goes where it is lifted to (leg IK)", true, miss < 0.02 * tall);
        a.run("foot right plant");
        expect(who + ": a planted foot shows in the state", true, a.stateJson().contains("\"right-foot\":{\"at\":"));
        a.grab(0, roles.foot[1], at(a, roles.foot[1]));
        expect(who + ": dragging a planted foot lifts it", false, a.stateJson().contains("\"right-foot\":{\"at\":"));
        a.release(0);
    }

    private static void allFours(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double x = 0.1 * tall;
        float[] rest = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        double thigh = distance(NpcIk.position(rest, roles.thigh[0]), NpcIk.position(rest, roles.shin[0]));
        double arm = distance(NpcIk.position(rest, roles.upperArm[0]), NpcIk.position(rest, roles.forearm[0]))
            + distance(NpcIk.position(rest, roles.forearm[0]), NpcIk.position(rest, roles.hand[0]));
        double torso = NpcIk.position(rest, roles.upperArm[0])[1] - NpcIk.position(rest, roles.thigh[0])[1];
        double reachForward = Math.sqrt(Math.max(0, torso * torso - Math.pow(0.85 * arm - thigh, 2)));
        String[] lines = {
            String.format(Locale.ROOT, "contact left-knee %.4f 0 %.4f fade 0.5", share(x), 0.0),
            String.format(Locale.ROOT, "contact right-knee %.4f 0 %.4f fade 0.5", share(-x), 0.0),
            String.format(Locale.ROOT, "contact left-hand %.4f 0 %.4f fade 0.5", share(1.2 * x), share(reachForward)),
            String.format(Locale.ROOT, "contact right-hand %.4f 0 %.4f fade 0.5", share(-1.2 * x), share(reachForward))};
        for (String line : lines) {
            expect(who + ": " + line.split(" ")[1] + " contact answers", true, a.run(line).ok);
        }
        long started = 0;
        long spent = 0;
        int frames = 0;
        for (int i = 0; i < 150; i++) {
            if (i == 100) {
                started = 1;
            }
            long t0 = System.nanoTime();
            a.step(1 / 30.0);
            if (started > 0) {
                spent += System.nanoTime() - t0;
                frames++;
            }
        }
        double worst = 0;
        int[] nodes = {roles.shin[0], roles.shin[1], roles.hand[0], roles.hand[1]};
        String json = a.stateJson();
        for (int i = 0; i < 4; i++) {
            double[] want = new NpcFigureAxes(frame).glb(figureAt(json, NpcContacts.PARTS[i < 2 ? 4 + i : i - 2]));
            double[] got = at(a, nodes[i]);
            double miss = i < 2 ? distance(want, got) : along(want, got);
            worst = Math.max(worst, miss);
        }
        double handLow = Math.max(lowestOf(a, body, NpcBody.HAND, 0), lowestOf(a, body, NpcBody.HAND, 1)) - lowest(animator(rig, body), body);
        double hipsHigh = (at(a, roles.hips)[1] - frame[13]) / tall;
        report(String.format(Locale.ROOT, "%s: all fours from four contacts: the worst part %.1f cm off, hips at %.2f of the height, %.2f ms a frame "
            + "(the whole step with the clip, layers, contacts and collisions, desktop JVM); the hands rest %.1f cm above the floor",
            who, worst * 100, hipsHigh, spent / 1e6 / frames, handLow * 100));
        expect(who + ": all fours: knees on their points, hands over theirs", true, worst < 0.04 * tall);
        expect(who + ": all fours: the hands rest on the floor", true, Math.abs(handLow) < 0.015 * tall);
        expect(who + ": all fours: the hips came down", true, hipsHigh < 0.45);
        expect(who + ": all fours within the joint limits", 0, outside(a));
        expect(who + ": all fours: nothing below the floor", true, lowest(a, body) - lowest(animator(rig, body), body) > -0.01 * tall);
    }

    private static double[] figureAt(String json, String part) {
        int i = json.indexOf("\"" + part + "\":{\"at\":[");
        String rest = json.substring(i + part.length() + 10);
        String[] v = rest.substring(0, rest.indexOf(']')).split(",");
        return new double[] {Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2])};
    }

    // The lowest point of the body (capsules minus radius, else joints), glTF y.
    private static double lowest(NpcAnimator a, NpcBody body) {
        float[] w = a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]);
        double low = Double.MAX_VALUE;
        if (body != null && !body.empty()) {
            double[] ends = new double[body.capsules.size() * 6];
            body.place(w, ends);
            for (int i = 0; i < body.capsules.size(); i++) {
                low = Math.min(low, Math.min(ends[i * 6 + 1], ends[i * 6 + 4]) - body.capsules.get(i).radius);
            }
        }
        return low;
    }

    // The lowest point of one side's capsules of a role (glTF y).
    private static double lowestOf(NpcAnimator a, NpcBody body, int role, int side) {
        float[] w = a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]);
        double[] ends = new double[body.capsules.size() * 6];
        body.place(w, ends);
        double low = Double.MAX_VALUE;
        for (int i = 0; i < body.capsules.size(); i++) {
            if (body.capsules.get(i).role == role && body.capsules.get(i).side == side) {
                low = Math.min(low, Math.min(ends[i * 6 + 1], ends[i * 6 + 4]) - body.capsules.get(i).radius);
            }
        }
        return low;
    }

    private static void floor(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double rest = lowest(a, body);
        a.run("root lower 0.6 fade 0");
        a.run("root tilt 70 fade 0");
        a.run("foot left lift fade 0");
        a.run("foot right lift fade 0");
        steps(a, 30);
        double low = lowest(a, body) - rest;
        report(who + ": lowered and tilted into the floor with free feet: the lowest point " + f2(low * 100) + " cm from where it stands at rest");
        expect(who + ": the floor holds the body (nothing through it)", true, low > -0.01 * tall);
        a.run("floor off");
        steps(a, 5);
        expect(who + ": npc floor off lets it through", true, lowest(a, body) - rest < -0.05 * tall);
    }

    private static void sequence(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double hips = at(a, roles.hips)[1];
        String json = String.format(Locale.ROOT, "{\"keys\": [{\"t\": 0, \"contacts\": {\"left-foot\": \"plant\", \"right-foot\": \"plant\"}},"
            + "{\"t\": 1, \"root\": {\"lower\": %.4f}, \"poses\": {\"leftLowerArm\": [0, 0, 60]}},"
            + "{\"t\": 2, \"root\": {\"lower\": %.4f}, \"poses\": {\"leftLowerArm\": null}}]}", share(0.15 * tall), share(0.05 * tall));
        String line = "sequence " + Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        NpcAnimator.Result answer = a.run(line);
        if (!answer.ok) {
            System.out.println("sequence error: " + answer.error);
        }
        expect(who + ": npc sequence answers", true, answer.ok);
        steps(a, 15);
        double half = hips - at(a, roles.hips)[1];
        steps(a, 15);
        double full = hips - at(a, roles.hips)[1];
        expect(who + ": the timeline eases the root down (half way at 0.5 s)", true, half > 0.05 * tall && half < 0.1 * tall);
        expect(who + ": at its key the root is down", true, Math.abs(full - 0.15 * tall) < 0.02 * tall);
        expect(who + ": the timeline holds the elbow pose by role", true, a.stateJson().contains("\"" + rig.names[roles.forearm[0]] + "\":"));
        steps(a, 40);
        double end = hips - at(a, roles.hips)[1];
        expect(who + ": the last key holds", true, Math.abs(end - 0.05 * tall) < 0.02 * tall);
        expect(who + ": a joint let go fades out of the poses", false, a.stateJson().contains("\"" + rig.names[roles.forearm[0]] + "\":"));
        expect(who + ": a broken timeline is refused", false, a.run("sequence " + Base64.getEncoder().encodeToString("{\"keys\": [{}]}".getBytes(StandardCharsets.UTF_8))).ok);
        expect(who + ": an unknown joint is refused", false,
            a.run("sequence " + Base64.getEncoder().encodeToString("{\"keys\": [{\"t\": 0, \"poses\": {\"tail\": [0,0,0]}}]}".getBytes(StandardCharsets.UTF_8))).ok);
    }

    private static void hipsHandle(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double[] hips = at(a, roles.hips);
        double[] foot = at(a, roles.foot[0]);
        expect(who + ": the hips are a Pose-mode part", true, NpcPoseGestures.grabbable(rig)[roles.hips]);
        a.grab(3, roles.hips, hips);
        a.drag(3, new double[] {hips[0], hips[1] - 0.15 * tall, hips[2]});
        steps(a, 3);
        a.release(3);
        steps(a, 3);
        double drop = hips[1] - at(a, roles.hips)[1];
        report(who + ": the hips dragged down by 0.15 of the height went " + f2(drop / tall) + "; the foot moved " + f2(along(foot, at(a, roles.foot[0])) * 100) + " cm along the floor");
        expect(who + ": dragging the hips moves the root", true, Math.abs(drop - 0.15 * tall) < 0.03 * tall);
        expect(who + ": the feet stay planted while the hips are dragged", true, along(foot, at(a, roles.foot[0])) < 0.01 * tall);
        expect(who + ": one undo puts the root back", true, a.run("undo").ok);
        steps(a, 3);
        expect(who + ": undone", true, distance(hips, at(a, roles.hips)) < 0.005 * tall);
    }

    private static void undoReset(String who, GlbRig rig, NpcBody body, NpcRoles roles) {
        NpcAnimator a = animator(rig, body);
        double tall = height(a);
        double[] hips = at(a, roles.hips);
        a.run("root lower 0.2 fade 0");
        a.run(String.format(Locale.ROOT, "contact left-hand %.4f %.4f %.4f fade 0", share(0.2 * tall), share(0.9 * tall), share(0.3 * tall)));
        steps(a, 10);
        a.run("reset fade 0");
        steps(a, 40);
        expect(who + ": reset lets the contacts go", true, a.stateJson().contains("\"contacts\":{}"));
        expect(who + ": reset brings the root back", true, distance(hips, at(a, roles.hips)) < 0.01 * tall);
        a.run("undo");
        steps(a, 3);
        expect(who + ": undo after reset brings the contact back", true, a.stateJson().contains("\"left-hand\":{\"at\":"));
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String f2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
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
