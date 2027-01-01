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
import java.util.Random;

// The eyes in the GPU viewer (user, 2026-12-31): see-through pictures (glTF alphaMode: MASK cut, BLEND in a second pass
// back to front, pictures decoded unpremultiplied so alpha-0 texels keep their colour), one morph weight by name for
// every mesh with that target (the eyelashes with the lids), the automatic blink, the eyes leading a look before the
// neck and head, and corrective drivers read in each bone's own rest frame (so lid drivers on the eye bones work).
public final class NpcEyesCheck {

    private static final Path FIGURE = NpcTestFigure.file("latest");
    private static final Path TABLE = NpcTestFigure.file("data").resolve("joint_ranges.json");

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        alpha();
        morphs();
        blink();
        correctives();
        eyes();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // root, head, upper arm, forearm (its rest turned a quarter about +Y), wrist; morphs by name.
    static GlbRig rig(String... morphNames) {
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
        double[] quarter = NpcPose.axisAngle(new double[] {0, 1, 0}, Math.PI / 2);
        for (int i = 0; i < 4; i++) {
            r[3 * 4 + i] = (float) quarter[i];
        }
        float[] inverse = new float[80];
        for (int e = 0; e < 5; e++) {
            for (int i = 0; i < 16; i += 5) {
                inverse[e * 16 + i] = 1;
            }
        }
        List<GlbRig.Morph> morphs = new ArrayList<>();
        for (String name : morphNames) {
            morphs.add(new GlbRig.Morph(name, 0, 1, new float[3]));
        }
        return new GlbRig(names, parents, t, r, s, new float[5][], new int[] {0, 1, 2, 3, 4}, inverse, null, 5, new short[4], new float[] {1, 0, 0, 0},
            null, morphs, new float[morphNames.length], new int[] {-1, -1, -1, -1, -1}, new int[5], Collections.<GlbClip>emptyList());
    }

    // The materials list of a GLB's JSON chunk.
    private static List<Object> materialsWritten(byte[] glb) {
        int length = (glb[12] & 0xff) | (glb[13] & 0xff) << 8 | (glb[14] & 0xff) << 16 | (glb[15] & 0xff) << 24;
        Map<?, ?> json = (Map<?, ?>) JsonText.parse(new String(glb, 20, length, StandardCharsets.UTF_8).trim());
        Object materials = json.get("materials");
        return materials instanceof List ? new ArrayList<>((List<?>) materials) : new ArrayList<>();
    }

    private static void alpha() throws IOException {
        expect("alpha: glTF words", "2 1 0 0", GlbModel.alphaMode("BLEND") + " " + GlbModel.alphaMode("MASK") + " " + GlbModel.alphaMode("OPAQUE") + " "
            + GlbModel.alphaMode(null));
        if (Files.exists(FIGURE)) {
            byte[] bytes = Files.readAllBytes(FIGURE);
            GlbModel model = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb;
            // Each material's alpha mode and cutoff as the file itself writes them (the eyes' material changes with the model).
            List<Object> written = materialsWritten(bytes);
            expect("alpha: every material read", written.size(), model.materials.size());
            int lashes = -1;
            for (int i = 0; i < written.size() && i < model.materials.size(); i++) {
                Map<?, ?> m = (Map<?, ?>) written.get(i);
                expect("alpha: material " + m.get("name") + " as written", GlbModel.alphaMode(m.get("alphaMode")), model.materials.get(i).alphaMode);
                double cutoff = m.get("alphaCutoff") instanceof Double ? (Double) m.get("alphaCutoff") : 0.5;
                expect("alpha: material " + m.get("name") + " cutoff as written (0.5 by default)", (float) cutoff, model.materials.get(i).alphaCutoff);
                if (String.valueOf(m.get("name")).toLowerCase(Locale.ROOT).contains("lash")) {
                    lashes = i;
                }
            }
            if (lashes < 0) {
                System.out.println("alpha: skipped, the figure has no eyelash material");
            } else {
                expect("alpha: the figure's eyelashes blend", GlbModel.ALPHA_BLEND, model.materials.get(lashes).alphaMode);
            }
        }
        // A perspective camera looking down -z: the group at z = -5 is farther than the one at z = -1.
        float n = 0.1f;
        float f = 100f;
        float[] mvp = new float[16];
        mvp[0] = 1;
        mvp[5] = 1;
        mvp[10] = -(f + n) / (f - n);
        mvp[11] = -1;
        mvp[14] = -2 * f * n / (f - n);
        float[] centres = {0, 0, -1, 0, 0, -5, 0, 0, -3};
        Integer[] order = {0, 1, 2};
        NpcGlRenderer.sortBackToFront(order, centres, mvp);
        expect("alpha: see-through groups drawn farthest first", "[1, 2, 0]", Arrays.toString(order));
        String shader = NpcGlRenderer.FRAGMENT_SHADER;
        expect("alpha: MASK cuts below the cutoff", true, shader.contains("u_alphaMode == " + GlbModel.ALPHA_MASK + " && alpha < u_alphaCutoff) discard;"));
        expect("alpha: BLEND keeps the alpha, others are solid", true, shader.contains("u_alphaMode == " + GlbModel.ALPHA_BLEND + " ? alpha : 1.0"));
        String renderer = source("src/local/pcphone/NpcGlRenderer.java");
        expect("alpha: the blend pass tests depth but does not write it", true, renderer.contains("GLES20.glDepthMask(false);")
            && renderer.contains("GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);") && renderer.contains("GLES20.glDepthMask(true);"));
        expect("alpha: unpremultiplied pictures go up as they are", true, renderer.contains("picture.copyPixelsToBuffer(texels);"));
        String view = source("src/local/pcphone/NpcView.java");
        expect("alpha: the GPU viewer decodes unpremultiplied", true, view.contains("FigureTextures.decode(model.images.get(i).bytes, maxPx, false)")
            && view.contains("Math.min(FigureTextureSettings.maxPx, 4096), false)"));
        expect("alpha: the decoder can keep the colour of see-through texels", true,
            source("src/local/pcphone/FigureTextures.java").contains("options.inPremultiplied = premultiplied;"));
    }

    private static void morphs() {
        GlbRig rig = rig("blink_L", "smile", "Blink_L", "blink_R");
        expect("morphs: each name's first morph leads", "[0, 1, 0, 3]", Arrays.toString(rig.morphLead));
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.run("blink off");
        expect("morphs: an expression by name", true, a.run("expression blink_L 0.8 fade 0").ok);
        a.step(0.016);
        expect("morphs: the other mesh's target of that name follows", "0.80 0.80", String.format(Locale.ROOT, "%.2f %.2f", a.shown().weights[0], a.shown().weights[2]));
        expect("morphs: listed once", false, a.run("expressions").json.contains("Blink_L"));
        expect("morphs: up to 64 targets on the chip", 64, NpcGlMesh.MAX_MORPHS);
    }

    @SuppressWarnings("unchecked")
    private static void blink() {
        GlbRig rig = rig("blink_L", "blink_R", "smile");
        NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        a.random(new Random(7));
        double dt = 1 / 100.0;
        List<Double> starts = new ArrayList<>();
        double peak = 0;
        boolean wasOpen = true;
        double closedFor = 0;
        double longestClosing = 0;
        double smile = 0;
        boolean together = true;
        for (int i = 0; i < 6000; i++) {
            a.step(dt);
            double w = a.shown().weights[0];
            peak = Math.max(peak, w);
            smile = Math.max(smile, a.shown().weights[2]);
            if (w > 0 && wasOpen) {
                starts.add(i * dt);
                closedFor = 0;
            }
            if (w > 0) {
                closedFor += dt;
                longestClosing = Math.max(longestClosing, closedFor);
            }
            wasOpen = w <= 0;
            together &= Math.abs(a.shown().weights[0] - a.shown().weights[1]) < 1e-6;
        }
        expect("blink: both lids together", true, together);
        int doubles = 0;
        boolean spaced = true;
        for (int i = 1; i < starts.size(); i++) {
            double gap = starts.get(i) - starts.get(i - 1);
            if (gap < 1) {
                doubles++;
            } else {
                spaced &= gap >= 2 + 0.24 && gap <= 6 + 0.3;
            }
        }
        System.out.println(String.format(Locale.ROOT, "blink: %d blinks in 60 s (%d double), longest %.2f s", starts.size(), doubles, longestClosing));
        expect("blink: the lids close fully", "1.00", String.format(Locale.ROOT, "%.2f", peak));
        expect("blink: 2 to 6 s apart (plus the blink itself)", true, spaced);
        expect("blink: about 15 blinks a minute", true, starts.size() >= 10 && starts.size() <= 30);
        expect("blink: now and then twice in a row", true, doubles >= 1);
        expect("blink: close 0.1 s and open 0.15 s", true, longestClosing > 0.2 && longestClosing < 0.27);
        expect("blink: other morphs untouched", "0.00", String.format(Locale.ROOT, "%.2f", smile));
        expect("blink: state says it is on", true, ((Map<String, Object>) JsonText.parse("{" + a.run("state").json + "}")).get("blink"));
        expect("blink: off", true, a.run("blink off").ok);
        double most = 0;
        for (int i = 0; i < 1000; i++) {
            a.step(dt);
            most = Math.max(most, a.shown().weights[0]);
        }
        expect("blink: off means no blink", "0.00", String.format(Locale.ROOT, "%.2f", most));
        expect("blink: nothing due while off", "-1.0", String.valueOf(a.secondsToBlink()));
        a.run("blink on");
        a.run("expression blink_L 0.3 fade 0");
        most = 0;
        for (int i = 0; i < 1000; i++) {
            a.step(dt);
            most = Math.max(most, a.shown().weights[0]);
        }
        expect("blink: paused while an expression sets the lids", "0.30", String.format(Locale.ROOT, "%.2f", most));
        expect("blink: a bad word refused", false, a.run("blink maybe").ok);
        NpcAnimator none = new NpcAnimator(rig("smile"), new ArrayList<>(Arrays.asList(NpcMotion.REST)));
        expect("blink: a file without blink morphs never blinks", "-1.0", String.valueOf(none.secondsToBlink()));
        expect("blink: the still view wakes for the next blink", true, source("src/local/pcphone/NpcView.java").contains("postDelayed(blinkWake,"));
        expect("blink: the client knows the verb", true, source("client/pcphone.js").contains("'reach', 'blink', 'lock'"));
    }

    // A driver on a bone whose rest is turned a quarter: the angle about its own axis, as Blender's pose bones count.
    private static void correctives() {
        GlbRig rig = rig("cor_elbow");
        String table = "{\"drivers\":[{\"morph\":\"cor_elbow\",\"input\":{\"type\":\"swing_about_axis\",\"bone\":\"lowerarm01.R\",\"axis_local\":[1,0,0],"
            + "\"bind_offset_deg\":0},\"curve_deg_to_weight\":[[0,0],[90,1]]}]}";
        NpcCorrectives drivers = NpcCorrectives.parse(rig, table);
        NpcPose pose = new NpcPose(rig);
        double[] rest = pose.rotation(3);
        NpcApiCheck.setRotation(pose, 3, NpcPose.multiply(rest, NpcPose.axisAngle(new double[] {1, 0, 0}, Math.toRadians(45))));
        drivers.drive(pose, rig.worlds(pose, new float[rig.nodeCount() * 16]));
        expect("correctives: 45 degrees about the bone's own X drives half", "0.50", String.format(Locale.ROOT, "%.2f", pose.weights[0]));
    }

    private static void eyes() throws IOException {
        if (!Files.exists(FIGURE) || !Files.exists(TABLE)) {
            System.out.println("eyes: skipped, no test figure");
            return;
        }
        byte[] bytes = Files.readAllBytes(FIGURE);
        GlbRig rig = MeshFiles.read(new java.io.ByteArrayInputStream(bytes), "figure.glb", bytes.length, null).glb.rig;
        NpcLimits limits = NpcProfile.limits(rig, null);
        int eye = rig.node("eye.L");
        int head = rig.node("head");
        int neck = rig.node("neck02");
        double[][] results = new double[2][];
        double[] angles = {20, 70};
        for (int run = 0; run < 2; run++) {
            NpcAnimator a = new NpcAnimator(rig, new ArrayList<>(Arrays.asList(NpcMotion.REST)));
            a.limits(limits);
            a.view(NpcView.figureToGlb(GlbReader.identity()), new double[] {0, 0, 1});
            a.step(1 / 30.0);
            double[] at = a.figurePoint(NpcIk.position(rig.worlds(a.shown(), new float[rig.nodeCount() * 16]), eye));
            double side = Math.toRadians(angles[run]);
            a.run(String.format(Locale.ROOT, "look-at %.4f %.4f %.4f fade 0", at[0] + 3 * Math.sin(side), at[1], at[2] + 3 * Math.cos(side)));
            for (int i = 0; i < 5; i++) {
                a.step(1 / 30.0);
            }
            results[run] = new double[] {NpcLimitsCheck.fromRest(a.shown(), eye), NpcLimitsCheck.fromRest(a.shown(), head) + NpcLimitsCheck.fromRest(a.shown(), neck)};
        }
        System.out.println(String.format(Locale.ROOT, "look 20 deg aside: eye %.1f, head+neck02 %.1f; 70 deg aside: eye %.1f, head+neck02 %.1f",
            results[0][0], results[0][1], results[1][0], results[1][1]));
        expect("eyes: a look 20 degrees aside is the eyes' alone", true, results[0][0] > 15 && results[0][0] < 25 && results[0][1] < 1);
        expect("eyes: a look 70 degrees aside: the eyes at their reach", true, results[1][0] > 27 && results[1][0] < 33);
        expect("eyes: and the neck and head take the rest", true, results[1][1] > 10);
    }

    private static String source(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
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
