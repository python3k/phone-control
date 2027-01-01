package local.pcphone;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

// Pose mode's twist and bend gestures through the animator (NpcAnimator.twist, NpcTwistBend): two fingers on the
// forearm and the hand turn the shoulder about the upper arm (within its twist limits) and bend or straighten the elbow;
// on the thigh and the foot the same for hip and knee; two fingers on one part turn the forearm (pronation spread), the
// head or the torso about its own axis; one undo step per gesture. On a skeleton made in code and, when present, a real figure.
public final class NpcTwistBendCheck {

    private static final Path FIGURE = NpcTestFigure.file("latest");
    private static final double[] VIEWER = {0, 0, 1};

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        run("synthetic", NpcSyntheticRig.of(NpcSyntheticRig.MIXAMO).rig);
        if (Files.exists(FIGURE)) {
            byte[] bytes = Files.readAllBytes(FIGURE);
            run("figure", MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb.rig);
        } else {
            System.out.println("figure: skipped");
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

    private static float[] world(NpcAnimator a) {
        a.step(1 / 30.0);
        return a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]);
    }

    private static double angle(double[] u, double[] v) {
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(NpcTestMotion.unit(u), NpcTestMotion.unit(v))))));
    }

    private static double bend(float[] w, int a, int b, int c) {
        return angle(NpcIk.minus(NpcIk.position(w, b), NpcIk.position(w, a)), NpcIk.minus(NpcIk.position(w, c), NpcIk.position(w, b)));
    }

    // How far a bone's side direction (its own x axis in the world) turned about an axis between two poses.
    private static double turnedAbout(float[] before, float[] after, int n, double[] axis) {
        double[] u = {before[n * 16], before[n * 16 + 1], before[n * 16 + 2]};
        double[] v = {after[n * 16], after[n * 16 + 1], after[n * 16 + 2]};
        double[] k = NpcTestMotion.unit(axis);
        double[] pu = NpcIk.minus(u, NpcRestFrame.scale(k, NpcIk.dot(u, k)));
        double[] pv = NpcIk.minus(v, NpcRestFrame.scale(k, NpcIk.dot(v, k)));
        double unsigned = angle(pu, pv);
        return NpcIk.dot(NpcTestMotion.cross(pu, pv), k) >= 0 ? unsigned : -unsigned;
    }

    private static int outside(NpcAnimator a) {
        NpcLimits limits = NpcProfile.limits(a.rig, null);
        int count = 0;
        for (int n = 0; n < a.rig.nodeCount(); n++) {
            if (limits.limits(n) && NpcLimitsCheck.excess(limits, a.shown(), n) > 1) {
                count++;
            }
        }
        return count;
    }

    private static void run(String who, GlbRig rig) {
        NpcRoles roles = NpcRoles.of(rig);
        int s = 0;
        int upper = roles.upperArm[s];
        int fore = roles.forearm[s];
        int hand = roles.hand[s];

        NpcAnimator a = animator(rig);
        float[] rest = world(a);
        double elbowRest = bend(rest, upper, fore, hand);
        a.twist(fore, hand, 0, 0.5, VIEWER);
        float[] bent = world(a);
        double elbowBent = bend(bent, upper, fore, hand);
        a.twist(fore, hand, 0, 1.5, VIEWER);
        double elbowStraighter = bend(world(a), upper, fore, hand);
        a.twistEnd();
        report(String.format(Locale.ROOT, "%s: arm fingers closer by half: the elbow from %.0f to %.0f deg; 1.5 times apart: %.0f deg", who, elbowRest, elbowBent,
            elbowStraighter));
        expect(who + ": fingers closer bend the elbow", true, elbowBent > elbowRest + 60);
        // Each elbow and knee follows the fingers, whichever side its limb is a little bent to at rest (the right arm did
        // not bend at all, the left one half: 2027-01-01).
        int[][] limbs = {{roles.upperArm[0], roles.forearm[0], roles.hand[0]}, {roles.upperArm[1], roles.forearm[1], roles.hand[1]},
            {roles.thigh[0], roles.shin[0], roles.foot[0]}, {roles.thigh[1], roles.shin[1], roles.foot[1]}};
        for (int[] limb : limbs) {
            NpcAnimator p = animator(rig);
            p.limits(NpcProfile.limits(rig, null));
            double first = bend(world(p), limb[0], limb[1], limb[2]);
            double last = first;
            double biggest = 0;
            for (int i = 1; i <= 25; i++) {
                p.twist(limb[1], limb[2], 0, 1 - 0.02 * i, VIEWER);
                double now = bend(world(p), limb[0], limb[1], limb[2]);
                biggest = Math.max(biggest, Math.abs(now - last));
                last = now;
            }
            p.twistEnd();
            report(String.format(Locale.ROOT, "%s: pinched to half, %s bends from %.0f to %.0f deg, %.1f deg a step at most", who, rig.names[limb[1]], first, last, biggest));
            expect(who + ": pinched, " + rig.names[limb[1]] + " bends", true, last > first + 80);
            expect(who + ": pinched, " + rig.names[limb[1]] + " does not jump", true, biggest < 8);
        }
        expect(who + ": fingers apart straighten it", true, elbowStraighter < elbowRest + 1);
        expect(who + ": one undo step for the gesture", true, a.run("undo").ok);
        expect(who + ": undone", true, Math.abs(bend(world(a), upper, fore, hand) - elbowRest) < 1);

        a.twist(fore, hand, 0, 0.6, VIEWER);
        float[] start = world(a);
        a.twistEnd();
        double[] upperAxis = NpcIk.minus(NpcIk.position(start, fore), NpcIk.position(start, upper));
        a.twist(fore, hand, 40, 1, VIEWER);
        float[] twisted = world(a);
        double handMoved = NpcIk.length(NpcIk.minus(NpcIk.position(twisted, hand), NpcIk.position(start, hand)));
        double elbowKept = bend(twisted, upper, fore, hand) - bend(start, upper, fore, hand);
        double upperTurn = turnedAbout(start, twisted, fore, upperAxis);
        a.twist(fore, hand, 170, 1, VIEWER);
        double most = turnedAbout(start, world(a), fore, upperAxis);
        a.twistEnd();
        report(String.format(Locale.ROOT, "%s: arm fingers turned 40 deg: the upper arm (with its twist bones) turned %.0f deg about itself, the hand moved %.1f cm, the elbow changed %.1f deg; "
            + "turned 170 deg: %.0f deg (its twist limit)", who, upperTurn, handMoved * 100, elbowKept, most));
        expect(who + ": the shoulder turns about the upper arm", true, Math.abs(Math.abs(upperTurn) - 40) < 8);
        expect(who + ": with the elbow bent the hand swings round", true, handMoved > 0.02);
        expect(who + ": the twist keeps the elbow's bend", true, Math.abs(elbowKept) < 2);
        expect(who + ": the twist stops at its limit", true, Math.abs(most) < 120);
        expect(who + ": within the joint limits", 0, outside(a));

        a.run("reset fade 0");
        float[] before = world(a);
        double[] foreAxis = NpcIk.minus(NpcIk.position(before, hand), NpcIk.position(before, fore));
        a.twist(fore, fore, 60, 1, VIEWER);
        float[] turned = world(a);
        a.twistEnd();
        double handTurn = turnedAbout(before, turned, hand, foreAxis);
        double elbowStill = NpcIk.length(NpcIk.minus(NpcIk.position(turned, fore), NpcIk.position(before, fore)));
        report(String.format(Locale.ROOT, "%s: two fingers on the forearm turned 60 deg: the hand turned %.0f deg about the forearm (pronation spread), the elbow moved %.2f cm",
            who, handTurn, elbowStill * 100));
        expect(who + ": a forearm turn turns the hand about the forearm", true, Math.abs(Math.abs(handTurn) - 60) < 10);
        expect(who + ": a forearm turn leaves the elbow in place", true, elbowStill < 0.002);

        a.run("reset fade 0");
        before = world(a);
        int head = roles.head;
        double[] up = NpcIk.minus(NpcIk.position(before, head), NpcIk.position(before, roles.neckChain.length > 0 ? roles.neckChain[0] : roles.neck));
        a.twist(head, head, 50, 1, VIEWER);
        double headTurn = turnedAbout(before, world(a), head, up);
        a.twistEnd();
        a.run("reset fade 0");
        before = world(a);
        int chest = roles.spine[roles.spine.length - 1];
        double[] spineAxis = NpcIk.minus(NpcIk.position(before, chest), NpcIk.position(before, roles.hips));
        a.twist(chest, chest, 30, 1, VIEWER);
        double chestTurn = turnedAbout(before, world(a), chest, spineAxis);
        a.twistEnd();
        report(String.format(Locale.ROOT, "%s: two fingers on the head turned 50 deg: the head turned %.0f deg; on the chest 30 deg: the chest turned %.0f deg", who,
            headTurn, chestTurn));
        expect(who + ": the head turns about its own axis", true, Math.abs(Math.abs(headTurn) - 50) < 8);
        expect(who + ": the torso turns about the spine", true, Math.abs(Math.abs(chestTurn) - 30) < 6);
        expect(who + ": the viewer's side sets the sign (counter-clockwise as seen)", true, Math.signum(headTurn) == Math.signum(NpcIk.dot(up, VIEWER) >= 0 ? 1 : -1)
            || Math.abs(NpcIk.dot(NpcTestMotion.unit(up), VIEWER)) < 0.3);

        a.run("reset fade 0");
        int thigh = roles.thigh[s];
        int shin = roles.shin[s];
        int foot = roles.foot[s];
        float[] legRest = world(a);
        double kneeRest = bend(legRest, thigh, shin, foot);
        a.twist(shin, foot, 0, 0.5, VIEWER);
        double kneeBent = bend(world(a), thigh, shin, foot);
        a.twistEnd();
        report(String.format(Locale.ROOT, "%s: leg fingers closer by half: the knee from %.0f to %.0f deg", who, kneeRest, kneeBent));
        expect(who + ": fingers closer bend the knee", true, kneeBent > kneeRest + 60);
        expect(who + ": the knee bends within its limits", 0, outside(a));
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
