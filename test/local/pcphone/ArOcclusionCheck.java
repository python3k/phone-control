package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArOcclusionCheck {

    private static int checks;
    private static int failures;
    private static final double CLOSE = 1e-4;
    private static final int[] TURNS = {0, 90, 180, 270};

    public static void main(String[] args) {
        depthUvFollowsThePictureForEveryTurnZoomAndWindow();
        depthUvInterpolatesAcrossTheSprite();
        fadeFunction();
        invalidDepthHidesNothing();
        depthBytesAndCameraDepth();
        shaderWiring();
        arThreadWiring();
        settingAndStatus();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // A sensor point drawn through the pane's fit (window, zoom, turn) maps back to the same depth image share.
    private static void depthUvFollowsThePictureForEveryTurnZoomAndWindow() {
        float[][] windows = {null, {0f, 0.125f, 1f, 0.875f}, {0.125f, 0f, 0.875f, 1f}};
        float[] zooms = {1f, 2.5f};
        double[][] sensorPoints = {{0.1, 0.2}, {0.5, 0.5}, {0.9, 0.7}, {0, 1}};
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            for (float[] window : windows) {
                for (float zoom : zooms) {
                    for (int view = 0; view < 2; view++) {
                        int viewWidth = view == 0 ? 1080 : 2400;
                        int viewHeight = view == 0 ? 1600 : 1080;
                        PictureFit fit = PictureFit.shown(viewWidth, viewHeight, 0, picture[0], picture[1], window, zoom);
                        for (double[] sensor : sensorPoints) {
                            double[] upright = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
                            float[] pixel = {fit.x((float) upright[0]), fit.y((float) upright[1])};
                            float[] uv = ArOcclusion.depthUv(pixel, fit, turn);
                            String name = "turn " + turn + " zoom " + zoom + " window " + (window == null ? "whole" : window[1] + "") + " view " + view;
                            near(name + " x", sensor[0], uv[0]);
                            near(name + " y", sensor[1], uv[1]);
                        }
                    }
                }
            }
        }
        PictureFit portrait = PictureFit.shown(1080, 1440, 0, 480, 640, null, 1f);
        float[] topLeftOfScreen = ArOcclusion.depthUv(new float[] {portrait.x(0), portrait.y(0)}, portrait, 90);
        near("portrait (turn 90): the screen's top left is the sensor's bottom left, x", 0, topLeftOfScreen[0]);
        near("portrait (turn 90): the screen's top left is the sensor's bottom left, y", 1, topLeftOfScreen[1]);
    }

    private static void depthUvInterpolatesAcrossTheSprite() {
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            PictureFit fit = PictureFit.shown(1080, 1600, 0, picture[0], picture[1], new float[] {0f, 0.1f, 1f, 0.9f}, 1.7f);
            float[] sprite = NpcMath.spriteCorners(500, 1200, 520, 400, 0, -1, 0.4, 30);
            float[] uv = ArOcclusion.depthUv(sprite, fit, turn);
            float[] middle = {(sprite[0] + sprite[6]) / 2, (sprite[1] + sprite[7]) / 2};
            float[] middleUv = ArOcclusion.depthUv(middle, fit, turn);
            near("turn " + turn + " sprite centre interpolates, x", (uv[0] + uv[6]) / 2, middleUv[0]);
            near("turn " + turn + " sprite centre interpolates, y", (uv[1] + uv[7]) / 2, middleUv[1]);
        }
    }

    private static void fadeFunction() {
        near("real far behind the figure: shows", 1, ArOcclusion.visibility(5.0, 2.0));
        near("real at the figure (feet on the floor): shows", 1, ArOcclusion.visibility(2.0, 2.0));
        near("real just inside the tolerance: shows", 1, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M, 2.0));
        near("half way through the fade", 0.5, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M - ArOcclusion.FADE_M / 2, 2.0));
        near("past the fade: hidden", 0, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M - ArOcclusion.FADE_M, 2.0));
        near("a wall well in front: hidden", 0, ArOcclusion.visibility(1.0, 2.0));
        expect("fade between 5 and 10 cm", true, ArOcclusion.FADE_M >= 0.05 && ArOcclusion.FADE_M <= 0.10);
        double previous = -1;
        boolean rising = true;
        for (double real = 1.5; real <= 2.5; real += 0.005) {
            double now = ArOcclusion.visibility(real, 2.0);
            rising &= now >= previous;
            previous = now;
        }
        expect("never less visible as the real surface moves back", true, rising);
    }

    private static void invalidDepthHidesNothing() {
        near("0 (unknown) hides nothing", 1, ArOcclusion.visibility(0, 2.0));
        near("negative hides nothing", 1, ArOcclusion.visibility(-1, 2.0));
        near("NaN hides nothing", 1, ArOcclusion.visibility(Double.NaN, 2.0));
        near("bytes 0,0 read as unknown", 0, ArOcclusion.metres(0, 0));
        expect("the shader skips unknown depth", true, ArOcclusion.shaderLines().contains("if (real > 0.0) {"));
    }

    private static void depthBytesAndCameraDepth() {
        near("1000 mm", 1.0, ArOcclusion.metres(0xE8, 0x03));
        near("65535 mm", 65.535, ArOcclusion.metres(0xFF, 0xFF));
        near("bytes read unsigned", 0.255, ArOcclusion.metres((byte) 0xFF, 0));
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        near("2 m ahead of an unturned camera", 2, ArOcclusion.cameraDepthM(new float[] {0.3f, -0.4f, -2f}, identity));
        float[] moved = identity.clone();
        moved[12] = 1;
        moved[14] = 1;
        near("camera moved back 1 m", 3, ArOcclusion.cameraDepthM(new float[] {1f, 0f, -2f}, moved));
        float[] turnedLeft = {0, 0, -1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1};
        near("camera turned 90 degrees left looks down -x", 2, ArOcclusion.cameraDepthM(new float[] {-2f, 0f, 0f}, turnedLeft));
    }

    private static void shaderWiring() {
        String lines = ArOcclusion.shaderLines();
        expect("shader uses the Java tolerance plus fade", true, lines.contains(String.format(java.util.Locale.ROOT, "%.4f", ArOcclusion.TOLERANCE_M + ArOcclusion.FADE_M)));
        expect("shader uses the Java fade", true, lines.contains(String.format(java.util.Locale.ROOT, ") / %.4f, 0.0, 1.0)", ArOcclusion.FADE_M)));
        expect("shader decodes low byte (luminance) and high byte (alpha)", true, lines.contains("depthTexel.r * 255.0 + depthTexel.a * 65280.0"));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("figure fragment runs the occlusion lines", true, renderer.contains("+ ArOcclusion.shaderLines()"));
        for (String declaration : new String[] {"uniform sampler2D u_depth;", "uniform float u_occlude;", "varying vec2 v_depthUv;", "varying float v_depth;", "attribute vec2 a_depthUv;", "attribute float a_depth;"}) {
            expect("shader declares " + declaration, true, renderer.contains(declaration));
        }
        String depth = body(renderer, "void depth(ByteBuffer millimetres");
        expect("depth uploads as luminance-alpha bytes (core GLES 2)", true, depth.contains("GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE"));
        expect("depth sampled nearest (no blending with unknown samples)", true, depth.contains("GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST") && depth.contains("GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST"));
        expect("depth on texture unit 1", true, depth.contains("GLES20.GL_TEXTURE1"));
        expect("rows with padding are packed", true, depth.contains("if (rowStride != width * 2) {"));
        String figures = body(renderer, "private void drawFigures(");
        expect("occlusion only with a depth image this frame", true, figures.contains("\"u_occlude\"), depthReady ? 1f : 0f)"));
        expect("depth sampler on unit 1", true, figures.contains("\"u_depth\"), 1)"));
        expect("depth uv through the same fit and turn", true, figures.contains("ArOcclusion.depthUv(sprite, fit, turn)"));
        expect("feet depth at the bottom, head depth at the top", true, figures.contains("corner < 2 ? figure.feetDepthM : figure.headDepthM"));
        expect("released with the renderer", true, body(renderer, "void release()").contains("depthTexture"));
    }

    private static void arThreadWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        String occlude = body(vision, "private void occlude(");
        expect("depth only with GL, the switch and a figure", true, occlude.contains("ArDrawSettings.occludes(gpu, occlusionWanted) && anyFigure"));
        expect("depth image of this frame", true, occlude.contains("frame.acquireDepthImage16Bits()"));
        expect("no depth yet: figures whole", true, occlude.contains("catch (NotYetAvailableException e)") && occlude.contains("renderer.noDepth();"));
        expect("timed for ar perf", true, occlude.contains("ArMeter.occl.add("));
        String draw = body(vision, "private void drawGpu(");
        expect("depth before drawing", true, draw.indexOf("occlude(frame, !figures.isEmpty());") >= 0 && draw.indexOf("occlude(frame") < draw.indexOf("renderer.draw("));
        expect("figure depths along the optical axis", true, body(vision, "private List<ArGlRenderer.Figure> figures(").contains("ArOcclusion.cameraDepthM(feet, pose), ArOcclusion.cameraDepthM(head, pose)"));
        expect("CPU picture path unchanged (no occlusion)", false, body(vision, "private void publish(").toLowerCase(java.util.Locale.ROOT).contains("occlu"));
        expect("GL off ends occlusion", true, body(vision, "private void gpuOff(").contains("occluding = false;"));
        expect("perf line has occl", true, read("src/local/pcphone/ArMeter.java").contains("occl=%.1f/%.1f (n=%d)"));
    }

    private static void settingAndStatus() {
        expect("default on", true, ArDrawSettings.OCCLUSION_DEFAULT);
        expect("stored key", "ar_occlusion", ArDrawSettings.OCCLUSION_KEY);
        expect("processor drawing never occludes", false, ArDrawSettings.occludes(false, true));
        expect("graphics chip with the switch occludes", true, ArDrawSettings.occludes(true, true));
        expect("switch off never occludes", false, ArDrawSettings.occludes(true, false));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config command", true, voice.contains("} else if (trimmed.startsWith(\"config ar-occlusion \")) {"));
        expect("config tells the camera", true, body(voice, "private void setArOcclusion(").contains("CameraService.arDrawChanged();"));
        expect("status ar_occlusion", true, voice.contains("builder.put(\"ar_occlusion\", ArDrawSettings.occlusionOn(this));"));
        expect("camera passes the switch on at once", true, body(read("src/local/pcphone/CameraService.java"), "static void arDrawChanged()").contains("vision.occlusion(ArDrawSettings.occlusionOn(service));"));
        String npc = read("src/local/pcphone/NpcCommand.java");
        expect("npc status fields", true, npc.contains("\"ar_occlusion\"") && npc.contains("\"ar_occluding\"") && npc.contains("\"ar_ms_occl\""));
        String settings = read("src/local/pcphone/SettingsActivity.java");
        expect("switch title", true, settings.contains("\"Hide figures behind real objects\""));
        expect("small print says graphics chip only", true, settings.contains("\"Only while AR is drawn with the graphics chip."));
        expect("switch row with default on", true, settings.contains("noteSwitchRow(AR_OCCLUSION_TITLE, stored.getBoolean(ArDrawSettings.OCCLUSION_KEY, ArDrawSettings.OCCLUSION_DEFAULT), \"config ar-occlusion \", AR_OCCLUSION_NOTE)"));
        expect("client usage", true, read("client/pcphone.js").contains("ar-occlusion on|off"));
        String readme = read("README.md");
        expect("README occlusion", true, readme.contains("Hide figures behind real objects") && readme.contains("`pcphone config ar-occlusion on|off`") && readme.contains("`ar_occluding`"));
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (!(Math.abs(wanted - actual) <= CLOSE * Math.max(1, Math.abs(wanted)))) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, at + 1);
                }
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
