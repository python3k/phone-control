package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// The NPC animation API's pure parts: joint limits (NpcLimits), pose corrective drivers (NpcCorrectives), look-at and
// two-bone reach (NpcIk), the animator's commands with undo, redo, reset, locks and saved poses (NpcAnimator), Riley's
// joint range and driver tables, and source checks for the protocol route, the viewer screen and the client.
public final class NpcApiCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");
    private static final Path DATA = Paths.get("/mnt/sdcard/3d-models/riley/skeleton_test/data");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        limits();
        correctives();
        ik();
        animator();
        riley();
        sources();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // root, head (up), a right arm hanging down (upper arm, forearm, wrist), one morph "cor_elbow" and one "smile".
    static GlbRig body() {
        String[] names = {"root", "head", "upperarm01.R", "lowerarm01.R", "wrist.R"};
        int[] parents = {-1, 0, 0, 2, 3};
        float[] t = {0, 1, 0, 0, 0.6f, 0, -0.2f, 0.5f, 0, 0, -0.3f, 0, 0, -0.3f, 0};
        float[] r = new float[20];
        float[] s = new float[15];
        for (int n = 0; n < 5; n++) {
            r[n * 4 + 3] = 1;
            s[n * 3] = 1;
            s[n * 3 + 1] = 1;
            s[n * 3 + 2] = 1;
        }
        float[] inverse = new float[80];
        for (int e = 0; e < 5; e++) {
            for (int i = 0; i < 16; i += 5) {
                inverse[e * 16 + i] = 1;
            }
        }
        List<GlbRig.Morph> morphs = Arrays.asList(new GlbRig.Morph("cor_elbow", 0, 1, new float[3]), new GlbRig.Morph("smile", 0, 1, new float[3]));
        return new GlbRig(names, parents, t, r, s, new float[5][], new int[] {0, 1, 2, 3, 4}, inverse, null, 5, new short[4], new float[] {1, 0, 0, 0},
            null, morphs, new float[2], new int[] {-1, -1, -1, -1, -1}, new int[5], Collections.<GlbClip>emptyList());
    }

    private static void limits() {
        GlbRig rig = body();
        String table = "{\"rows\":["
            + "{\"joint\":\"elbow\",\"motion\":\"flexion\",\"range_deg\":[-10,90],\"bind_offset_deg\":0,\"axes\":{\"lowerarm01.R\":[0,0,1]},\"note\":\"hinge\"},"
            + "{\"joint\":\"forearm\",\"motion\":\"pronation\",\"range_deg\":[-40,40],\"axes\":{\"lowerarm01.R\":[0,1,0],\"wrist.R\":[0,1,0]},"
            + "\"note\":\"twist about own Y, spread\"},"
            + "{\"joint\":\"shoulder\",\"motion\":\"flexion\",\"range_deg\":[-60,120],\"axes\":{\"upperarm01.R\":[1,0,0]},\"note\":\"\"},"
            + "{\"joint\":\"shoulder\",\"motion\":\"extension\",\"range_deg\":[-60,120],\"axes\":{\"upperarm01.R\":[-0.6,0,-0.8]},\"note\":\"\"},"
            + "{\"joint\":\"shoulder\",\"motion\":\"abduction\",\"range_deg\":[-30,90],\"axes\":{\"upperarm01.R\":[0,0,1]},\"note\":\"\"},"
            + "{\"joint\":\"shoulder\",\"motion\":\"adduction\",\"range_deg\":[-30,90],\"axes\":{\"upperarm01.R\":[0,0,-1]},\"note\":\"\"},"
            + "{\"joint\":\"finger\",\"range_deg\":[[0,90],[0,80]],\"axes\":{\"finger3-1.R\":[1,0,0]}}]}";
        NpcLimits limits = NpcLimits.parse(rig, table);
        expect("limits: six rows used (the finger row names no bone of this rig)", 6, limits.rows);
        expect("limits: the forearm twists by its share, 20 each way", "-20.0 20.0", limits.joint(3).twistMin + " " + limits.joint(3).twistMax);
        expect("limits: the elbow is a hinge, two directions", 2, limits.joint(3).directions.size());
        expect("limits: the shoulder has four directions (extension on its own axis, not flexion's)", 4, limits.joint(2).directions.size());
        expect("limits: a bone without rows is locked once a table is read", "true true", limits.fixed(1) + " " + limits.fixed(0));
        expect("limits: without a table every bone is free", false, NpcLimits.none(rig).limits(1));
        NpcPose pose = new NpcPose(rig);
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(120)));
        expect("limits: 120 degrees is clamped", true, limits.clamp(pose, 3));
        expect("limits: back to 90", "90.0", String.format(Locale.ROOT, "%.1f", NpcLimits.twistDegrees(pose.rotation(3), new double[] {0, 0, 1})));
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(-30)));
        limits.clamp(pose, 3);
        expect("limits: -30 degrees comes back to -10", "-10.0", String.format(Locale.ROOT, "%.1f", NpcLimits.twistDegrees(pose.rotation(3), new double[] {0, 0, 1})));
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(45)));
        expect("limits: 45 degrees stays", false, limits.clamp(pose, 3));
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {1, 0, 0}, Math.toRadians(30)));
        expect("limits: a sideways elbow is turned back", true, limits.clamp(pose, 3));
        expect("limits: no sideways bend left", "0.0", String.format(Locale.ROOT, "%.1f", Math.abs(NpcLimits.twistDegrees(pose.rotation(3), new double[] {1, 0, 0}))));
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {0, 1, 0}, Math.toRadians(60)));
        limits.clamp(pose, 3);
        expect("limits: the forearm twist stops at its share", "20.0", String.format(Locale.ROOT, "%.1f", NpcLimits.twistDegrees(pose.rotation(3), new double[] {0, 1, 0})));
        setRotation(pose, 1, NpcPose.axisAngle(new double[] {0, 1, 0}, Math.toRadians(30)));
        expect("limits: a locked bone goes back to rest", "true 1.0000", limits.clamp(pose, 1) + " " + String.format(Locale.ROOT, "%.4f", pose.rotation(1)[3]));
        setRotation(pose, 2, NpcPose.axisAngle(new double[] {1, 0, 0}, Math.toRadians(110)));
        expect("limits: shoulder flexion alone within its range stays", false, limits.clamp(pose, 2));
        setRotation(pose, 2, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(85)));
        expect("limits: shoulder abduction alone within its range stays", false, limits.clamp(pose, 2));
        double[] both = {0.9 * 120, 0, 0.9 * 90};
        double size = NpcIk.length(both);
        setRotation(pose, 2, NpcPose.axisAngle(new double[] {both[0] / size, 0, both[2] / size}, Math.toRadians(size)));
        expect("limits: 90 % of flexion and 90 % of abduction at once is cut back", true, limits.clamp(pose, 2));
        double[] st = limits.swingTwist(pose, 2);
        expect("limits: onto the ellipse through both", "1.00", String.format(Locale.ROOT, "%.2f", Math.hypot(st[0] / 120, st[2] / 90)));
        setRotation(pose, 2, NpcPose.axisAngle(new double[] {-0.6, 0, -0.8}, Math.toRadians(70)));
        limits.clamp(pose, 2);
        expect("limits: extension on its own axis stops at 60", "60.0", String.format(Locale.ROOT, "%.1f", NpcIk.length(Arrays.copyOf(limits.swingTwist(pose, 2), 3))));
        expect("limits: twist of a quarter turn", "90.0", String.format(Locale.ROOT, "%.1f",
            NpcLimits.twistDegrees(NpcPose.axisAngle(new double[] {1, 0, 0}, Math.PI / 2), new double[] {1, 0, 0})));
        try {
            NpcLimits.parse(rig, "{\"drivers\":[]}");
            expect("limits: a driver table is refused", true, false);
        } catch (IllegalArgumentException refused) {
            expect("limits: a driver table is refused", true, refused.getMessage().contains("rows"));
        }
    }

    private static void correctives() {
        GlbRig rig = body();
        String table = "{\"drivers\":[{\"morph\":\"cor_elbow\",\"input\":{\"type\":\"swing_about_axis\",\"bone\":\"lowerarm01.R\",\"axis_local\":[0,0,1],"
            + "\"bind_offset_deg\":0},\"curve_deg_to_weight\":[[0,0],[90,1]]},"
            + "{\"morph\":\"smile\",\"input\":{\"type\":\"angle_between_axes\",\"a\":[\"upperarm01.R\",\"+Y\"],\"b\":[\"root\",\"-Y\"]},"
            + "\"curve_deg_to_weight\":[[90,0],[180,1]]},"
            + "{\"morph\":\"cor_missing\",\"input\":{\"type\":\"swing_about_axis\",\"bone\":\"head\",\"axis_local\":[1,0,0]},\"curve_deg_to_weight\":[[0,0],[1,1]]}]}";
        NpcCorrectives drivers = NpcCorrectives.parse(rig, table);
        expect("correctives: two drivers used", 2, drivers.count());
        expect("correctives: the missing morph skipped", 1, drivers.skipped);
        double[][] curve = {{54, 0}, {90, 1}, {120, 0}};
        expect("correctives: below the curve", "0.00", String.format(Locale.ROOT, "%.2f", NpcCorrectives.weight(curve, 10)));
        expect("correctives: rising", "0.50", String.format(Locale.ROOT, "%.2f", NpcCorrectives.weight(curve, 72)));
        expect("correctives: peak", "1.00", String.format(Locale.ROOT, "%.2f", NpcCorrectives.weight(curve, 90)));
        expect("correctives: falling", "0.50", String.format(Locale.ROOT, "%.2f", NpcCorrectives.weight(curve, 105)));
        expect("correctives: held after", "0.00", String.format(Locale.ROOT, "%.2f", NpcCorrectives.weight(curve, 170)));
        NpcPose pose = new NpcPose(rig);
        setRotation(pose, 3, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(45)));
        setRotation(pose, 2, NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(45)));
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        drivers.drive(pose, world);
        expect("correctives: the elbow at 45 degrees drives half", "0.50", String.format(Locale.ROOT, "%.2f", pose.weights[0]));
        expect("correctives: the bone axis 135 degrees from the root's down axis", "0.50", String.format(Locale.ROOT, "%.2f", pose.weights[1]));
        expect("correctives: axis words", "[0.0, -1.0, 0.0]", Arrays.toString(NpcCorrectives.ownAxis("-Y")));
    }

    private static void ik() {
        GlbRig rig = body();
        NpcLimits free = NpcLimits.none(rig);
        NpcPose pose = new NpcPose(rig);
        float[] world = rig.worlds(pose, new float[rig.nodeCount() * 16]);
        double[] head = NpcIk.position(world, 1);
        NpcIk.aim(pose, new int[] {1}, new double[] {0, 0, 1}, new double[] {head[0] + 1, head[1], head[2]}, 1, free, null);
        double[] front = NpcPose.rotate(pose.worldRotation(1), new double[] {0, 0, 1});
        expect("look-at: the head turns to face +x", "1.00 0.00 0.00", String.format(Locale.ROOT, "%.2f %.2f %.2f", front[0], front[1], Math.abs(front[2])));
        pose.rest();
        NpcIk.aim(pose, new int[] {1}, new double[] {0, 0, 1}, new double[] {head[0] + 1, head[1], head[2]}, 0.5, free, null);
        front = NpcPose.rotate(pose.worldRotation(1), new double[] {0, 0, 1});
        expect("look-at: half weight turns halfway", "45", String.format(Locale.ROOT, "%.0f", Math.toDegrees(Math.atan2(front[0], front[2]))));
        pose.rest();
        double[] target = {-0.2 + 0.25, 1.5 - 0.3, 0.2};
        boolean reached = NpcIk.reach(pose, 2, 3, 4, target, 1, free, null);
        world = rig.worlds(pose, world);
        double[] hand = NpcIk.position(world, 4);
        expect("reach: the hand gets there", true, reached && NpcIk.length(NpcIk.minus(hand, target)) < 0.005);
        pose.rest();
        boolean[] locked = new boolean[rig.nodeCount()];
        locked[2] = true;
        locked[3] = true;
        expect("reach: locked joints do not move", false, NpcIk.reach(pose, 2, 3, 4, target, 1, free, locked));
        expect("reach: the locked arm stays at rest", "0.000", String.format(Locale.ROOT, "%.3f", Math.abs(pose.r[2 * 4]) + Math.abs(pose.r[3 * 4 + 2])));
        pose.rest();
        double[] far = {3, 1, 0};
        NpcIk.reach(pose, 2, 3, 4, far, 1, free, null);
        world = rig.worlds(pose, world);
        double[] dir = NpcTestMotion.unit(NpcIk.minus(NpcIk.position(world, 4), NpcIk.position(world, 2)));
        expect("reach: out of reach, the arm points at it straight", true, dir[0] > 0.97);
    }

    private static NpcMotion turning() {
        return new NpcMotion() {
            @Override
            public String name() {
                return "bend";
            }

            @Override
            public double duration() {
                return 1;
            }

            @Override
            public void pose(double seconds, NpcPose out) {
                double[] q = NpcPose.axisAngle(new double[] {0, 0, 1}, Math.toRadians(60));
                setRotation(out, 3, q);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static void animator() throws IOException {
        GlbRig rig = body();
        List<NpcMotion> motions = new ArrayList<>(Arrays.asList(NpcMotion.REST, turning()));
        NpcAnimator a = new NpcAnimator(rig, motions);
        a.step(0.016);
        NpcAnimator.Result state = a.run("state");
        expect("animator: state ok", true, state.ok);
        Map<String, Object> json = (Map<String, Object>) JsonText.parse("{" + state.json + "}");
        expect("animator: state is JSON and names what plays", "rest", String.valueOf(json.get("playing")).toLowerCase(Locale.ROOT));
        NpcMotion idle = named("Idle");
        NpcMotion wave = named("wave");
        expect("start: the clip named idle, not the first", 1, NpcAnimator.startIndex(Arrays.asList(wave, idle, new NpcTestMotion(rig), NpcMotion.REST)));
        expect("start: without idle, standing still (not the test motion)", 2, NpcAnimator.startIndex(Arrays.asList(wave, new NpcTestMotion(rig), NpcMotion.REST)));
        NpcAnimator waving = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(new NpcTestMotion(rig), NpcMotion.REST)));
        waving.step(0.016);
        expect("start: a file without clips opens standing still", "rest",
            String.valueOf(((Map<String, Object>) JsonText.parse("{" + waving.run("state").json + "}")).get("playing")).toLowerCase(Locale.ROOT));
        expect("start: the viewer's tap ring begins after the start motion", true,
            source("src/local/pcphone/NpcView.java").contains("loaded.next = Math.max(0, start);"));
        expect("animator: unknown clip refused", false, a.run("play nothing").ok);
        expect("animator: unknown verb refused", false, a.run("dance").ok);
        expect("animator: bad number refused", false, a.run("pose head x 0 0").ok);
        expect("animator: nothing to undo yet", false, a.run("undo").ok);
        expect("animator: pose ok", true, a.run("pose lowerarm01.R 0 0 45 fade 0").ok);
        a.step(0.016);
        expect("animator: the pose shows", "45", angleZ(a.shown(), 3));
        expect("animator: undo ok", true, a.run("undo").ok);
        a.step(0.016);
        expect("animator: undo takes the pose away", "0", angleZ(a.shown(), 3));
        expect("animator: redo ok", true, a.run("redo").ok);
        a.step(0.016);
        expect("animator: redo brings it back", "45", angleZ(a.shown(), 3));
        expect("animator: reset ok", true, a.run("reset fade 0").ok);
        a.step(0.016);
        a.step(0.016);
        expect("animator: reset hands the arm back to the clip", "0", angleZ(a.shown(), 3));
        expect("animator: reset is undoable", true, a.run("undo").ok);
        a.step(0.016);
        expect("animator: undo of the reset", "45", angleZ(a.shown(), 3));
        a.run("reset fade 0");
        a.step(0.016);
        expect("animator: lock ok", true, a.run("lock lowerarm01.R").ok);
        expect("animator: play a clip", true, a.run("play bend fade 0").ok);
        a.step(0.016);
        expect("animator: a locked joint does not follow the clip", "0", angleZ(a.shown(), 3));
        a.run("unlock all");
        a.step(0.016);
        expect("animator: unlocked, it follows", "60", angleZ(a.shown(), 3));
        a.run("save-pose bent");
        expect("animator: saved poses are clips", true, a.run("play pose:bent fade 0").ok);
        a.step(0.016);
        expect("animator: the saved pose plays", "60", angleZ(a.shown(), 3));
        NpcAnimator again = new NpcAnimator(rig, motions);
        again.loadSaved(a.savedJson());
        expect("animator: saved poses come back", true, again.motion("pose:bent") != null);
        expect("animator: bad pose name refused", false, a.run("save-pose ../x").ok);
        expect("animator: expression ok", true, a.run("expression smile 0.8 fade 0").ok);
        a.step(0.016);
        expect("animator: the expression shows", "0.80", String.format(Locale.ROOT, "%.2f", a.shown().weights[1]));
        expect("animator: weight above 1 refused", false, a.run("expression smile 2").ok);
        expect("animator: unknown expression refused", false, a.run("expression frown 1").ok);
        a.run("expression smile off fade 0");
        a.step(0.016);
        a.step(0.016);
        expect("animator: expression off", "0.00", String.format(Locale.ROOT, "%.2f", a.shown().weights[1]));
        expect("animator: no left arm", false, a.run("reach left 0 1 0.3").ok);
        a.run("play rest fade 0");
        a.view(GlbReader.identity(), new double[] {0, 0, 1});
        expect("animator: reach right ok", true, a.run("reach right 0.05 1.2 0.2 fade 0").ok);
        a.step(0.016);
        a.step(0.016);
        Map<String, Object> after = (Map<String, Object>) JsonText.parse("{" + a.run("state").json + "}");
        Map<String, Object> reach = (Map<String, Object>) ((Map<String, Object>) after.get("reach")).get("right");
        expect("animator: the reach reports reached", true, reach.get("reached"));
        expect("animator: look-at camera ok", true, a.run("look-at camera fade 0").ok);
        a.step(0.016);
        expect("animator: still moving while it looks at the camera", true, a.moving());
        expect("animator: state names the camera", "camera", ((Map<String, Object>) JsonText.parse("{" + a.run("state").json + "}")).get("look_at"));
        expect("animator: joints filtered", true, a.run("joints arm").json.contains("upperarm01.R") && !a.run("joints arm").json.contains("\"head\""));
        expect("animator: blend ok", true, a.run("blend bend 0.5").ok);
        expect("animator: blend weight checked", false, a.run("blend bend 3").ok);
        expect("animator: clips listed", true, a.run("clips").json.contains("pose:bent"));
        int[] commands = {0};
        a.submit(() -> commands[0]++);
        a.step(0.016);
        expect("animator: queued work runs on the next step", 1, commands[0]);
    }

    private static void riley() throws IOException {
        if (!Files.exists(RILEY) || !Files.exists(DATA.resolve("joint_ranges.json"))) {
            System.out.println("skipped: no Riley or no skeleton data");
            return;
        }
        byte[] bytes = Files.readAllBytes(RILEY);
        GlbRig rig = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb.rig;
        NpcLimits limits = NpcLimits.parse(rig, new String(Files.readAllBytes(DATA.resolve("joint_ranges.json")), StandardCharsets.UTF_8));
        int limited = 0;
        int restMoved = 0;
        NpcPose pose = new NpcPose(rig);
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (limits.limits(n)) {
                limited++;
                if (limits.clamp(pose, n)) {
                    restMoved++;
                }
            }
        }
        System.out.println(String.format(Locale.ROOT, "Riley limits: %d rows used, %d bones limited, %d moved at rest", limits.rows, limited, restMoved));
        expect("Riley limits: most rows used", true, limits.rows > 40);
        expect("Riley limits: the rest pose is within the limits", 0, restMoved);
        NpcCorrectives drivers = NpcCorrectives.parse(rig, new String(Files.readAllBytes(DATA.resolve("corrective_drivers.json")), StandardCharsets.UTF_8));
        System.out.println(String.format(Locale.ROOT, "Riley correctives: %d used, %d skipped (morphs this file lacks)", drivers.count(), drivers.skipped));
        String driverText = new String(Files.readAllBytes(DATA.resolve("corrective_drivers.json")), StandardCharsets.UTF_8);
        Object driverList = ((Map<?, ?>) JsonText.parse(driverText.trim())).get("drivers");
        expect("Riley correctives: every driver in the file read", driverList instanceof List ? ((List<?>) driverList).size() : -1, drivers.count() + drivers.skipped);
        List<NpcMotion> motions = new ArrayList<>(Arrays.asList(new NpcTestMotion(rig), NpcMotion.REST));
        NpcAnimator a = new NpcAnimator(rig, motions);
        a.limits(limits);
        a.correctives(drivers);
        a.view(NpcView.figureToGlb(GlbReader.identity()), new double[] {0, 0, 1});
        expect("Riley: look-at camera", true, a.run("look-at camera fade 0").ok);
        expect("Riley: reach left", true, a.run("reach left 0.15 0.75 0.2 fade 0").ok);
        expect("Riley: pose the head beyond its range", true, a.run("pose head 0 170 0 fade 0").ok);
        long start = System.nanoTime();
        for (int i = 0; i < 30; i++) {
            a.step(1 / 30.0);
        }
        double ms = (System.nanoTime() - start) / 1e6 / 30;
        boolean finite = true;
        for (float x : a.player.palette()) {
            finite &= !Float.isNaN(x) && !Float.isInfinite(x);
        }
        System.out.println(String.format(Locale.ROOT, "Riley: one step with look-at, reach, limits and correctives %.2f ms on this JVM", ms));
        expect("Riley: the palette stays finite", true, finite);
        int head = rig.node("head");
        expect("Riley: the head is kept within its limits", false, limits.clamp(a.shown(), head));
    }

    private static void sources() throws IOException {
        String voice = source("src/local/pcphone/VoiceService.java");
        expect("route: animation lines go to NpcAnimCommand before the AR npc commands", true,
            voice.indexOf("NpcAnimCommand.handles(") > 0 && voice.indexOf("NpcAnimCommand.handles(") < voice.indexOf("NpcCommand.handles("));
        expect("route: npc_anim_state reaches every client", true, voice.contains("NpcAnimCommand.broadcaster = this::broadcastRaw"));
        expect("manifest: the viewer screen is declared, not exported", true,
            source("AndroidManifest.xml").contains("android:name=\".NpcViewerActivity\"\n            android:exported=\"false\""));
        String view = source("src/local/pcphone/NpcView.java");
        expect("view: the animator steps on the GL thread", true, view.contains("model.animator.step(seconds)"));
        expect("view: it reports opening and closing", true, view.contains("NpcAnimCommand.opened(") && view.contains("NpcAnimCommand.closed(this)"));
        String client = source("client/pcphone.js");
        expect("client: npc load posts and opens", true, client.contains("function npcLoad()") && client.contains("'npc open ' + hash"));
        expect("client: the hash is the app's SHA-256", true, client.contains("createHash('sha256')"));
        expect("client: animation verbs", true, client.contains("function npcAnimVerbs() {\n  return ['open', 'close', 'state'"));
        expect("command: undo, redo and reset go to the animator only while its target's pose owns them", true,
            source("src/local/pcphone/NpcAnimCommand.java").contains("(SHARED.contains(verb) && NpcTargets.posesOwnEdits(targets.active()))"));
    }

    private static String angleZ(NpcPose pose, int node) {
        return String.format(Locale.ROOT, "%.0f", Math.abs(NpcLimits.twistDegrees(pose.rotation(node), new double[] {0, 0, 1})));
    }

    private static NpcMotion named(String name) {
        return new NpcMotion() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public double duration() {
                return 1;
            }

            @Override
            public void pose(double seconds, NpcPose out) {
            }
        };
    }

    static void setRotation(NpcPose pose, int node, double[] q) {
        for (int i = 0; i < 4; i++) {
            pose.r[node * 4 + i] = (float) q[i];
        }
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
