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

// The user's NPC controls, their pure parts: the frame the controls see (NpcScreen), the finger rules of Pose mode
// (NpcPoseGestures: drag on a part, two parts, same limb, one on and one off, nothing in the air, long press to lock, the
// hit radius), the animator's drags (full-body IK with locks, the body never turning, Reset and Undo), a real figure, and source
// checks for the overlay, the prompt bar's route and the icons.
public final class NpcControlsCheck {

    private static final Path FIGURE = NpcTestFigure.file("latest");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        screen();
        gestures();
        nearSide();
        sideView();
        drags();
        realFigure();
        sources();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // glTF to clip space: x as is, y - 0.75, depth = -z / 2 (nearer the viewer, +z, is smaller), on 1000 x 1000 px.
    static NpcScreen flat(GlbRig rig, NpcPose pose) {
        float[] mvp = GlbReader.identity();
        mvp[10] = -0.5f;
        mvp[13] = -0.75f;
        return new NpcScreen(mvp, 1000, 1000, rig.worlds(pose, new float[rig.nodeCount() * 16]));
    }

    private static void screen() {
        GlbRig rig = NpcApiCheck.body();
        NpcScreen s = flat(rig, new NpcPose(rig));
        float[] head = s.node(1);
        expect("screen: the head's pixel", "500 75", String.format(Locale.ROOT, "%.0f %.0f", head[0], head[1]));
        double[] back = s.glb(head[0], head[1], head[2]);
        expect("screen: back to glTF", "0.000 1.600 0.000", String.format(Locale.ROOT, "%.3f %.3f %.3f", back[0], back[1], back[2] + 0.0).replace("-0.000", "0.000"));
        double[] toward = s.towardsViewer();
        expect("screen: the viewer is at +z", "0.0 0.0 1.0", String.format(Locale.ROOT, "%.1f %.1f %.1f", toward[0], toward[1], Math.abs(toward[2]) < 1e-9 ? 0 : toward[2]));
        expect("screen: units per pixel", "0.0020", String.format(Locale.ROOT, "%.4f", s.unitsPerPixel()));
    }

    // Records what the gestures ask for.
    static final class Log implements NpcPoseGestures.Actions {
        final List<String> calls = new ArrayList<>();
        double[] last;

        @Override
        public void grab(int finger, int node, double[] target) {
            calls.add("grab " + finger + " " + node);
            last = target;
        }

        @Override
        public void drag(int finger, double[] target) {
            calls.add("drag " + finger);
            last = target;
        }

        @Override
        public void release(int finger) {
            calls.add("release " + finger);
        }

        @Override
        public void toggleLock(int node) {
            calls.add("lock " + node);
        }

        @Override
        public void hint(String text) {
            calls.add("hint");
        }

        double twistDegrees;
        double twistSpread;

        @Override
        public void grabHolding(int finger, int node, int pin, double[] target) {
            calls.add("hold " + finger + " " + node + " at " + pin);
        }

        @Override
        public void twist(int node, int other, double degrees, double spread, double[] toward) {
            calls.add("twist " + node + " " + other);
            twistDegrees = degrees;
            twistSpread = spread;
        }

        @Override
        public void twistEnd() {
            calls.add("twist end");
        }
    }

    private static void gestures() {
        GlbRig rig = NpcApiCheck.body();
        NpcScreen s = flat(rig, new NpcPose(rig));
        Log log = new Log();
        NpcPoseGestures g = new NpcPoseGestures(rig, 1, log);
        g.frame(s);
        expect("parts: head, arm, forearm and wrist, not the base", "[false, true, true, true, true]", Arrays.toString(g.grabbable));
        float[] wrist = s.node(4);
        float[] lower = s.node(3);
        expect("hit: on the wrist", 4, g.hit(wrist[0] + 20, wrist[1]));
        expect("hit: beyond the 48 dp radius", -1, g.hit(wrist[0] + 60, wrist[1] + 60));
        expect("hit: on the forearm bone near its lower end", 4, g.hit(lower[0] + 5, (lower[1] * 0.3f + wrist[1] * 0.7f)));

        g.down(0, wrist[0], wrist[1], 0);
        g.move(0, wrist[0] + 100, wrist[1], 50);
        expect("drag: grabs the wrist and drags it", "[grab 0 4, drag 0]", log.calls.toString());
        expect("drag: 100 px right is 0.2 units", "0.000 0.900", String.format(Locale.ROOT, "%.3f %.3f", log.last[0], log.last[1]));
        g.up(0, 100);
        expect("drag: let go", "release 0", log.calls.get(log.calls.size() - 1));

        log.calls.clear();
        float[] head = s.node(1);
        g.down(0, head[0], head[1], 1000);
        g.tick(1300);
        expect("long press: not yet at 300 ms", "[]", log.calls.toString());
        g.tick(1510);
        expect("long press: nothing locks while the finger is down", false, log.calls.contains("lock 1"));
        g.up(0, 1700);
        expect("long press: letting go locks the head", true, log.calls.contains("lock 1"));

        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 1800);
        g.tick(2400);
        g.move(0, wrist[0] + 100, wrist[1], 2500);
        g.up(0, 2600);
        expect("held still, then moved: it drags", true, log.calls.contains("grab 0 4") && log.calls.contains("drag 0"));
        expect("held still, then moved: no lock", false, log.calls.contains("lock 4"));

        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 3000);
        g.tick(3600);
        g.down(1, head[0], head[1], 3700);
        g.tick(4400);
        g.move(0, wrist[0] + 100, wrist[1], 4500);
        g.move(1, head[0] + 100, head[1], 4500);
        expect("two fingers placed slowly: both drag", true, log.calls.contains("grab 0 4") && log.calls.contains("grab 1 1"));
        g.up(0, 4600);
        g.up(1, 4600);
        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 5000);
        g.tick(5600);
        g.down(1, head[0], head[1], 5700);
        g.tick(6400);
        g.up(0, 6500);
        g.up(1, 6600);
        expect("two fingers held still and let go: nothing locks", false, log.calls.toString().contains("lock"));

        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 2000);
        g.down(1, lower[0], lower[1], 2010);
        double startAngle = Math.atan2(lower[1] - wrist[1], lower[0] - wrist[0]);
        double radius = Math.hypot(lower[0] - wrist[0], lower[1] - wrist[1]);
        double turned = startAngle - Math.toRadians(30);
        g.move(1, (float) (wrist[0] + radius * Math.cos(turned)), (float) (wrist[1] + radius * Math.sin(turned)), 2050);
        expect("same limb, two parts: a twist of the two (no drag)", "[twist 4 3]", log.calls.toString());
        expect("same limb: turning the pair 30 deg counter-clockwise on screen", "30.0", String.format(Locale.ROOT, "%.1f", log.twistDegrees));
        expect("same limb: the same distance, no bend", "1.00", String.format(Locale.ROOT, "%.2f", log.twistSpread));
        g.move(1, (float) (wrist[0] + radius * 0.5 * Math.cos(turned)), (float) (wrist[1] + radius * 0.5 * Math.sin(turned)), 2060);
        expect("same limb: closer together, spread 0.5", "0.50", String.format(Locale.ROOT, "%.2f", log.twistSpread));
        g.up(1, 2100);
        g.move(0, wrist[0] + 50, wrist[1], 2105);
        g.up(0, 2110);
        expect("same limb: lifting a finger ends it; the other does not drag", "[twist 4 3, twist 4 3, twist end]", log.calls.toString());

        // One finger still on the lower arm's joint, the other moves the wrist: the joint is held, the wrist dragged.
        for (boolean heldFirst : new boolean[] {true, false}) {
            log.calls.clear();
            g.down(heldFirst ? 1 : 0, heldFirst ? lower[0] : wrist[0], heldFirst ? lower[1] : wrist[1], 2120);
            g.tick(2700);
            g.down(heldFirst ? 0 : 1, heldFirst ? wrist[0] : lower[0], heldFirst ? wrist[1] : lower[1], 2710);
            g.move(0, wrist[0] + 10, wrist[1], 2720);
            g.move(0, wrist[0] + 60, wrist[1] + 10, 2730);
            g.move(0, wrist[0] + 90, wrist[1] + 20, 2740);
            g.move(1, lower[0] + 3, lower[1] + 2, 2750);
            g.up(1, 2760);
            g.move(0, wrist[0] + 120, wrist[1] + 20, 2770);
            g.up(0, 2780);
            expect("one still on the lower arm, one moves the wrist: held and dragged, no twist, no lock", "true false false",
                (log.calls.contains("hold 0 4 at 3") && log.calls.contains("drag 0")) + " " + log.calls.toString().contains("twist") + " " + log.calls.toString().contains("lock"));
            expect("lifting either finger lets go once", 1, java.util.Collections.frequency(log.calls, "release 0"));
        }
        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 2800);
        g.down(1, lower[0], lower[1], 2810);
        for (int i = 1; i <= 8; i++) {
            g.move(0, wrist[0] + 8 * i, wrist[1], 2810 + i);
            g.move(1, lower[0] - 8 * i, lower[1], 2810 + i);
        }
        g.up(0, 2900);
        g.up(1, 2901);
        expect("both move: a twist, nothing held", "true false", log.calls.contains("twist 4 3") + " " + log.calls.toString().contains("hold"));

        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 2200);
        g.down(1, wrist[0] + 6, wrist[1] + 6, 2210);
        g.move(1, wrist[0] + 12, wrist[1], 2250);
        g.up(0, 2300);
        g.up(1, 2310);
        expect("one part, two fingers: a turn of that part about its own axis", "[twist 4 4, twist end]", log.calls.toString());

        log.calls.clear();
        g.down(0, wrist[0], wrist[1], 3000);
        g.down(1, 900, 900, 3010);
        g.move(1, 950, 900, 3050);
        expect("one on, one off: the air finger is ignored", "[]", log.calls.toString());
        g.up(1, 3060);
        g.up(0, 3070);

        log.calls.clear();
        g.down(0, wrist[0] - 100, wrist[1], 4000);
        g.down(1, wrist[0] + 100, wrist[1], 4010);
        g.move(1, wrist[0] + 200, wrist[1], 4050);
        g.up(0, 4100);
        expect("two fingers in the air round a part: nothing moves", "[]", log.calls.toString());
        g.up(1, 4110);

        log.calls.clear();
        g.down(0, 50, 950, 5000);
        g.down(1, 150, 950, 5010);
        expect("two fingers in empty air: nothing", "[]", log.calls.toString());
        g.up(0, 5050);
        g.up(1, 5060);
    }

    // root, spine and head up the middle; one hand in front of the torso (z +0.3), one behind it (z -0.3).
    static GlbRig torso() {
        String[] names = {"root", "spine", "head", "armF", "handF", "armB", "handB"};
        int[] parents = {-1, 0, 1, 1, 3, 1, 5};
        float[] t = {0, 1, 0, 0, 0.3f, 0, 0, 0.3f, 0, 0.05f, -0.1f, 0.3f, 0, -0.1f, 0, -0.05f, -0.1f, -0.3f, 0, -0.1f, 0};
        int count = names.length;
        float[] r = new float[count * 4];
        float[] sc = new float[count * 3];
        float[] inverse = new float[count * 16];
        int[] palette = new int[count];
        for (int n = 0; n < count; n++) {
            r[n * 4 + 3] = 1;
            sc[n * 3] = 1;
            sc[n * 3 + 1] = 1;
            sc[n * 3 + 2] = 1;
            palette[n] = n;
            for (int i = 0; i < 16; i += 5) {
                inverse[n * 16 + i] = 1;
            }
        }
        int[] none = new int[count];
        Arrays.fill(none, -1);
        return new GlbRig(names, parents, t, r, sc, new float[count][], palette, inverse, null, count, new short[4], new float[] {1, 0, 0, 0},
            null, java.util.Collections.<GlbRig.Morph>emptyList(), new float[0], none, new int[count], java.util.Collections.<GlbClip>emptyList());
    }

    private static void nearSide() {
        GlbRig rig = torso();
        NpcScreen s = flat(rig, new NpcPose(rig));
        NpcPoseGestures g = new NpcPoseGestures(rig, 1, new Log());
        g.frame(s);
        float[] front = s.node(4);
        float[] back = s.node(6);
        expect("near side: the two hands overlap on screen", true, Math.hypot(front[0] - back[0], front[1] - back[1]) < 60);
        expect("near side: between them, the front hand wins", 4, g.hit((front[0] + back[0]) / 2, front[1]));
        expect("near side: the hand behind the torso cannot be caught", -1, g.hit(back[0] - 10, back[1] + 10));
        expect("near side: hidden behind the torso", true, g.hidden(s, 6, back[0], back[1], back[2]));
        expect("near side: the front hand is not hidden", false, g.hidden(s, 4, front[0], front[1], front[2]));
        expect("near side: torso capsules from the trunk", 1, NpcPoseGestures.torso(rig).length);
        NpcPose turned = new NpcPose(rig);
        NpcApiCheck.setRotation(turned, 0, NpcPose.axisAngle(new double[] {0, 1, 0}, Math.PI));
        NpcScreen around = flat(rig, turned);
        g.frame(around);
        float[] nowBack = around.node(6);
        expect("near side: seen from behind, the other hand is the near one", 6, g.hit(nowBack[0] - 10, nowBack[1] + 10));
    }

    // root and spine; two arms at the sides (x +-0.2), each upper arm, elbow and a short hand (0.08) slightly forward.
    static GlbRig sides() {
        String[] names = {"root", "spine", "head", "upperarm.L", "elbow.L", "hand.L", "upperarm.R", "elbow.R", "hand.R"};
        int[] parents = {-1, 0, 1, 1, 3, 4, 1, 6, 7};
        float[] t = {0, 1, 0, 0, 0.3f, 0, 0, 0.3f, 0, 0.2f, -0.05f, 0, 0, -0.25f, 0, 0, -0.08f, 0.02f, -0.2f, -0.05f, 0, 0, -0.25f, 0, 0, -0.08f, 0.02f};
        int count = names.length;
        float[] r = new float[count * 4];
        float[] sc = new float[count * 3];
        float[] inverse = new float[count * 16];
        int[] palette = new int[count];
        for (int n = 0; n < count; n++) {
            r[n * 4 + 3] = 1;
            sc[n * 3] = 1;
            sc[n * 3 + 1] = 1;
            sc[n * 3 + 2] = 1;
            palette[n] = n;
            for (int i = 0; i < 16; i += 5) {
                inverse[n * 16 + i] = 1;
            }
        }
        int[] none = new int[count];
        Arrays.fill(none, -1);
        return new GlbRig(names, parents, t, r, sc, new float[count][], palette, inverse, null, count, new short[4], new float[] {1, 0, 0, 0},
            null, java.util.Collections.<GlbRig.Morph>emptyList(), new float[0], none, new int[count], java.util.Collections.<GlbClip>emptyList());
    }

    private static void sideView() {
        GlbRig rig = sides();
        NpcPose front = new NpcPose(rig);
        NpcScreen s = flat(rig, front);
        Log log = new Log();
        NpcPoseGestures g = new NpcPoseGestures(rig, 1, log);
        g.frame(s);
        float[] elbow = s.node(7);
        float[] hand = s.node(8);
        expect("tolerance: the hand is 40 px from the elbow and a little nearer", "40 true",
            String.format(Locale.ROOT, "%.0f", Math.hypot(hand[0] - elbow[0], hand[1] - elbow[1])) + " " + (hand[2] < elbow[2]));
        expect("tolerance: the elbow under the finger wins", 7, g.hit(elbow[0], elbow[1]));
        NpcPose side = new NpcPose(rig);
        NpcApiCheck.setRotation(side, 0, NpcPose.axisAngle(new double[] {0, 1, 0}, Math.PI / 2));
        NpcScreen sv = flat(rig, side);
        g.frame(sv);
        float[] nearElbow = sv.node(7);
        float[] farElbow = sv.node(4);
        expect("side view: the far arm lies under the near one", true, Math.hypot(nearElbow[0] - farElbow[0], nearElbow[1] - farElbow[1]) < 2 && farElbow[2] > nearElbow[2]);
        expect("side view: the far arm is behind the torso", true, g.hidden(sv, 4, farElbow[0], farElbow[1], farElbow[2]));
        expect("side view: the near elbow is caught", 7, g.hit(nearElbow[0], nearElbow[1]));
        float[] nearHand = sv.node(8);
        g.down(0, nearHand[0], nearHand[1], 0);
        g.down(1, nearElbow[0], nearElbow[1], 10);
        g.move(1, nearElbow[0] + 40, nearElbow[1], 30);
        g.move(0, nearHand[0] + 40, nearHand[1], 40);
        expect("side view: two fingers on one arm twist it (no drag)", "[twist 8 7, twist 8 7]", log.calls.toString());
        g.up(1, 50);
        g.up(0, 60);
        log.calls.clear();
        g.down(0, nearElbow[0] - 100, nearElbow[1], 100);
        g.down(1, nearElbow[0] + 100, nearElbow[1], 110);
        g.move(1, nearElbow[0] + 180, nearElbow[1], 130);
        expect("side view: two fingers in the air round the elbow do nothing", "[]", log.calls.toString());
        g.up(0, 150);
        g.up(1, 160);
    }

    private static double[] where(NpcAnimator a, int node) {
        float[] world = a.rig.worlds(a.shown(), new float[a.rig.nodeCount() * 16]);
        return NpcIk.position(world, node);
    }

    private static void drags() {
        GlbRig rig = NpcApiCheck.body();
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.step(0.016);
        double[] target = {0.0, 1.1, 0.25};
        expect("drag: grab the wrist", true, a.grab(0, 4, target));
        // The finger took hold far from the wrist: the arm swings there, it does not jump (NpcAnimator.ARM_SPEED).
        for (int i = 0; i < 60; i++) {
            a.step(0.016);
        }
        double[] hand = where(a, 4);
        expect("drag: the wrist follows the finger", true, NpcIk.length(NpcIk.minus(hand, target)) < 0.01);
        expect("drag: the body never turns", "0.000", String.format(Locale.ROOT, "%.3f", Math.abs(a.shown().r[0]) + Math.abs(a.shown().r[1]) + Math.abs(a.shown().r[2])));
        expect("drag: the state names the grabbed part", true, a.stateJson().contains("\"grabbed\":[\"wrist.R\"]"));
        a.release(0);
        a.step(0.016);
        expect("drag: the pose stays after letting go", true, NpcIk.length(NpcIk.minus(where(a, 4), target)) < 0.01);
        expect("drag: one undo puts it back", true, a.run("undo").ok);
        a.step(0.016);
        expect("drag: back at rest", "-0.200 0.900", String.format(Locale.ROOT, "%.3f %.3f", where(a, 4)[0], where(a, 4)[1]));
        a.run("lock lowerarm01.R");
        a.step(0.016);
        expect("drag: a locked part cannot be grabbed", false, a.grab(0, 3, target));
        expect("drag: the wrist below a locked forearm has nothing to turn", true, a.grab(0, 4, target));
        a.step(0.016);
        a.step(0.016);
        expect("drag: so it stays", "-0.200 0.900", String.format(Locale.ROOT, "%.3f %.3f", where(a, 4)[0], where(a, 4)[1]));
        a.release(0);
        expect("reset: ok", true, a.run("reset fade 0").ok);
        a.step(0.016);
        expect("reset: removes the locks", "0", String.valueOf(a.lockedNow.length));
        expect("reset: the base cannot be grabbed", false, a.grab(0, 0, target));
        expect("drag: moving while a finger holds", true, a.grab(0, 4, target) && a.moving());
    }

    private static void realFigure() throws IOException {
        if (!Files.exists(FIGURE)) {
            System.out.println("skipped: no " + FIGURE);
            return;
        }
        byte[] bytes = Files.readAllBytes(FIGURE);
        GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb;
        GlbRig rig = model.rig;
        boolean[] parts = NpcPoseGestures.grabbable(rig);
        int count = 0;
        for (boolean p : parts) {
            count += p ? 1 : 0;
        }
        int wrist = rig.node("wrist.R");
        int root = rig.node("root");
        int spine = rig.node("spine01");
        System.out.println("figure: " + count + " draggable parts");
        expect("figure: the wrist can be dragged, and the hips (her root) as the whole body's handle", true, wrist >= 0 && parts[wrist] && parts[root]
            && root == NpcRoles.of(rig).hips);
        boolean finger = false;
        int fingers = 0;
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (rig.names[n].toLowerCase(Locale.ROOT).contains("finger")) {
                fingers++;
                finger |= parts[n];
            }
        }
        expect("figure: no finger can be grabbed", "false " + true, finger + " " + (fingers > 0));
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.limits(NpcProfile.limits(rig, null));
        a.step(0.016);
        double[] start = where(a, wrist);
        double tall = NpcTestFigure.frame(model)[5];
        double[] far = {start[0] - 0.33 * tall, start[1] + 0.5 * tall, start[2] + 0.17 * tall};
        a.grab(0, wrist, far);
        long began = System.nanoTime();
        for (int i = 0; i < 10; i++) {
            a.step(1 / 30.0);
        }
        double ms = (System.nanoTime() - began) / 1e6 / 10;
        double[] rest = {rig.restR[root * 4], rig.restR[root * 4 + 1], rig.restR[root * 4 + 2], rig.restR[root * 4 + 3]};
        double[] now = a.shown().rotation(root);
        double turned = Math.abs(rest[0] - now[0]) + Math.abs(rest[1] - now[1]) + Math.abs(rest[2] - now[2]) + Math.abs(rest[3] - now[3]);
        expect("figure: pulled beyond reach, the root (the whole body) does not turn", "0.0000", String.format(Locale.ROOT, "%.4f", turned));
        double[] spineRest = {rig.restR[spine * 4], rig.restR[spine * 4 + 1], rig.restR[spine * 4 + 2], rig.restR[spine * 4 + 3]};
        double[] spineNow = a.shown().rotation(spine);
        double bend = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(NpcPose.multiply(spineNow, NpcPose.conjugate(spineRest))[3]))));
        double[] hand = where(a, wrist);
        System.out.println(String.format(Locale.ROOT, "figure drag: hand moved %.3f of %.3f asked, spine01 bent %.1f deg, %.2f ms a step on this JVM",
            NpcIk.length(NpcIk.minus(hand, start)), NpcIk.length(NpcIk.minus(far, start)), bend, ms));
        expect("figure: the hand comes most of the way", true, NpcIk.length(NpcIk.minus(hand, far)) < 0.5 * NpcIk.length(NpcIk.minus(far, start)));
        boolean finite = true;
        for (float x : a.player.palette()) {
            finite &= !Float.isNaN(x) && !Float.isInfinite(x);
        }
        expect("figure: finite palette", true, finite);
    }

    private static void sources() throws IOException {
        String viewer = source("src/local/pcphone/ModelViewer.java");
        expect("viewer: the controls lie over the live view", true, viewer.contains("new NpcControls(context, new NpcControls.Host()") && viewer.contains("live[0].frameListener = controls[0]::onFrame"));
        String controls = source("src/local/pcphone/NpcControls.java");
        expect("controls: a row at the top in the full-screen view, the rail in AR", true, NpcControls.VIEWER.layout == NpcControls.Layout.TOP_ROW
            && NpcControls.AR.layout == NpcControls.Layout.SIDE_RAIL);
        expect("controls: one Pose button on or off, no Camera button", true, !controls.contains("\"Camera\"") && controls.contains("() -> mode(!posing)"));
        expect("controls: with Pose on, a touch in the air goes to the view underneath", true, NpcControls.VIEWER.airIsCamera && !NpcControls.AR.airIsCamera
            && controls.contains("if (look.airIsCamera && event.getActionMasked() == MotionEvent.ACTION_DOWN && inAir(event)) {\n            return false;"));
        expect("controls: Pose, Undo, Reset, Save", true, controls.contains("\"Pose\"") && controls.contains("\"Undo\"")
            && controls.contains("\"Reset\"") && controls.contains("\"Save\""));
        expect("controls: through the npc commands", true, controls.contains("NpcAnimCommand.local(getContext(), host, line,"));
        expect("controls: no AI connected", true, controls.contains("\"No AI connected\""));
        expect("controls: a short vibration on lock", true, controls.contains("performHapticFeedback(HapticFeedbackConstants.LONG_PRESS"));
        expect("controls: no knowledge of the full-screen view", false, controls.contains("NpcView"));
        String voice = source("src/local/pcphone/VoiceService.java");
        expect("prompt: a typed turn to the selected session tagged [npc]", true, voice.contains("static final String NPC_PROMPT_TAG = \"[npc] \";")
            && voice.contains("sendTypedTurn(target, npcPromptTag(intent.getStringExtra(EXTRA_NPC_VIEW)) + text, SessionDirectory.MAIN_CHAT)")
            && voice.contains("return NpcTarget.AR.equals(view) ? NPC_AR_PROMPT_TAG : NPC_PROMPT_TAG;"));
        String glyphs = source("src/local/pcphone/GlyphView.java");
        expect("icons: video camera, pose, save, send", true, glyphs.contains("VIDEO_CAMERA, POSE, SAVE, SEND, UNDO, REDO, RESET }") && glyphs.contains("private void drawPose(Canvas canvas)"));
    }

    private static String source(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
