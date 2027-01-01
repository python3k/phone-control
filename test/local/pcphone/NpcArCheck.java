package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

// The animated NPC in AR, its pure parts: which NPC the npc commands act on (NpcTargets), which placed figure the AR
// controls act on (ArNpcHost.choose), the framing that stands the skinned figure where its still mesh stood (NpcFrame
// against MeshFit and FigureMesh), the AR maths (ArNpcMath: glTF to world, look-at camera from the eyes), the step per
// AR frame (ArNpcMotion), the pose controls' frame under the camera's perspective (NpcScreen: round trip, a plane facing
// the camera, the ray to the camera, scale at depth) and Pose mode's fingers on it (NpcPoseGestures), Riley as an AR
// actor (drag, pinch towards the camera, look at the phone, the step's cost on this JVM), and source checks for the
// shared renderer, the controls, the edit row, the prompt tag, the commands and the client.
public final class NpcArCheck {

    private static final Path RILEY = Paths.get("/mnt/sdcard/3d-models/riley/face/pass6/ship/riley_full_smile.glb");
    private static final ArCameraModel CAMERA = new ArCameraModel(0.78, 1.04, 0.49, 0.51, 640, 480);
    private static final int WIDTH = 1080;
    private static final int HEIGHT = 1440;

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        targets();
        choice();
        framing();
        arMaths();
        motion();
        perspective();
        gestures();
        riley();
        sources();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // A stand-in target.
    private static final class Fake implements NpcTarget {
        final String view;
        boolean posing;
        int wakes;
        final NpcAnimator animator = new NpcAnimator(NpcApiCheck.body(), new ArrayList<>(Collections.singletonList(NpcMotion.REST)));

        Fake(String view) {
            this.view = view;
        }

        @Override
        public String view() {
            return view;
        }

        @Override
        public NpcAnimator animator() {
            return animator;
        }

        @Override
        public void wake() {
            wakes++;
        }

        @Override
        public String model() {
            return view + "-model";
        }

        @Override
        public String label() {
            return view;
        }

        @Override
        public boolean posesOwnEdits() {
            return VIEWER.equals(view) || posing;
        }
    }

    private static void targets() {
        NpcTargets t = new NpcTargets();
        expect("targets: none at first", null, t.active());
        expect("targets: none available", "", t.available());
        Fake ar = new Fake(NpcTarget.AR);
        t.ar(ar);
        expect("targets: the AR figure alone is the target", ar, t.active());
        Fake viewer = new Fake(NpcTarget.VIEWER);
        t.viewerOpened(viewer);
        expect("targets: opening the viewer makes it the target", viewer, t.active());
        expect("targets: both available", "viewer,ar", t.available());
        expect("targets: npc target ar", true, t.prefer(NpcTarget.AR));
        expect("targets: then AR", ar, t.active());
        expect("targets: an unknown word is refused", false, t.prefer("phone"));
        expect("targets: and changes nothing", ar, t.active());
        t.ar(null);
        expect("targets: AR gone, the viewer takes over", viewer, t.active());
        expect("targets: a stale viewer close is ignored", false, t.viewerClosed(new Fake(NpcTarget.VIEWER)));
        expect("targets: the viewer closes", true, t.viewerClosed(viewer));
        expect("targets: none left", null, t.active());
        t.ar(ar);
        expect("targets: AR back, preferred again", ar, t.active());
        expect("edits: the viewer's pose always owns undo, redo and reset", true, viewer.posesOwnEdits());
        expect("edits: AR in Camera mode: the placement", false, NpcTargets.posesOwnEdits(ar));
        ar.posing = true;
        expect("edits: AR in Pose mode: the pose", true, NpcTargets.posesOwnEdits(ar));
        expect("edits: no target, no pose", false, NpcTargets.posesOwnEdits(null));
    }

    private static void choice() {
        java.util.function.LongPredicate animated = id -> id == 3 || id == 5;
        expect("choice: the adjustable figure when it is animated", 5L, ArNpcHost.choose(animated, 5, 3, 7));
        expect("choice: else the one chosen before", 3L, ArNpcHost.choose(animated, 2, 3, 5));
        expect("choice: else the one placed last", 5L, ArNpcHost.choose(animated, 0, 4, 5));
        expect("choice: none animated", 0L, ArNpcHost.choose(animated, 1, 2, 4));
    }

    // NpcFrame's matrix puts the GLB's rest positions exactly where MeshFit and FigureMesh put the placed figure's still
    // mesh (the frame MeshLive.modelMatrix stands on the anchor): the skinned figure stands where the still one stood.
    private static void framing() throws MeshFileException {
        float[] positions = {0.3f, 0.1f, -0.2f, -0.4f, 1.9f, 0.5f, 0.2f, 0.9f, 0.7f, -0.1f, 0.4f, -0.6f};
        for (MeshFit.Up up : MeshFit.Up.values()) {
            Mesh mesh = new Mesh(positions.clone(), new float[0], new int[] {0, 1, 2, 1, 2, 3});
            Mesh still = FigureMesh.framed(MeshFit.fit(mesh, up));
            NpcFrame.Fit fit = NpcFrame.fit(positions, up);
            double worst = 0;
            for (int i = 0; i < positions.length; i += 3) {
                double[] p = MeshLive.apply(fit.matrix, positions[i], positions[i + 1], positions[i + 2]);
                for (int k = 0; k < 3; k++) {
                    worst = Math.max(worst, Math.abs(p[k] - still.positions[i + k]));
                }
            }
            near("framing: skinned frame = still mesh frame, up " + up.code(), 0, worst, 1e-5);
        }
    }

    // ARCore pose of a camera at eye looking at target, world up kept up (column-major).
    static float[] lookAt(double[] eye, double[] target) {
        double[] f = unit(new double[] {target[0] - eye[0], target[1] - eye[1], target[2] - eye[2]});
        double[] r = unit(new double[] {-f[2], 0, f[0]});
        double[] u = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
        return new float[] {
            (float) r[0], (float) r[1], (float) r[2], 0,
            (float) u[0], (float) u[1], (float) u[2], 0,
            (float) -f[0], (float) -f[1], (float) -f[2], 0,
            (float) eye[0], (float) eye[1], (float) eye[2], 1
        };
    }

    private static double[] unit(double[] v) {
        double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[] {v[0] / length, v[1] / length, v[2] / length};
    }

    // A figure frame matrix like Riley's: glTF y up, the figure facing glTF +z, 1.7 units tall, feet at y = 0.
    private static float[] glbFit() {
        float[] m = new float[16];
        float scale = 1 / 1.7f;
        m[0] = -scale;
        m[5] = scale;
        m[10] = -scale;
        m[15] = 1;
        return m;
    }

    private static void arMaths() {
        float[] feet = {0.2f, -1.4f, -2.5f};
        double heightM = 1.6;
        float[] camera = lookAt(new double[] {0, 0, 0}, new double[] {0.2, -0.6, -2.5});
        float[] place = MeshLive.modelMatrix(feet, heightM, MeshLive.yawDegrees(NpcMath.azimuthDegrees(feet, ArMath.translation(camera))), 0,
            NpcFeet.NO_SHIFT, 0.4, camera);
        float[] fit = glbFit();
        float[] glbToWorld = ArNpcMath.glbToWorld(place, fit);
        double[] sole = MeshLive.apply(glbToWorld, 0, 0, 0);
        double[] crown = MeshLive.apply(glbToWorld, 0, 1.7, 0);
        near("world: the feet on the anchor", 0, Math.hypot(Math.hypot(sole[0] - feet[0], sole[1] - feet[1]), sole[2] - feet[2]), 1e-5);
        near("world: real-world height straight up", heightM, crown[1] - sole[1], 1e-5);
        near("world: upright", 0, Math.hypot(crown[0] - sole[0], crown[2] - sole[2]), 1e-5);
        double[] front = MeshLive.apply(glbToWorld, 0, 0, 1);
        double[] toCamera = unit(new double[] {-feet[0], 0, -feet[2]});
        double[] facing = unit(new double[] {front[0] - sole[0], 0, front[2] - sole[2]});
        near("world: placed facing the camera (glTF +z, the figure's front)", 1, facing[0] * toCamera[0] + facing[2] * toCamera[2], 1e-5);
        double[] look = ArNpcMath.cameraGlb(place, fit, camera);
        double[] eye = MeshLive.apply(place, 0, NpcFigure.EYE_SHARE, 0);
        double[] want = unit(new double[] {camera[12] - eye[0], camera[13] - eye[1], camera[14] - eye[2]});
        double[] lookWorld = MeshLive.apply(glbToWorld, look[0], look[1], look[2]);
        double[] lookDir = unit(new double[] {lookWorld[0] - sole[0], lookWorld[1] - sole[1], lookWorld[2] - sole[2]});
        near("look-at camera: from the eyes to the phone", 1, lookDir[0] * want[0] + lookDir[1] * want[1] + lookDir[2] * want[2], 1e-5);
        expect("look-at camera: the phone is in front and above her feet", true, look[2] > 0.9);
        expect("depth range: a moving figure reaches at least MIN_REACH", "0.60 0.80",
            String.format(Locale.ROOT, "%.2f %.2f", ArNpcMath.reach(0.2), ArNpcMath.reach(0.8)));
    }

    private static void motion() {
        ArNpcMotion steps = new ArNpcMotion();
        expect("motion: one step at most 0.1 s (no jump after a pause)", 0.1, ArNpcMotion.MAX_STEP_SECONDS);
        expect("motion: nothing stepped yet", 0, steps.stepping());
    }

    // The pane's perspective frame: AR projection (the picture unturned, so the camera's right is the pane's right; a
    // camera at the origin looking down -z).
    private static NpcScreen arScreen(float[] world, float[] glbToWorld, float[] camera) {
        PictureFit fit = PictureFit.shown(WIDTH, HEIGHT, 0, 640, 480, new float[] {0, 0, 1, 1}, 1f);
        float[] projection = MeshLive.projection(CAMERA, 0, fit, WIDTH, HEIGHT, 0.5, 6);
        return new NpcScreen(ArNpcMath.mvp(projection, MeshLive.viewMatrix(camera), glbToWorld), WIDTH, HEIGHT, world);
    }

    private static float[] identity() {
        return GlbReader.identity();
    }

    private static void perspective() {
        GlbRig rig = NpcApiCheck.body();
        float[] camera = lookAt(new double[] {0, 0, 0}, new double[] {0, 0, -1});
        float[] glbToWorld = identity();
        glbToWorld[13] = -1;
        glbToWorld[14] = -2.5f;
        NpcScreen s = arScreen(rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]), glbToWorld, camera);
        float[] hand = s.node(4);
        double[] back = s.glb(hand[0], hand[1], hand[2]);
        double[] handGlb = NpcIk.position(s.world, 4);
        near("perspective: pixel and depth back to glTF", 0, NpcIk.length(NpcIk.minus(back, handGlb)), 1e-4);
        double[] moved = s.glb(hand[0] + 150, hand[1] - 90, hand[2]);
        double[] a = MeshLive.apply(glbToWorld, handGlb[0], handGlb[1], handGlb[2]);
        double[] b = MeshLive.apply(glbToWorld, moved[0], moved[1], moved[2]);
        near("perspective: a drag at the part's depth stays in a plane facing the camera", a[2], b[2], 1e-4);
        double[] toward = s.towardsViewer(hand[0], hand[1], hand[2]);
        double[] toCamera = unit(new double[] {-a[0], -a[1], -a[2]});
        near("perspective: towards the viewer is along the ray to the camera", 1, toward[0] * toCamera[0] + toward[1] * toCamera[1] + toward[2] * toCamera[2], 1e-4);
        double near = s.unitsPerPixel(s.screen(0, 1, 1.5)[2]);
        double far = s.unitsPerPixel(s.screen(0, 1, -1.5)[2]);
        near("perspective: units per pixel grow with the distance (1 m against 4 m)", 4, far / near, 0.02);
        float[] head = s.node(1);
        double perPixelAtHead = s.unitsPerPixel(head[2]);
        double[] side = s.glb(head[0] + 100, head[1], head[2]);
        near("perspective: units per pixel at the part's depth", perPixelAtHead * 100,
            NpcIk.length(NpcIk.minus(side, NpcIk.position(s.world, 1))), 0.01 * perPixelAtHead * 100);
        expect("affine view unchanged: towards the viewer is the same everywhere", true,
            NpcIk.length(NpcIk.minus(NpcControlsCheck.flat(rig, new NpcPose(rig)).towardsViewer(10, 900, 0.3),
                NpcControlsCheck.flat(rig, new NpcPose(rig)).towardsViewer())) < 1e-9);
    }

    private static void gestures() {
        GlbRig rig = NpcApiCheck.body();
        float[] camera = lookAt(new double[] {0, 0, 0}, new double[] {0, 0, -1});
        float[] glbToWorld = identity();
        glbToWorld[13] = -1;
        glbToWorld[14] = -2.5f;
        NpcScreen s = arScreen(rig.worlds(new NpcPose(rig), new float[rig.nodeCount() * 16]), glbToWorld, camera);
        NpcControlsCheck.Log log = new NpcControlsCheck.Log();
        NpcPoseGestures g = new NpcPoseGestures(rig, 3f, log);
        g.frame(s);
        float[] hand = s.node(4);
        g.down(0, hand[0] + 5, hand[1] + 5, 0);
        g.move(0, hand[0] + 125, hand[1] - 80, 30);
        g.up(0, 60);
        expect("AR fingers: a finger on the hand grabs the hand", true, log.calls.size() >= 2 && log.calls.get(0).equals("grab 0 4"));
        double[] last = log.last;
        double[] start = NpcIk.position(s.world, 4);
        double[] w0 = MeshLive.apply(glbToWorld, start[0], start[1], start[2]);
        double[] w1 = MeshLive.apply(glbToWorld, last[0], last[1], last[2]);
        near("AR fingers: the hand moves at its distance from the camera", w0[2], w1[2], 1e-3);
        expect("AR fingers: it follows the finger right and up", true, w1[0] > w0[0] && w1[1] > w0[1]);
        log.calls.clear();
        float[] elbow = s.node(3);
        g.down(1, elbow[0] - 160, elbow[1], 100);
        g.down(2, elbow[0] + 160, elbow[1], 100);
        expect("AR pinch: two fingers in the air around the elbow grab it", true, !log.calls.isEmpty() && log.calls.get(0).startsWith("grab " + NpcPoseGestures.PINCH_FINGER + " 3"));
        g.move(1, elbow[0] - 260, elbow[1], 130);
        g.move(2, elbow[0] + 260, elbow[1], 130);
        double[] pulled = log.last;
        double[] e0 = MeshLive.apply(glbToWorld, NpcIk.position(s.world, 3)[0], NpcIk.position(s.world, 3)[1], NpcIk.position(s.world, 3)[2]);
        double[] e1 = MeshLive.apply(glbToWorld, pulled[0], pulled[1], pulled[2]);
        expect("AR pinch: spreading pulls the part towards the camera", true, Math.sqrt(e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2])
            < Math.sqrt(e0[0] * e0[0] + e0[1] * e0[1] + e0[2] * e0[2]) - 0.05);
        g.up(1, 160);
        g.up(2, 160);
        log.calls.clear();
        g.down(3, hand[0], hand[1], 1000);
        g.tick(1000 + NpcPoseGestures.LONG_PRESS_MS + 10);
        g.up(3, 1000 + NpcPoseGestures.LONG_PRESS_MS + 20);
        expect("AR lock: holding the hand still and letting go locks it", true, log.calls.contains("lock 4"));
    }

    private static void riley() throws IOException, MeshFileException {
        if (!Files.exists(RILEY)) {
            System.out.println("skipped: no " + RILEY);
            return;
        }
        byte[] bytes = Files.readAllBytes(RILEY);
        GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "riley.glb", bytes.length, null).glb;
        long built = System.nanoTime();
        NpcActor actor = NpcActor.of(model, MeshFit.Up.Y, "riley", fresh -> {
            String limits = "/mnt/sdcard/3d-models/riley/skeleton_test/data/joint_ranges.json";
            if (Files.exists(Paths.get(limits))) {
                try {
                    fresh.limits(NpcLimits.parse(fresh.rig, new String(Files.readAllBytes(Paths.get(limits)), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        System.out.println(String.format(Locale.ROOT, "Riley AR actor: %d ms to build (pack, animator, body fit %d ms), %.1f MB packed, playing %s",
            (System.nanoTime() - built) / 1_000_000, actor.bodyFitMs, actor.mesh.bytes() / 1048576.0, actor.animator.player.playing()));
        expect("Riley actor: the motion ring ends with the test motion and the rest pose", NpcMotion.REST, actor.motions.get(actor.motions.size() - 1));
        expect("Riley actor: a body to keep the limbs out of", true, actor.animator.body() != null);
        float[] feet = {0.1f, -1.35f, -2.2f};
        float[] camera = lookAt(new double[] {0, 0, 0}, new double[] {0.1, -0.5, -2.2});
        // Turned 50 degrees away from the phone, so looking at it is a head turn.
        float[] place = MeshLive.modelMatrix(feet, 1.65, MeshLive.yawDegrees(NpcMath.azimuthDegrees(feet, ArMath.translation(camera)) + 50), 0,
            NpcFeet.NO_SHIFT, 0.4, camera);
        ArNpcMotion steps = new ArNpcMotion();
        long t = 1_000_000_000L;
        steps.step(actor, place, camera, t);
        int head = actor.rig().node("head");
        double[] headFrontBefore = headFront(actor, head);
        expect("Riley look-at camera: ok", true, actor.animator.run("look-at camera fade 0").ok);
        long began = System.nanoTime();
        int frames = 30;
        for (int i = 1; i <= frames; i++) {
            steps.step(actor, place, camera, t + i * 33_333_333L);
        }
        double stepMs = (System.nanoTime() - began) / 1e6 / frames;
        double[] glbToWorldLook = MeshLive.apply(ArNpcMath.glbToWorld(place, actor.fit.matrix), 0, 0, 0);
        double[] look = ArNpcMath.cameraGlb(place, actor.fit.matrix, camera);
        double[] after = headFront(actor, head);
        double before = dot(headFrontBefore, look);
        double now = dot(after, look);
        System.out.println(String.format(Locale.ROOT, "Riley AR look-at camera: head front . camera direction %.3f -> %.3f; %.2f ms a step on this JVM",
            before, now, stepMs));
        expect("Riley look-at camera: the head turns towards the phone", true, now > before + 0.02 || now > 0.95);
        expect("Riley look-at camera: a finite world position", true, !Double.isNaN(glbToWorldLook[0]));
        expect("Riley step: one actor stepping", 1, steps.stepping());
        steps.keepOnly(new HashSet<NpcActor>());
        expect("Riley step: forgotten once gone", 0, steps.stepping());
        int[] size = GlGeometry.uprightSize(640, 480, 90);
        PictureFit fit = PictureFit.shown(WIDTH, HEIGHT, 0, size[0], size[1], new float[] {0, 0, 1, 1}, 1f);
        double feetDepth = ArOcclusion.cameraDepthM(feet, camera);
        double[] range = MeshLive.depthRange(feetDepth, 1.65, ArNpcMath.reach(actor.fit.reach), NpcFeet.NO_SHIFT, 0.4);
        float[] projection = MeshLive.projection(CAMERA, 90, fit, WIDTH, HEIGHT, range[0], range[1]);
        float[] world = actor.worlds();
        NpcScreen s = new NpcScreen(ArNpcMath.mvp(projection, MeshLive.viewMatrix(camera), ArNpcMath.glbToWorld(place, actor.fit.matrix)), WIDTH, HEIGHT, world);
        int wrist = actor.rig().node("wrist.R");
        float[] at = s.node(wrist);
        expect("Riley in the pane: the wrist is on screen, within the depth range", true,
            at[0] > 0 && at[0] < WIDTH && at[1] > 0 && at[1] < HEIGHT && at[2] > -1 && at[2] < 1);
        float[] crown = s.screen(0, 0, 0);
        expect("Riley in the pane: the feet below the wrist on screen", true, crown[1] > at[1]);
        NpcControlsCheck.Log log = new NpcControlsCheck.Log();
        NpcPoseGestures g = new NpcPoseGestures(actor.rig(), actor.animator.body(), 3f, log);
        g.frame(s);
        g.down(0, at[0], at[1], 0);
        g.move(0, at[0] - 60, at[1] - 200, 40);
        expect("Riley in the pane: a finger on the wrist grabs a right arm part", true, !log.calls.isEmpty() && log.calls.get(0).startsWith("grab 0 "));
        double[] target = log.last;
        String grabbed = log.calls.get(0).split(" ")[2];
        int node = Integer.parseInt(grabbed);
        actor.animator.submit(() -> actor.animator.grab(0, node, target));
        double[] startWorld = NpcIk.position(world, node);
        for (int i = 1; i <= 10; i++) {
            steps.step(actor, place, camera, t + (frames + i) * 33_333_333L);
        }
        double[] moved = NpcIk.position(actor.worlds(), node);
        double asked = NpcIk.length(NpcIk.minus(target, startWorld));
        double got = NpcIk.length(NpcIk.minus(moved, startWorld));
        System.out.println(String.format(Locale.ROOT, "Riley AR drag of %s: moved %.3f of %.3f asked (glTF units)", actor.rig().names[node], got, asked));
        expect("Riley in the pane: the dragged part follows the finger", true, got > 0.4 * asked);
        boolean finite = true;
        for (float x : actor.animator.player.palette()) {
            finite &= !Float.isNaN(x) && !Float.isInfinite(x);
        }
        expect("Riley in the pane: finite palette", true, finite);
    }

    private static double[] headFront(NpcActor actor, int head) {
        float[] world = actor.worlds();
        double[] front = actor.animator.glbPoint(new double[] {0, 0, 1});
        double[] origin = actor.animator.glbPoint(new double[] {0, 0, 0});
        double[] rest = unit(NpcIk.minus(front, origin));
        NpcPose shown = actor.animator.shown();
        NpcPose restPose = new NpcPose(actor.rig());
        double[] turn = NpcPose.multiply(shown.worldRotation(head), NpcPose.conjugate(restPose.worldRotation(head)));
        double[] r = NpcPose.rotate(turn, rest);
        return world == null ? rest : unit(r);
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static void sources() throws IOException {
        String ar = source("src/local/pcphone/ArGlRenderer.java");
        expect("render: AR draws the animated figure with the viewer's own renderer", true, ar.contains("new NpcGlRenderer()")
            && ar.contains("fresh.upload(actor.mesh, actor.rig().paletteSize(), actor.model,") && ar.contains("skin.draw(player.palette(), player.morphWeights(), mvp, normals, shaded);"));
        boolean secondSkinning = false;
        for (String name : new String[] {"ArGlRenderer", "ArMeshRenderer", "ArVision", "MeshLive", "ArNpcMath", "ArNpcMotion"}) {
            String text = source("src/local/pcphone/" + name + ".java");
            secondSkinning |= text.contains("u_palette") || text.contains("a_joints");
        }
        expect("render: no second skinning shader", false, secondSkinning);
        expect("render: the camera model's projection through the anchor", true, ar.contains("ArNpcMath.glbToWorld(figure.model, actor.fit.matrix)")
            && ar.contains("MeshLive.projection(cameraNow, turn, fit, width, height, figure.depthRange[0], figure.depthRange[1])"));
        expect("render: an OpenGL ES 3 context only", true, ar.contains("this.es3 = gl.version() >= 3;") && ar.contains("return es3 && depthBuffer"));
        expect("render: the pane's frame for the controls", true, ar.contains("frames.put(figure.id, new NpcScreen(mvp, width, height, figure.world));")
            && ar.contains("screen.npcFramesDrawn(npcFrames);"));
        expect("render: the units clear of AR's", true, NpcGlRenderer.PALETTE_UNIT != 1 && NpcGlRenderer.PALETTE_UNIT != 2 && NpcGlRenderer.PALETTE_UNIT != ArMeshRenderer.TEXTURE_UNIT
            && NpcGlRenderer.MORPH_UNIT != 1 && NpcGlRenderer.MORPH_UNIT != 2 && NpcGlRenderer.MORPH_UNIT != ArMeshRenderer.TEXTURE_UNIT
            && NpcGlRenderer.DEPTH_UNIT == 1 && NpcGlRenderer.PALETTE_UNIT != NpcGlRenderer.MORPH_UNIT);
        String fragment = NpcGlRenderer.FRAGMENT_SHADER;
        expect("shader: occlusion by ARCore's depth image, GLSL ES 3.00", true, fragment.contains("texture(u_depth, v_depthUv + offset * u_depthTexel)")
            && !fragment.contains("texture2D") && fragment.contains("in highp float v_depth;") && NpcGlRenderer.VERTEX_SHADER.contains("v_depth = gl_Position.w;"));
        expect("shader: the room's light and the fade", true, fragment.contains("v_colour * texel.rgb * u_light") && fragment.contains("vec4(colour, 1.0) * u_fade"));
        expect("shader: the viewer's defaults change nothing", true, source("src/local/pcphone/NpcGlRenderer.java").contains("private float sceneFade = 1;")
            && source("src/local/pcphone/NpcGlRenderer.java").contains("private final float[] sceneLight = {1, 1, 1};"));
        String vision = source("src/local/pcphone/ArVision.java");
        expect("AR frame: the animated figure is stepped before the draw", true, vision.contains("npcMotion.step(actor, place, pose, from);")
            && vision.indexOf("List<ArGlRenderer.Figure> figures = figures(pose, model);") < vision.indexOf("renderer.draw(figures, tracking"));
        expect("AR frame: its cost is logged", true, vision.contains("ArMeter.npcStep.add(stepNanos);") && vision.contains("AppLog.info(npcLine);"));
        String stage = source("src/local/pcphone/NpcStage.java");
        expect("stage: a rigged GLB file gets its animated NPC", true, stage.contains("GlbModel rigged = ((MeshFileBuilder) builder).rigged();")
            && stage.contains("NpcActor actor = NpcActor.load(context, rigged,"));
        expect("stage: its saved poses under the file's SHA-256", true, stage.contains("new java.security.DigestInputStream(stream, digest)"));
        String page = source("src/local/pcphone/ConversationActivity.java");
        expect("pane: the controls with the AR look over the picture", true, page.contains("new NpcControls(this, arHost, NpcControls.AR)")
            && page.contains("cameraPane.indexOfChild(cameraDrawing) + 1") && page.contains("arScreen.npcFrameListener = arControls::onFrame;"));
        expect("pane: the edit row acts on the pose in Pose mode, else on the placement", true,
            page.contains("if (posingAr()) {\n                arControls.edit(\"undo\");\n            } else {\n                editFigure(NpcStage.shared.undo(), NpcStage.UNDONE_TEXT);")
                && page.contains("if (posingAr()) {\n                arControls.reset();\n            } else {\n                editFigure(NpcStage.shared.reset(), NpcStage.RESET_TEXT);"));
        expect("pane: the AR target follows the selection", true, page.contains("NpcAnimCommand.arTarget(arHost);") && page.contains("NpcAnimCommand.arTarget(null);"));
        expect("controls: the AR look has no Undo or Reset of its own and no double tap in Camera mode", true,
            !NpcControls.AR.editButtons && !NpcControls.AR.doubleTapInCamera && NpcControls.VIEWER.editButtons && NpcControls.VIEWER.doubleTapInCamera);
        String controls = source("src/local/pcphone/NpcControls.java");
        expect("controls: no knowledge of AR", false, controls.contains("ArVision") || controls.contains("ArGlRenderer") || controls.contains("NpcStage"));
        expect("controls: the prompt says which view", true, controls.contains(".putExtra(VoiceService.EXTRA_NPC_VIEW, host.view())"));
        String voice = source("src/local/pcphone/VoiceService.java");
        expect("prompt: tagged [npc ar] from the AR pane", true, voice.contains("static final String NPC_AR_PROMPT_TAG = \"[npc ar] \";"));
        String command = source("src/local/pcphone/NpcAnimCommand.java");
        expect("commands: npc target ar|viewer", true, command.contains("\"rig-data\", \"target\",") && command.contains("case \"target\":"));
        expect("commands: the answer names the view", true, command.contains(".put(\"view\", about.view())") && command.contains(".put(\"views\", targets.available())"));
        String client = source("client/pcphone.js");
        expect("client: target among the animation verbs", true, client.contains("'save-pose', 'target',"));
        String view = source("src/local/pcphone/NpcView.java");
        expect("viewer: loads through the shared NpcActor", true, view.contains("NpcActor actor = NpcActor.load(app, model, hash);"));
    }

    private static String source(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void near(String what, double want, double got, double tolerance) {
        checks++;
        if (Math.abs(want - got) > tolerance || Double.isNaN(got)) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    private static void expect(String what, Object want, Object got) {
        checks++;
        if (want == null ? got != null : !want.equals(got)) {
            failures++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
