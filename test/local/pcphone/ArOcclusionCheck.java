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
    private static final float[] IMAGE_IN_WIDE_TEXTURE = {0, -1f / 6, 1, -1f / 6, 0, 7f / 6, 1, 7f / 6};
    private static final ArDepthCrop WIDE = ArDepthCrop.fromImageCornersInTexture(IMAGE_IN_WIDE_TEXTURE);

    public static void main(String[] args) {
        depthCropMapsTheCpuImageIntoTheTexture();
        depthUvFollowsThePictureForEveryTurnZoomWindowAndSteadyShift();
        shownWindowEdgesAreTheDepthImageEdges();
        depthUvInterpolatesAcrossTheSprite();
        placementDepthUsesTheCrop();
        probeLine();
        fadeFunction();
        invalidDepthHidesNothing();
        depthBytesAndCameraDepth();
        shaderWiring();
        arThreadWiring();
        settingAndStatus();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // A 640x480 (4:3) CPU image over a 1920x1080 (16:9) texture: the depth image covers sensor y 0.125 to 0.875.
    private static void depthCropMapsTheCpuImageIntoTheTexture() {
        double[] middle = WIDE.of(0.5, 0.5);
        near("centre stays the centre, x", 0.5, middle[0]);
        near("centre stays the centre, y", 0.5, middle[1]);
        near("sensor y 0.125 is the depth image's top row", 0, WIDE.of(0.3, 0.125)[1]);
        near("sensor y 0.875 is the depth image's bottom row", 1, WIDE.of(0.3, 0.875)[1]);
        near("sensor y 0.25", (0.25 - 0.125) / 0.75, WIDE.of(0.7, 0.25)[1]);
        near("x unchanged", 0.7, WIDE.of(0.7, 0.25)[0]);
        expect("sensor top edge lies outside the depth image", false, ArDepthCrop.inside(WIDE.of(0.5, 0.05)));
        expect("sensor middle lies inside", true, ArDepthCrop.inside(WIDE.of(0.5, 0.5)));
        float[] textureInImage = GlGeometry.textureCornersInImage(IMAGE_IN_WIDE_TEXTURE);
        for (int at = 0; at < 8; at += 2) {
            double[] corner = WIDE.of(textureInImage[at], textureInImage[at + 1]);
            near("texture corner " + at / 2 + " is the depth image corner, x", at % 4 == 0 ? 0 : 1, corner[0]);
            near("texture corner " + at / 2 + " is the depth image corner, y", at < 4 ? 0 : 1, corner[1]);
        }
        expect("log names the covered sensor rectangle", "sensor 0.000,0.125-1.000,0.875", WIDE.describe());
        double[] same = ArDepthCrop.WHOLE.of(0.2, 0.9);
        near("same shape: depth share is the sensor share, x", 0.2, same[0]);
        near("same shape: depth share is the sensor share, y", 0.9, same[1]);
        expect("degenerate corners: whole", "sensor 0.000,0.000-1.000,1.000", ArDepthCrop.fromImageCornersInTexture(new float[8]).describe());
        expect("no corners: whole", "sensor 0.000,0.000-1.000,1.000", ArDepthCrop.fromImageCornersInTexture(null).describe());
        ArDepthCrop flipped = ArDepthCrop.fromImageCornersInTexture(new float[] {1, 0, 0, 0, 1, 1, 0, 1});
        near("a mirrored texture mirrors x", 0.8, flipped.of(0.2, 0.4)[0]);
    }

    // A sensor point drawn through the pane's fit (window, zoom, steady shift, turn) samples depth at its place in the
    // texture's crop.
    private static void depthUvFollowsThePictureForEveryTurnZoomWindowAndSteadyShift() {
        float[] zooms = {1f, 2.5f};
        float[][] steadies = {null, {0.01f, -0.02f, 1.08f}, {-0.03f, 0.015f, 1.08f}};
        double[][] sensorPoints = {{0.1, 0.2}, {0.5, 0.5}, {0.9, 0.7}, {0, 0.875}, {1, 0.125}};
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            float[][] windows = {null, GlGeometry.sharedWindow(GlGeometry.textureCornersInImage(IMAGE_IN_WIDE_TEXTURE), turn)};
            for (float[] window : windows) {
                for (float zoom : zooms) {
                    for (float[] steady : steadies) {
                        for (int view = 0; view < 2; view++) {
                            int viewWidth = view == 0 ? 1080 : 2400;
                            int viewHeight = view == 0 ? 2400 : 1080;
                            PictureFit fit = PictureFit.shown(viewWidth, viewHeight, 0, picture[0], picture[1], window, zoom, steady);
                            for (double[] sensor : sensorPoints) {
                                double[] upright = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
                                float[] pixel = {fit.x((float) upright[0]), fit.y((float) upright[1])};
                                String name = "turn " + turn + " zoom " + zoom + " window " + (window == null ? "whole" : "shared")
                                    + " steady " + (steady == null ? "off" : steady[0] + "") + " view " + view + " sensor " + sensor[0] + "," + sensor[1];
                                float[] uv = ArOcclusion.depthUv(pixel, fit, turn, WIDE);
                                near(name + " u", sensor[0], uv[0]);
                                near(name + " v", (sensor[1] - 0.125) / 0.75, uv[1]);
                                float[] whole = ArOcclusion.depthUv(pixel, fit, turn, ArDepthCrop.WHOLE);
                                near(name + " same shape u", sensor[0], whole[0]);
                                near(name + " same shape v", sensor[1], whole[1]);
                            }
                        }
                    }
                }
            }
        }
        PictureFit portrait = PictureFit.shown(1080, 1440, 0, 480, 640, null, 1f);
        float[] topLeftOfScreen = ArOcclusion.depthUv(new float[] {portrait.x(0), portrait.y(0)}, portrait, 90, WIDE);
        near("portrait (turn 90): the screen's top left is the sensor's bottom left, x", 0, topLeftOfScreen[0]);
        near("portrait (turn 90): the sensor's bottom lies below the depth image", 7.0 / 6, topLeftOfScreen[1]);
    }

    // What the camera texture shows at the edges of the drawn window is what the depth image holds there: the window's
    // corners on screen sample the depth image's corners, for every turn.
    private static void shownWindowEdgesAreTheDepthImageEdges() {
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            float[] window = GlGeometry.sharedWindow(GlGeometry.textureCornersInImage(IMAGE_IN_WIDE_TEXTURE), turn);
            PictureFit fit = PictureFit.shown(1080, 2400, 0, picture[0], picture[1], window, 1f);
            float[] corners = GlGeometry.sharesToPixels(GlGeometry.windowCorners(window), fit);
            float[] uv = ArOcclusion.depthUv(corners, fit, turn, WIDE);
            float[] cameraUv = new float[8];
            float[] sensorCorners = GlGeometry.toSensor(GlGeometry.windowCorners(window), turn);
            for (int at = 0; at < 8; at += 2) {
                cameraUv[at] = sensorCorners[at];
                cameraUv[at + 1] = (float) ((sensorCorners[at + 1] - 0.125) / 0.75);
            }
            for (int at = 0; at < 8; at++) {
                near("turn " + turn + " window corner value " + at + " is a depth image edge", Math.round(uv[at]), uv[at]);
                near("turn " + turn + " window corner value " + at + " matches the camera texture", cameraUv[at], uv[at]);
            }
        }
    }

    private static void depthUvInterpolatesAcrossTheSprite() {
        for (int turn : TURNS) {
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            PictureFit fit = PictureFit.shown(1080, 1600, 0, picture[0], picture[1], new float[] {0f, 0.1f, 1f, 0.9f}, 1.7f, new float[] {0.02f, 0.01f, 1.08f});
            float[] sprite = NpcMath.spriteCorners(500, 1200, 520, 400, 0, -1, 0.4, 30);
            float[] uv = ArOcclusion.depthUv(sprite, fit, turn, WIDE);
            float[] middle = {(sprite[0] + sprite[6]) / 2, (sprite[1] + sprite[7]) / 2};
            float[] middleUv = ArOcclusion.depthUv(middle, fit, turn, WIDE);
            near("turn " + turn + " sprite centre interpolates, x", (uv[0] + uv[6]) / 2, middleUv[0]);
            near("turn " + turn + " sprite centre interpolates, y", (uv[1] + uv[7]) / 2, middleUv[1]);
        }
    }

    // Feet placement and vision anchors read the depth image through the crop: a row of the depth image is found at
    // its sensor height, and points outside the crop give no depth.
    private static void placementDepthUsesTheCrop() {
        int width = 160;
        int height = 90;
        short[] depth = new short[width * height];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                depth[row * width + column] = (short) (1000 + row * 10);
            }
        }
        double sensorY = 0.125 + 0.75 * (60.5 / height);
        near("row 60 at its sensor height", 1.6, WIDE.medianM(depth, width, height, 0.5, sensorY, 2));
        near("the old reading (sensor share as depth share) was another row", 1.0 + 10 * Math.floor(sensorY * height) / 1000, ArMath.medianDepthM(depth, width, height, 0.5, sensorY, 2));
        near("above the crop: no depth", 0, WIDE.medianM(depth, width, height, 0.5, 0.05, 2));
        near("box cut to the crop", 1.0 + 0.01 * 7, WIDE.medianInBoxM(depth, width, height, 0.4, 0.0, 0.6, 0.125 + 0.75 * 15.0 / height));
        near("box fully above the crop: no depth", 0, WIDE.medianInBoxM(depth, width, height, 0.4, 0.0, 0.6, 0.1));
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        ArCameraModel model = ArCameraModel.fromPixels(500, 500, 320, 240, 640, 480);
        double centreY = 0.125 + 0.75 * (30.5 / height);
        VisionBox box = new VisionBox(0.45, centreY - 0.02, 0.1, 0.04);
        ArCapture capture = new ArCapture(identity, model, 0, depth, width, height, WIDE);
        near("vision anchor depth through the crop", 1.3, ArPlacement.anchorRequest(box, capture).depthM);
        expect("the capture keeps its crop for another turn", WIDE, capture.withTurn(90).depthCrop);
    }

    private static void probeLine() {
        int width = 160;
        int height = 90;
        short[] depth = new short[width * height];
        java.util.Arrays.fill(depth, (short) 2500);
        for (int row = 40; row < 50; row++) {
            for (int column = 70; column < 90; column++) {
                depth[row * width + column] = (short) 400;
            }
        }
        float[] corners = {0.3f, 0.9f, 0.7f, 0.9f, 0.3f, 0.1f, 0.7f, 0.1f};
        float[] points = ArOcclusion.pointsOver(corners, ArOcclusion.PROBE_GRID);
        expect("grid of 5 x 5", 50, points.length);
        near("first point is the bottom left cell's middle, x", 0.34, points[0]);
        near("first point is the bottom left cell's middle, y", 0.82, points[1]);
        float[] centre = ArOcclusion.pointsOver(corners, 1);
        near("one cell: the sprite's centre, x", 0.5, centre[0]);
        near("one cell: the sprite's centre, y", 0.5, centre[1]);
        expect("probe line", "ar occlusion probe figure=2.00 m real=2.50 m (min 0.40 m) under figure at uv 0.500,0.500 valid=100%",
            ArOcclusion.probeLine(depth, width, height, points, centre, 2.0));
        short[] empty = new short[width * height];
        expect("probe line without depth", "ar occlusion probe figure=1.25 m real=none (min none) under figure at uv 0.500,0.500 valid=0%",
            ArOcclusion.probeLine(empty, width, height, points, centre, 1.25));
        float[] halfOutside = {0.2f, 1.5f, 0.2f, 0.5f};
        expect("points outside the depth image count as not valid", true,
            ArOcclusion.probeLine(depth, width, height, halfOutside, centre, 2.0).endsWith("valid=50%"));
        expect("no points: no line", null, ArOcclusion.probeLine(depth, width, height, new float[0], centre, 2.0));
    }

    private static void fadeFunction() {
        near("real far behind the figure: shows", 1, ArOcclusion.visibility(5.0, 2.0));
        near("real at the figure (feet on the floor): shows", 1, ArOcclusion.visibility(2.0, 2.0));
        near("real just inside the tolerance: shows", 1, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M, 2.0));
        near("half way through the fade", 0.5, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M - ArOcclusion.FADE_M / 2, 2.0));
        near("past the fade: hidden", 0, ArOcclusion.visibility(2.0 - ArOcclusion.TOLERANCE_M - ArOcclusion.FADE_M, 2.0));
        near("a wall well in front: hidden", 0, ArOcclusion.visibility(1.0, 2.0));
        near("far figure: tolerance is 1 % of its depth", 0.1, ArOcclusion.toleranceM(10.0));
        near("near figure: at least 5 cm", 0.05, ArOcclusion.toleranceM(1.0));
        near("far figure: just inside its tolerance shows", 1, ArOcclusion.visibility(10.0 - 0.1, 10.0));
        near("far figure: half way through the fade", 0.5, ArOcclusion.visibility(10.0 - 0.1 - ArOcclusion.FADE_M / 2, 10.0));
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
        expect("shader uses the Java tolerance", true, lines.contains(String.format(java.util.Locale.ROOT, "float tolerance = max(%.4f, %.4f * v_depth);", ArOcclusion.TOLERANCE_M, ArOcclusion.TOLERANCE_SHARE)));
        expect("shader uses the Java fade", true, lines.contains(String.format(java.util.Locale.ROOT, "(real - v_depth + tolerance + %.4f) / %.4f, 0.0, 1.0)", ArOcclusion.FADE_M, ArOcclusion.FADE_M)));
        expect("shader averages 3x3 texels", true, lines.contains("for (int dy = -1; dy <= 1; dy++) {") && lines.contains("for (int dx = -1; dx <= 1; dx++) {") && lines.contains("v_depthUv + offset * u_depthTexel"));
        expect("shader weights 1 2 1 (sum 16)", true, lines.contains("float weight = (2.0 - abs(offset.x)) * (2.0 - abs(offset.y));") && lines.contains("color *= seen / 16.0;"));
        int weights = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                weights += (2 - Math.abs(dx)) * (2 - Math.abs(dy));
            }
        }
        expect("weights add up to 16", 16, weights);
        expect("shader decodes low byte (luminance) and high byte (alpha)", true, lines.contains("depthTexel.r * 255.0 + depthTexel.a * 65280.0"));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("figure fragment runs the occlusion lines", true, renderer.contains("+ ArOcclusion.shaderLines()"));
        for (String declaration : new String[] {"uniform sampler2D u_depth;", "uniform float u_occlude;", "uniform vec2 u_depthTexel;", "varying vec2 v_depthUv;", "varying float v_depth;", "attribute vec2 a_depthUv;", "attribute float a_depth;"}) {
            expect("shader declares " + declaration, true, renderer.contains(declaration));
        }
        String depth = body(renderer, "void depth(ByteBuffer millimetres");
        expect("depth uploads as luminance-alpha bytes (core GLES 2)", true, depth.contains("GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE"));
        expect("depth sampled nearest (no blending with unknown samples)", true, depth.contains("GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST") && depth.contains("GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST"));
        expect("depth on texture unit 1", true, depth.contains("GLES20.GL_TEXTURE1"));
        expect("rows with padding are packed", true, depth.contains("if (rowStride != width * 2) {"));
        String figures = body(renderer, "private void drawFigures(");
        String depthUniforms = body(renderer, "private void useDepth(int program)");
        expect("figures use the depth uniforms", true, figures.contains("useFigureProgram(") && body(renderer, "private void useFigureProgram(").contains("useDepth(figureProgram);"));
        expect("occlusion only with a depth image this frame", true, depthUniforms.contains("\"u_occlude\"), depthReady ? 1f : 0f)"));
        expect("depth sampler on unit 1", true, depthUniforms.contains("\"u_depth\"), 1)"));
        expect("depth uv through the same fit and turn, then the crop", true, figures.contains("ArOcclusion.depthUv(sprite, fit, turn, depthCrop)"));
        expect("texel size for the blur", true, depthUniforms.contains("\"u_depthTexel\"), 1f / depthWidth, 1f / depthHeight)"));
        expect("crop handed over", true, body(renderer, "void depthCrop(ArDepthCrop crop)").contains("depthCrop = crop;"));
        expect("feet depth at the bottom, head depth at the top", true, figures.contains("corner < 2 ? figure.feetDepthM : figure.headDepthM"));
        expect("released with the renderer", true, body(renderer, "void release()").contains("depthTexture"));
    }

    private static void arThreadWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        String occlude = body(vision, "private void occlude(");
        expect("depth only with GL, the switch and a figure", true, occlude.contains("ArDrawSettings.occludes(gpu, occlusionWanted) && !figures.isEmpty()"));
        expect("probe after the depth upload", true, occlude.indexOf("probe(image, figures.get(0), pictureSize);") > occlude.indexOf("renderer.depth("));
        String probe = body(vision, "private void probe(");
        expect("probe about once a second", true, probe.contains("nextProbeAtMs = nowMs + OCCLUSION_PROBE_EVERY_MS;") && vision.contains("OCCLUSION_PROBE_EVERY_MS = 1000;"));
        expect("probe on the debug log", true, probe.contains("AppLog.debug(line);"));
        expect("probe through the crop", true, probe.contains("shownTurn, depthCrop)"));
        String match = body(vision, "private void matchTexture(");
        expect("crop from ARCore's image corners in the texture", true, match.contains("ArDepthCrop.fromImageCornersInTexture(imageInTexture)") && match.contains("renderer.depthCrop(depthCrop);"));
        expect("crop logged on the debug log", true, match.contains("AppLog.debug(\"ar occlusion depth crop \" + depthCrop.describe());"));
        expect("feet placement depth through the crop", true, body(vision, "private static double depthAt(").contains("depthCropOf(frame).medianM("));
        expect("captures keep the crop", true, body(vision, "private ArCapture capture(").contains("depthCropOf(frame));"));
        expect("crop from IMAGE_NORMALIZED to TEXTURE_NORMALIZED", true, body(vision, "private static ArDepthCrop depthCropOf(").contains("Coordinates2d.IMAGE_NORMALIZED, IMAGE_CORNERS, Coordinates2d.TEXTURE_NORMALIZED"));
        String placement = read("src/local/pcphone/ArPlacement.java");
        expect("vision anchors read depth through the crop", true, placement.contains("capture.depthCrop.medianM(") && placement.contains("capture.depthCrop.medianInBoxM("));
        expect("depth image of this frame", true, occlude.contains("frame.acquireDepthImage16Bits()"));
        expect("no depth yet: figures whole", true, occlude.contains("catch (NotYetAvailableException e)") && occlude.contains("renderer.noDepth();"));
        expect("timed for ar perf", true, occlude.contains("ArMeter.occl.add("));
        String draw = body(vision, "private void drawGpu(");
        expect("depth before drawing", true, draw.indexOf("occlude(frame, figures, size);") >= 0 && draw.indexOf("occlude(frame") < draw.indexOf("renderer.draw("));
        expect("figure depths along the optical axis", true, body(vision, "private List<ArGlRenderer.Figure> figures(").contains("ArOcclusion.cameraDepthM(feet, pose)") && body(vision, "private List<ArGlRenderer.Figure> figures(").contains("feetDepthM, ArOcclusion.cameraDepthM(head, pose)"));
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
