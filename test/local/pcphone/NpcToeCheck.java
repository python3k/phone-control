package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

// The toe group (NpcToeGroup): in a slow crouch with planted feet the heel comes up and the toes bend up at the ball,
// staying on the floor; the bend moves smoothly (no jump, no jitter frame to frame); a clip alone leaves the toes alone;
// and what it costs a frame. On a skeleton made in code and, when present, on Riley (with the generic profile and with
// her table as the override).
public final class NpcToeCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");
    private static final Path TABLE = Paths.get("/mnt/sdcard/3d-models/riley/skeleton_test/data/joint_ranges.json");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        NpcSyntheticRig made = NpcSyntheticRig.of(NpcSyntheticRig.MIXAMO);
        run("synthetic", made.rig, NpcBodyFit.fit(made.rig, made.positions, made.groups), null);
        if (Files.exists(RILEY)) {
            byte[] bytes = Files.readAllBytes(RILEY);
            GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb;
            NpcBody body = NpcBodyFit.fit(model.rig, model.mesh);
            run("Riley", model.rig, body, null);
            if (Files.exists(TABLE)) {
                run("Riley with her table", model.rig, body, new String(Files.readAllBytes(TABLE), StandardCharsets.UTF_8));
            }
        } else {
            System.out.println("Riley: skipped");
        }
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void run(String who, GlbRig rig, NpcBody body, String table) {
        NpcRoles roles = NpcRoles.of(rig);
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        if (table != null) {
            a.limits(NpcProfile.limits(rig, table));
        }
        a.body(body);
        a.step(1 / 30.0);
        double tall = 0;
        float[] rest = rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]);
        for (int n = 0; n < rig.nodeCount(); n++) {
            tall = Math.max(tall, rest[n * 16 + 13]);
        }
        int toes = roles.toes[0];
        double ballRest = NpcIk.position(rest, toes)[1];
        int tip = -1;
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (rig.parents[n] == toes) {
                tip = n;
            }
        }
        double tipRest = tip >= 0 ? NpcIk.position(rest, tip)[1] : ballRest;
        a.run("root lower 0.3 fade 1.5");
        double previous = 0;
        double previousStep = 0;
        double biggestStep = 0;
        double biggestJerk = 0;
        double most = 0;
        double ballWorst = 0;
        double tipLowest = Double.MAX_VALUE;
        for (int i = 0; i < 150; i++) {
            a.step(1 / 30.0);
            double bend = a.toeBend()[0];
            double step = bend - previous;
            biggestStep = Math.max(biggestStep, Math.abs(step));
            if (i > 0) {
                biggestJerk = Math.max(biggestJerk, Math.abs(step - previousStep));
            }
            previousStep = step;
            previous = bend;
            most = Math.max(most, bend);
            float[] w = rig.worlds(a.shown(), new float[rig.nodeCount() * 16]);
            if (bend > 5) {
                ballWorst = Math.max(ballWorst, Math.abs(NpcIk.position(w, toes)[1] - ballRest));
                tipLowest = Math.min(tipLowest, (tip >= 0 ? NpcIk.position(w, tip)[1] : ballRest) - tipRest);
            }
        }
        report(String.format(Locale.ROOT, "%s: slow crouch: toes bent up to %.1f deg; the biggest change in a frame %.2f deg, the biggest change of that %.2f deg; "
            + "the ball moved %.1f cm, the tip at worst %.1f cm from its rest height", who, most, biggestStep, biggestJerk, ballWorst * 100,
            tipLowest == Double.MAX_VALUE ? 0 : tipLowest * 100));
        expect(who + ": in a deep crouch the toes bend up at the ball", true, most > 10);
        expect(who + ": the bend never jumps (under 3 deg a frame)", true, biggestStep < 3);
        expect(who + ": no jitter (the change per frame changes by under 1 deg)", true, biggestJerk < 1);
        expect(who + ": the ball of the foot stays on the floor", true, ballWorst < 0.015 * tall);
        expect(who + ": the toe tips stay out of the floor", true, tipLowest > -0.01 * tall);
        a.run("root off fade 0.5");
        a.run("contact clear fade 0");
        for (int i = 0; i < 90; i++) {
            a.step(1 / 30.0);
        }
        expect(who + ": standing again, the toes are back", true, a.toeBend()[0] < 0.5);
        NpcToeGroup group = new NpcToeGroup(rig);
        NpcFigureAxes axes = new NpcFigureAxes(GlbReader.identity());
        group.rest(axes);
        NpcPose pose = new NpcPose(rig);
        NpcLimits limits = NpcProfile.limits(rig, table);
        long t0 = System.nanoTime();
        int frames = 2000;
        for (int i = 0; i < frames; i++) {
            group.apply(pose, limits, null, axes, true);
            group.advance(1 / 30.0);
        }
        report(String.format(Locale.ROOT, "%s: the toe group costs %.1f microseconds a frame (desktop JVM on this phone)", who, (System.nanoTime() - t0) / 1e3 / frames));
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
