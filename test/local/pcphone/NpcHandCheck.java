package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

// Hand poses (NpcHandPoses, npc hand): a fist curls every finger joint towards the palm within its limits, point keeps
// the index straight, a weight blends, a fade moves gradually, off and undo give the hand back, a sequence's hands blend
// from one pose to the next; on Mixamo- and VRM-named skeletons made in code and, when present, on Riley.
public final class NpcHandCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        run("mixamo", NpcSyntheticRig.of(NpcSyntheticRig.MIXAMO).rig);
        run("vrm", NpcSyntheticRig.of(NpcSyntheticRig.VRM).rig);
        if (Files.exists(RILEY)) {
            byte[] bytes = Files.readAllBytes(RILEY);
            run("Riley", MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb.rig);
        } else {
            System.out.println("Riley: skipped");
        }
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static NpcAnimator animator(GlbRig rig) {
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.step(1 / 30.0);
        return a;
    }

    private static void steps(NpcAnimator a, int frames) {
        for (int i = 0; i < frames; i++) {
            a.step(1 / 30.0);
        }
    }

    // How far a finger's tip came towards the palm: the angle between the hand's direction and the finger's last bone.
    private static double curl(NpcAnimator a, NpcRoles roles, int side, int finger) {
        float[] w = a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]);
        int[] bones = roles.fingers[side][finger];
        int last = bones[2] >= 0 ? bones[2] : bones[1];
        int tip = -1;
        for (int n = 0; n < a.rig.nodeCount(); n++) {
            if (a.rig.parents[n] == last) {
                tip = n;
            }
        }
        double[] from = NpcIk.position(w, bones[0]);
        double[] to = NpcIk.position(w, tip >= 0 ? tip : last);
        double[] hand = NpcTestMotion.unit(NpcIk.minus(from, NpcIk.position(w, roles.hand[side])));
        double[] bone = NpcTestMotion.unit(NpcIk.minus(to, from));
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(hand, bone)))));
    }

    private static int outside(NpcAnimator a, NpcRoles roles) {
        NpcLimits limits = NpcProfile.limits(a.rig, null);
        int count = 0;
        for (int s = 0; s < 2; s++) {
            for (int[] finger : roles.fingers[s]) {
                for (int n : finger) {
                    if (n >= 0 && NpcLimitsCheck.excess(limits, a.shown(), n) > 1) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static void run(String who, GlbRig rig) {
        NpcRoles roles = NpcRoles.of(rig);
        NpcAnimator a = animator(rig);
        double restIndex = curl(a, roles, 0, 1);
        double restMiddle = curl(a, roles, 0, 2);
        expect(who + ": npc hand left fist answers", true, a.run("hand left fist 1 0").ok);
        steps(a, 2);
        double fistIndex = curl(a, roles, 0, 1);
        double fistLittle = curl(a, roles, 0, 4);
        report(who + String.format(Locale.ROOT, ": fist: the index curls %.0f deg (rest %.0f), the little finger %.0f deg", fistIndex, restIndex, fistLittle));
        expect(who + ": a fist curls the fingers in", true, fistIndex > restIndex + 120 && fistLittle > 120);
        expect(who + ": a fist stays within the finger limits", 0, outside(a, roles));
        expect(who + ": the other hand is untouched", true, Math.abs(curl(a, roles, 1, 1) - restIndex) < 1);
        expect(who + ": the state names the hand pose", true, a.stateJson().contains("\"hands\":{\"left\":{\"fist\":1.00}"));
        a.run("hand left point 1 0");
        steps(a, 2);
        double pointIndex = curl(a, roles, 0, 1);
        double pointMiddle = curl(a, roles, 0, 2);
        expect(who + ": point keeps the index straight and curls the rest", true, Math.abs(pointIndex - restIndex) < 5 && pointMiddle > restMiddle + 120);
        a.run("hand left fist 0.5 0");
        steps(a, 2);
        double half = curl(a, roles, 0, 2);
        report(who + String.format(Locale.ROOT, ": fist at weight 0.5: the middle finger curls %.0f deg", half));
        expect(who + ": a weight blends between the clip and the pose", true, half > restMiddle + 40 && half < restMiddle + 120);
        a.run("hand left off 0");
        steps(a, 2);
        expect(who + ": off gives the hand back to the clip", true, Math.abs(curl(a, roles, 0, 2) - restMiddle) < 1);
        a.run("hand right grip 1 1.0");
        steps(a, 15);
        double fading = curl(a, roles, 1, 2);
        steps(a, 30);
        double done = curl(a, roles, 1, 2);
        expect(who + ": a fade moves gradually", true, fading > restMiddle + 5 && fading < done - 5);
        a.run("undo");
        steps(a, 2);
        expect(who + ": undo takes the grip back", true, Math.abs(curl(a, roles, 1, 2) - restMiddle) < 1);
        expect(who + ": an unknown pose is refused", false, a.run("hand left claw").ok);
        String json = "{\"keys\": [{\"t\": 0, \"hands\": {\"left\": \"open\"}}, {\"t\": 1, \"hands\": {\"left\": \"fist\"}}]}";
        a.run("sequence " + Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8)));
        steps(a, 15);
        double middleWay = curl(a, roles, 0, 2);
        steps(a, 20);
        double end = curl(a, roles, 0, 2);
        report(who + String.format(Locale.ROOT, ": sequence open to fist: the middle finger at half time %.0f deg, at the end %.0f deg", middleWay, end));
        expect(who + ": a sequence blends hand poses over time", true, middleWay > restMiddle + 20 && middleWay < end - 20 && end > restMiddle + 120);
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
