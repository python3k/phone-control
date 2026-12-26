package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArGpuCheck {

    private static int checks;
    private static int failures;
    private static final ArCameraModel MODEL = ArCameraModel.fromPixels(500, 510, 330, 235, 640, 480);
    private static final double CLOSE = 1e-4;

    // The phone's CPU image (640x480, 4:3) and GPU texture (1920x1080, 16:9) of the same lens: the texture keeps the full
    // sensor width and crops its height (180 of 1440 rows at each side), as the S21+ log shows.
    private static final ArCameraModel TEXTURE = ArCameraModel.fromPixels(1500, 1530, 990, 525, 1920, 1080);

    public static void main(String[] args) {
        displayTurns();
        uprightSizes();
        textureWindowIsThePartBothShow();
        windowFillsThePaneWithoutStretching();
        sameShapeTextureShowsTheWholePicture();
        cpuFramesKeepTheWholePicture();
        spriteFacesTheScreen();
        spriteIsWhatLongPressTests();
        tapsMapToThePictureUnderTheFinger();
        outlineOnlyWhileMovable();
        rendererWiring();
        chatPaneWiring();
        fallbackWiring();
        badgeShowsThePath();
        badgeWiring();
        gpuFramesHaveNoBitmap();
        readme();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void displayTurns() {
        expect("portrait, sensor 90", 90, DisplayTurn.pictureTurn(90, 0));
        expect("display 90", 0, DisplayTurn.pictureTurn(90, 90));
        expect("display 180", 270, DisplayTurn.pictureTurn(90, 180));
        expect("display 270", 180, DisplayTurn.pictureTurn(90, 270));
        String vision = read("src/local/pcphone/ArVision.java");
        String follow = body(vision, "private void followDisplay(");
        expect("one source of truth for the turn: DisplayTurn", true, follow.contains("DisplayTurn.degrees()")
            && !vision.contains("ArScreen.displayRotation") && !read("src/local/pcphone/ArScreen.java").contains("displayRotation"));
        expect("GL view sized like the texture turned with the display", true,
            follow.contains("GlGeometry.uprightSize(textureWidth, textureHeight, DisplayTurn.pictureTurn(sensorOrientation, degrees))"));
        expect("CPU view sized like the image, as before", true, follow.contains("DisplayTurn.viewSize(degrees, DISPLAY_WIDTH, DISPLAY_HEIGHT)"));
        expect("a new display geometry re-matches the texture window", true, follow.contains("geometryNew = true;"));
        expect("GL picture turn from the display geometry", true, body(vision, "private void drawGpu(").contains("shownTurn = DisplayTurn.pictureTurn(sensorOrientation, geometryDegrees);"));
        expect("GL overlay view turned the same way", true, body(vision, "private void publishGpu(").contains("DisplayTurn.shownTurn(geometryDegrees)"));
        expect("CPU publish turned the same way", true, body(vision, "private void publish(").contains("DisplayTurn.pictureTurn(sensorOrientation, geometryDegrees)"));
        expect("falling back to CPU re-sizes ARCore's view", true, body(vision, "private void gpuOff(").contains("geometryDegrees = NO_GEOMETRY;"));
        String loop = body(vision, "private void loop(");
        expect("paced loop kept with GL", true, loop.contains("pace.fresh(frame.getTimestamp(), System.nanoTime())")
            && loop.contains("Thread.sleep(pace.sleepMs(System.nanoTime()))") && loop.contains("drawGpu(frame, camera, tracking)"));
        expect("GL draws only on fresh frames", true, loop.indexOf("drawGpu(") > loop.indexOf("if (fresh) {") && loop.indexOf("drawGpu(") < loop.indexOf("} else if (renderer != null) {"));
        expect("both frames and gl in the perf line", true, read("src/local/pcphone/ArMeter.java").contains("frames=%.1f") && read("src/local/pcphone/ArMeter.java").contains("gl=%.1f/%.1f"));
        String figures = body(vision, "private List<ArGlRenderer.Figure> figures(");
        expect("GL sprite uses the figure's own height", true, figures.contains("NpcStage.shared.heightFor(id)")
            && figures.contains("NpcMath.billboard(feet, heightM, pose, model, shownTurn)"));
        expect("GL figures follow the current anchors (drag, Undo)", true, figures.contains("Map<Long, float[]> points = npcPoints();") && body(vision, "private Map<Long, float[]> npcPoints()").contains("entry.getValue().getPose().getTranslation()")
            && body(vision, "void restoreNpc(").contains("npcAnchors.put(npcId, anchor)"));
    }

    private static void uprightSizes() {
        expect("turned sideways", "480x640", size(GlGeometry.uprightSize(640, 480, 90)));
        expect("upside down", "640x480", size(GlGeometry.uprightSize(640, 480, 180)));
        expect("as read", "640x480", size(GlGeometry.uprightSize(640, 480, 0)));
    }

    private static void textureWindowIsThePartBothShow() {
        float[] window = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), 90);
        near("portrait: the texture's cropped sensor rows are the picture's sides (left)", 0.125, window[0]);
        near("right", 0.875, window[2]);
        near("full height (top)", 0, window[1]);
        near("bottom", 1, window[3]);
        float[] landscape = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), 0);
        near("landscape: cropped rows at the top", 0.125, landscape[1]);
        near("landscape: and bottom", 0.875, landscape[3]);
        for (int turn : new int[] {0, 90, 180, 270}) {
            float[] uv = windowUv(GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), turn), turn, TEXTURE);
            near("texture coordinates inside 0..1, turn " + turn, 0, GlGeometry.outsideUnit(uv));
            near("the window uses the whole texture, turn " + turn, 1, spread(uv));
        }
        float[] imageInTexture = new float[8];
        float[] imageCorners = {0, 0, 1, 0, 0, 1, 1, 1};
        for (int at = 0; at < 8; at += 2) {
            double[] texel = imageToTexture(imageCorners[at], imageCorners[at + 1], TEXTURE);
            imageInTexture[at] = (float) texel[0];
            imageInTexture[at + 1] = (float) texel[1];
        }
        float[] inverted = GlGeometry.textureCornersInImage(imageInTexture);
        float[] direct = textureCornersInImage(TEXTURE);
        for (int at = 0; at < 8; at++) {
            near("texture corners in the image from ARCore's image-to-texture corners, " + at, direct[at], inverted[at]);
        }
        float[] swapped = GlGeometry.textureCornersInImage(new float[] {0.9f, 0.1f, 0.9f, 0.8f, 0.2f, 0.1f, 0.2f, 0.8f});
        float[] textureCorners = {0, 0, 1, 0, 0, 1, 1, 1};
        for (int at = 0; at < 8; at += 2) {
            near("a quarter-turned mapping inverts too (x), corner " + at / 2, textureCorners[at], 0.9f - 0.7f * swapped[at + 1]);
            near("y, corner " + at / 2, textureCorners[at + 1], 0.1f + 0.7f * swapped[at]);
        }
        expect("a degenerate mapping gives nothing", null, GlGeometry.textureCornersInImage(new float[8]));
        float[] wider = GlGeometry.sharedWindow(new float[] {-0.2f, 0.1f, 1.2f, 0.1f, -0.2f, 0.9f, 1.2f, 0.9f}, 0);
        expect("a texture wider than the picture is cut to it", "0.0,0.1,1.0,0.9", String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f,%.1f", wider[0], wider[1], wider[2], wider[3]));
        float[] clamped = GlGeometry.clampToUnit(new float[] {-0.167f, 0.5f, 1.167f, 1f});
        near("clamped below", 0, clamped[0]);
        near("clamped above", 1, clamped[2]);
        near("inside kept", 0.5, clamped[1]);
        near("outside measured", 0.167, GlGeometry.outsideUnit(new float[] {-0.167f, 0.5f, 1.1f}));
    }

    private static void windowFillsThePaneWithoutStretching() {
        int[][] panes = {{475, 550, 90}, {1080, 2400, 90}, {2400, 1080, 0}, {600, 900, 90}};
        for (int[] pane : panes) {
            int turn = pane[2];
            int[] picture = GlGeometry.uprightSize(640, 480, turn);
            float[] window = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), turn);
            for (float zoom : new float[] {1f, 2.3f}) {
                String name = pane[0] + "x" + pane[1] + " zoom " + zoom;
                PictureFit fit = PictureFit.shown(pane[0], pane[1], 0, picture[0], picture[1], window, zoom);
                near("one scale both ways (picture), " + name, fit.width / picture[0], fit.height / picture[1]);
                expect("window covers the pane, no bars (left), " + name, true, fit.x(window[0]) <= 0.01f);
                expect("right, " + name, true, fit.x(window[2]) >= pane[0] - 0.01f);
                expect("top, " + name, true, fit.y(window[1]) <= 0.01f);
                expect("bottom, " + name, true, fit.y(window[3]) >= pane[1] - 0.01f);
                if (zoom == 1f) {
                    boolean snug = Math.abs(fit.x(window[0])) < 0.01f || Math.abs(fit.y(window[1])) < 0.01f;
                    expect("cropped no more than needed, " + name, true, snug);
                }
                float[] quad = GlGeometry.sharesToPixels(GlGeometry.windowCorners(window), fit);
                float[] uv = windowUv(window, turn, TEXTURE);
                double across = Math.hypot(quad[2] - quad[0], quad[3] - quad[1]) / Math.hypot((uv[2] - uv[0]) * 1920, (uv[3] - uv[1]) * 1080);
                double down = Math.hypot(quad[4] - quad[0], quad[5] - quad[1]) / Math.hypot((uv[4] - uv[0]) * 1920, (uv[5] - uv[1]) * 1080);
                near("a texel is as wide as it is tall on screen (no stretch), " + name, across, down);
            }
        }
    }

    private static void sameShapeTextureShowsTheWholePicture() {
        ArCameraModel matching = ArCameraModel.fromPixels(1500, 1530, 990, 705, 1920, 1440);
        float[] window = GlGeometry.sharedWindow(textureCornersInImage(matching), 90);
        expect("same view: the whole picture", "0.00,0.00,1.00,1.00", String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f,%.2f", window[0], window[1], window[2], window[3]));
        near("same view: texture coordinates are the corners", 1, spread(windowUv(window, 90, matching)));
    }

    private static void cpuFramesKeepTheWholePicture() {
        PictureFit cpu = PictureFit.shown(475, 550, 0, 480, 640, null, 1f);
        PictureFit inside = PictureFit.inside(475, 550, 0, 480, 640);
        near("CPU frames: fitted whole as before", inside.width, cpu.width);
        near("CPU frames: left", inside.left, cpu.left);
    }

    private static void spriteFacesTheScreen() {
        int[] picture = GlGeometry.uprightSize(640, 480, 90);
        float[] window = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), 90);
        PictureFit fit = PictureFit.shown(475, 550, 0, picture[0], picture[1], window, 1f);
        float[] feet = {0.3f, 0f, -2.5f};
        for (double pitch : new double[] {-40, -15, 0, 20}) {
            float[] pose = pose(0, 1.4f, 0, 10, pitch, -90);
            NpcMath.Billboard b = NpcMath.billboard(feet, 1.7, pose, MODEL, 90);
            float[] sprite = ArGlRenderer.spriteOnSurface(b, 0.45, 0, fit);
            String name = "pitch " + pitch;
            near("left edge vertical, " + name, sprite[0], sprite[4]);
            near("right edge vertical, " + name, sprite[2], sprite[6]);
            near("bottom level, " + name, sprite[1], sprite[3]);
            near("feet on the projected anchor (x), " + name, fit.x((float) b.feetX), (sprite[0] + sprite[2]) / 2);
            near("feet on the projected anchor (y), " + name, fit.y((float) b.feetY), sprite[1]);
            double tall = Math.hypot(fit.x((float) b.headX) - fit.x((float) b.feetX), fit.y((float) b.headY) - fit.y((float) b.feetY));
            near("as tall as the projected head-feet line, " + name, tall, sprite[1] - sprite[5]);
            near("top as wide as the bottom (no keystone), " + name, sprite[2] - sprite[0], sprite[6] - sprite[4]);
            near("width by the picture's shape, " + name, tall * 0.45, sprite[2] - sprite[0]);
        }
        for (double roll : new double[] {-70, -110}) {
            NpcMath.Billboard b = NpcMath.billboard(feet, 1.7, pose(0, 1.4f, 0, 10, -20, roll), MODEL, 90);
            float[] sprite = ArGlRenderer.spriteOnSurface(b, 0.45, 0, fit);
            double lean = Math.toDegrees(Math.atan2(Math.abs(sprite[4] - sprite[0]), sprite[1] - sprite[5]));
            expect("a phone rolled 20 degrees stands the sprite along world up, roll " + roll, true, Math.abs(lean - 20) < 0.5);
            double dot = (sprite[2] - sprite[0]) * (sprite[4] - sprite[0]) + (sprite[3] - sprite[1]) * (sprite[5] - sprite[1]);
            double sides = Math.hypot(sprite[2] - sprite[0], sprite[3] - sprite[1]) * Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]);
            expect("still a rectangle, roll " + roll, true, Math.abs(dot / sides) < 1e-4);
        }
        NpcMath.Billboard down = NpcMath.billboard(new float[] {0.01f, 0f, 0.3f}, 0.5, pose(0, 1.4f, 0, 0, -90, -90), MODEL, 90);
        expect("looking straight down still gives a direction", true, down != null && Math.abs(Math.hypot(down.upX, down.upY) - 1) < 1e-6);
        expect("too small to draw", null, ArGlRenderer.spriteOnSurface(new NpcMath.Billboard(0.5, 0.5, 0.5, 0.5, 3, 0, -1), 0.5, 0, fit));
    }

    private static void spriteIsWhatLongPressTests() {
        int[] picture = GlGeometry.uprightSize(640, 480, 90);
        float[] window = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), 90);
        PictureFit fit = PictureFit.shown(475, 550, 0, picture[0], picture[1], window, 1.6f);
        NpcMath.Billboard b = NpcMath.billboard(new float[] {0f, 0f, -2f}, 1.7, pose(0, 1.4f, 0, 0, -20, -90), MODEL, 90);
        float[] s = ArGlRenderer.spriteOnSurface(b, 0.4, 0, fit);
        float[][] inside = {{lerp(s[0], s[2], 0.05f), lerp(s[1], s[5], 0.05f)}, {lerp(s[0], s[2], 0.95f), lerp(s[1], s[5], 0.95f)}, {lerp(s[0], s[2], 0.5f), lerp(s[1], s[5], 0.5f)}};
        float[][] outside = {{s[0] - 4, lerp(s[1], s[5], 0.5f)}, {s[2] + 4, lerp(s[1], s[5], 0.5f)}, {lerp(s[0], s[2], 0.5f), s[5] - 4}, {lerp(s[0], s[2], 0.5f), s[1] + 4}};
        for (float[] at : inside) {
            expect("long press on the drawn sprite hits it", true, covers(b, 0.4, fit.across(at[0]), fit.down(at[1]), picture));
        }
        for (float[] at : outside) {
            expect("long press just beside the drawn sprite misses it", false, covers(b, 0.4, fit.across(at[0]), fit.down(at[1]), picture));
        }
    }

    private static void tapsMapToThePictureUnderTheFinger() {
        int[] picture = GlGeometry.uprightSize(640, 480, 90);
        float[] window = GlGeometry.sharedWindow(textureCornersInImage(TEXTURE), 90);
        int width = 475;
        int height = 550;
        PictureFit fit = PictureFit.shown(width, height, 0, picture[0], picture[1], window, 2f);
        float[] quad = GlGeometry.sharesToPixels(GlGeometry.windowCorners(window), fit);
        float[] uv = windowUv(window, 90, TEXTURE);
        for (float[] tap : new float[][] {{30, 40}, {237, 275}, {460, 530}}) {
            double across = fit.across(tap[0]);
            double down = fit.down(tap[1]);
            expect("a tap in the pane lands in the picture", true, across >= 0 && across <= 1 && down >= 0 && down <= 1);
            double[] sensor = ArMath.uprightToSensor(across, down, 90);
            double[] tapTexel = imageToTexture(sensor[0], sensor[1], TEXTURE);
            float sx = (tap[0] - quad[0]) / (quad[2] - quad[0]);
            float sy = (tap[1] - quad[5]) / (quad[1] - quad[5]);
            float u = lerp(lerp(uv[4], uv[6], sx), lerp(uv[0], uv[2], sx), sy);
            float v = lerp(lerp(uv[5], uv[7], sx), lerp(uv[1], uv[3], sx), sy);
            near("GL shows, under the finger, the texture point the tap places at (u)", tapTexel[0], u);
            near("v", tapTexel[1], v);
        }
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("taps use the pane's fit", true, body(page, "private void tapOnPicture(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        expect("the pane's fit is the frame's (window for GL)", true, body(page, "private PictureFit shownFit(").contains("frame.fitIn(width, height, 0, digitalZoom(frame))"));
        expect("floating box overlay uses the frame's fit", true, read("src/local/pcphone/CameraPreview.java").contains("shown.fitIn(width, height, border, 1f)"));
        expect("GL uses the same fit with the window", true, read("src/local/pcphone/ArGlRenderer.java").contains("PictureFit.shown(width, height, 0, pictureWidth, pictureHeight, shown, screen.zoom, steady)"));
        expect("ARCore's view holds the whole texture for the hit test", true, body(read("src/local/pcphone/ArVision.java"), "private void followDisplay(").contains("GlGeometry.uprightSize(textureWidth, textureHeight,"));
    }

    private static void outlineOnlyWhileMovable() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("outlined only while placing (movable, not fixed)", true, body(stage, "private void changed(").contains("outlinedNow = placing() ? movableId : NONE;"));
        expect("fix is final: the figure is no longer movable, so no outline", true, body(stage, "void fix(").contains("forgetMovable();") && body(stage, "void fix(").contains("changed();"));
        String vision = read("src/local/pcphone/ArVision.java");
        String figures = body(vision, "private List<ArGlRenderer.Figure> figures(");
        expect("GL figure outlined from the stage each frame", true, figures.contains("NpcStage.shared.outlined(id)"));
        expect("outline changes logged", true, figures.contains("ar gpu outline "));
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("dash only under the outline flag", true, gl.contains("if (u_outlined > 0.5)") && gl.contains("figure.outlined ? 1f : 0f"));
        expect("dash measured on the sprite's screen rectangle", true, gl.contains("v_uv * u_size") && gl.contains("\"u_size\""));
        expect("no derivative-based dash any more", false, gl.contains("fwidth"));
    }

    private static void rendererWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("camera texture handed to ARCore", true, vision.contains("session.setCameraTextureName(texture);"));
        expect("OES texture made", true, read("src/local/pcphone/OffscreenGl.java").contains("GL_TEXTURE_EXTERNAL_OES"));
        expect("OES sampled", true, gl.contains("samplerExternalOES") && gl.contains("GL_TEXTURE_EXTERNAL_OES"));
        String match = body(vision, "private void matchTexture(");
        expect("image corners into the texture through ARCore", true, match.contains("Coordinates2d.IMAGE_NORMALIZED, IMAGE_CORNERS, Coordinates2d.TEXTURE_NORMALIZED"));
        expect("texture corners in the image from their inverse", true, match.contains("GlGeometry.textureCornersInImage(imageInTexture)"));
        expect("window corners back to texture coordinates through ARCore", true, match.contains("Coordinates2d.IMAGE_NORMALIZED, GlGeometry.toSensor(") && match.contains("Coordinates2d.TEXTURE_NORMALIZED, uv)"));
        expect("texture coordinates clamped", true, body(gl, "void cameraUv(").contains("GlGeometry.clampToUnit(uv)"));
        String draw = body(vision, "private void drawGpu(");
        expect("figures through the CPU image's camera model", true, body(vision, "private List<ArGlRenderer.Figure> figures(").contains("NpcMath.billboard(feet, heightM, pose, model, shownTurn)"));
        expect("no ARCore projection matrix any more", false, vision.contains("getProjectionMatrix"));
        expect("display rotation honoured", true, body(vision, "private void followDisplay(").contains("session.setDisplayGeometry(degrees / 90, size[0], size[1])"));
        expect("GL preview takes no CPU image", false, draw.contains("acquireCameraImage") || body(vision, "private void publishGpu(").contains("acquireCameraImage"));
        expect("CPU image only for pictures and the CPU fallback", 2, count(vision, "frame.acquireCameraImage()"));
        expect("loop uses the GL publish when GL draws", true, body(vision, "private void loop(").contains("publishGpu(camera, tracking)"));
        expect("pane frames carry the window", true, body(vision, "private void publishGpu(").contains("PreviewFrame.drawnByGpu(size[0], size[1], shownTurn, window, steadyNow)"));
        expect("figures blended", true, gl.contains("GL_ONE_MINUS_SRC_ALPHA"));
        expect("window-capable EGL config", true, read("src/local/pcphone/OffscreenGl.java").contains("EGL14.EGL_WINDOW_BIT"));
        expect("depth stays on", true, vision.contains("config.setDepthMode(Config.DepthMode.AUTOMATIC)"));
    }

    private static void chatPaneWiring() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("pane zoom handed to its GL screen", true, body(page, "private void showZoomed(").contains("arScreen.zoom = digitalZoom(frame)"));
        expect("GL screen under the picture view", true, page.indexOf("cameraPane.addView(arScreen.view") < page.indexOf("cameraPane.addView(cameraView"));
        expect("floating box has a GL screen", true, read("src/local/pcphone/CameraPreview.java").contains("new ArScreen(context, false)"));
        expect("GL screen hidden when the camera goes", true, body(page, "private void showCameraPane(").contains("arScreen.show(false)"));
        expect("a new window re-lays the pane", true, body(read("src/local/pcphone/PreviewFrame.java"), "static final class Gpu ").contains("Arrays.equals(((Gpu) other).window, window)"));
    }

    private static void fallbackWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        expect("GL init failure logged, CPU path kept", true, body(vision, "private ArGlRenderer startRenderer(").contains("ar gpu off, CPU picture path"));
        expect("GL failure while running falls back", true, body(vision, "private void drawGpu(").contains("gpuOff("));
        expect("CPU publish still there", true, body(vision, "private void publish(").contains("uprightBitmap"));
        expect("status shows the path", true, read("src/local/pcphone/NpcCommand.java").contains("\"ar_preview\""));
    }

    private static void badgeShowsThePath() {
        expect("off: AR alone", "AR", ArBadge.of(false, "off", false).text());
        expect("off even if a stale path", ArBadge.OFF, ArBadge.of(false, "gl", true));
        expect("gl", "AR \u00b7 GPU", ArBadge.of(true, "gl", false).text());
        expect("cpu with an AR picture shown", "AR \u00b7 CPU", ArBadge.of(true, "cpu", true).text());
        expect("not set up yet: no CPU claim", ArBadge.STARTING, ArBadge.of(true, "cpu", false));
        expect("switching: AR alone", "AR", ArBadge.of(true, "off", false).text());
        expect("fallback: GPU then CPU", ArBadge.CPU, ArBadge.of(true, "cpu", true));
        expect("switched off live", ArBadge.OFF, ArBadge.of(false, "off", true));
        expect("descriptions differ", 4L, java.util.Arrays.stream(ArBadge.values()).map(b -> b.description).distinct().count());
    }

    private static void badgeWiring() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String show = body(page, "private void showArBadge()");
        expect("badge reads the running path", true, show.contains("ArBadge.of(CameraService.arRunning(), CameraService.arPreviewPath(), arPictureShown)"));
        expect("AR picture means a CPU frame from AR", true, show.contains("frame instanceof PreviewFrame.Cpu && frame.fromAr"));
        expect("GPU suffix blue, CPU grey", true, show.contains("badge == ArBadge.GPU ? GPU_BLUE : GREY"));
        expect("AR green unless off", true, show.contains("badge == ArBadge.OFF ? GREY : GREEN"));
        expect("blue from the mockup", true, page.contains("GPU_BLUE = Color.parseColor(\"#4CC3FF\")"));
        expect("each frame refreshes the badge", true, body(page, "private void showCameraFrame(").contains("showArBadge();"));
        expect("pane refresh too", true, body(page, "private void showVisionButtons()").contains("showArBadge();"));
    }

    private static void readme() {
        String readme = read("README.md");
        expect("README GPU path", true, readme.contains("GPU path"));
        expect("README window", true, readme.contains("ar gpu window"));
        expect("README badge", true, readme.contains("\"AR \u00b7 GPU\"") && readme.contains("\"AR \u00b7 CPU\""));
        expect("README status fields", true, readme.contains("`ar_preview`") && readme.contains("`ar_ms_gl`"));
    }

    // Where the texture's corners lie in the CPU image (sensor shares), as ARCore's transformCoordinates2d gives them
    // for two pinhole views of one lens.
    private static float[] textureCornersInImage(ArCameraModel texture) {
        float[] corners = {0, 0, 1, 0, 0, 1, 1, 1};
        float[] inImage = new float[8];
        for (int at = 0; at < 8; at += 2) {
            inImage[at] = (float) (MODEL.cx + MODEL.fx * (corners[at] - texture.cx) / texture.fx);
            inImage[at + 1] = (float) (MODEL.cy + MODEL.fy * (corners[at + 1] - texture.cy) / texture.fy);
        }
        return inImage;
    }

    private static double[] imageToTexture(double x, double y, ArCameraModel texture) {
        return new double[] {texture.cx + texture.fx * (x - MODEL.cx) / MODEL.fx, texture.cy + texture.fy * (y - MODEL.cy) / MODEL.fy};
    }

    // The texture coordinates ArVision.matchTexture asks ARCore for: the window's corners, through the sensor image.
    private static float[] windowUv(float[] window, int turn, ArCameraModel texture) {
        float[] sensor = GlGeometry.toSensor(GlGeometry.windowCorners(window), turn);
        float[] uv = new float[8];
        for (int at = 0; at < 8; at += 2) {
            double[] texel = imageToTexture(sensor[at], sensor[at + 1], texture);
            uv[at] = (float) texel[0];
            uv[at + 1] = (float) texel[1];
        }
        return uv;
    }

    private static double spread(float[] uv) {
        float lowU = 1;
        float highU = 0;
        float lowV = 1;
        float highV = 0;
        for (int at = 0; at < 8; at += 2) {
            lowU = Math.min(lowU, uv[at]);
            highU = Math.max(highU, uv[at]);
            lowV = Math.min(lowV, uv[at + 1]);
            highV = Math.max(highV, uv[at + 1]);
        }
        return Math.min(highU - lowU, highV - lowV);
    }

    private static boolean covers(NpcMath.Billboard b, double widthPerHeight, double across, double down, int[] picture) {
        float[] corners = NpcMath.spriteCorners(b.feetX * picture[0], b.feetY * picture[1], b.headX * picture[0], b.headY * picture[1], b.upX, b.upY, widthPerHeight);
        return NpcMath.covers(corners, across * picture[0], down * picture[1]);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    // A camera at (x, y, z): yaw degrees to the left about world up, pitch degrees up about its right, roll degrees
    // about its view axis (-90: the sensor's x axis points down, a portrait back camera with sensor orientation 90).
    private static float[] pose(float x, float y, float z, double yawDegrees, double pitchDegrees, double rollDegrees) {
        double[][] r = times(times(rotation(1, yawDegrees), rotation(0, pitchDegrees)), rotation(2, rollDegrees));
        return new float[] {
            (float) r[0][0], (float) r[1][0], (float) r[2][0], 0,
            (float) r[0][1], (float) r[1][1], (float) r[2][1], 0,
            (float) r[0][2], (float) r[1][2], (float) r[2][2], 0,
            x, y, z, 1
        };
    }

    private static double[][] rotation(int axis, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        switch (axis) {
            case 0:
                return new double[][] {{1, 0, 0}, {0, c, -s}, {0, s, c}};
            case 1:
                return new double[][] {{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
            default:
                return new double[][] {{c, -s, 0}, {s, c, 0}, {0, 0, 1}};
        }
    }

    private static double[][] times(double[][] a, double[][] b) {
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    out[i][j] += a[i][k] * b[k][j];
                }
            }
        }
        return out;
    }

    private static String size(int[] size) {
        return size[0] + "x" + size[1];
    }

    // A frame drawn with the graphics chip carries only its size: only PreviewFrame.Cpu holds a bitmap, so no caller can
    // read one from a GL frame. A finger on the picture while placing once crashed on frame.picture.getWidth() in grabFigure.
    private static void gpuFramesHaveNoBitmap() {
        PreviewFrame gpu = PreviewFrame.drawnByGpu(1080, 1440, 90, new float[] {0f, 0.1f, 1f, 0.9f});
        expect("a GL frame is the GPU kind", true, gpu instanceof PreviewFrame.Gpu && gpu.onGpu());
        expect("a GL frame keeps its size", "1080x1440", gpu.width + "x" + gpu.height);
        expect("a GL frame is from AR", true, gpu.fromAr);
        PictureFit fit = gpu.fitIn(1080, 1200, 0, 1f);
        double across = fit.across(540);
        double down = fit.down(600);
        expect("a finger on a GL frame maps to the picture", true, across >= 0 && across <= 1 && down >= 0 && down <= 1);
        expect("the base frame has no bitmap field", "", bitmapFields(PreviewFrame.class));
        expect("the GL frame has no bitmap field", "", bitmapFields(PreviewFrame.Gpu.class));
        expect("only the CPU frame holds the bitmap", "picture", bitmapFields(PreviewFrame.Cpu.class));
        expect("no other kind of frame can be made", true, onlyPrivateConstructors(PreviewFrame.class)
            && onlyPrivateConstructors(PreviewFrame.Cpu.class) && onlyPrivateConstructors(PreviewFrame.Gpu.class)
            && java.lang.reflect.Modifier.isFinal(PreviewFrame.Cpu.class.getModifiers())
            && java.lang.reflect.Modifier.isFinal(PreviewFrame.Gpu.class.getModifiers()));
        expect("the CPU frame factory returns the CPU kind", true, factoryReturns("ofPicture", PreviewFrame.Cpu.class));
        expect("the GL frame factory returns the GPU kind", true, factoryReturns("drawnByGpu", PreviewFrame.Gpu.class));
        PreviewFrame other = PreviewFrame.drawnByGpu(1080, 1440, 90, new float[] {0f, 0.2f, 1f, 0.8f});
        expect("a new window is a new shape", false, gpu.sameShape(other));
        expect("the same window is the same shape", true,
            gpu.sameShape(PreviewFrame.drawnByGpu(1080, 1440, 90, new float[] {0f, 0.1f, 1f, 0.9f})));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String grab = body(page, "private void grabFigure(");
        expect("the grab never reads the bitmap", false, grab.contains(".picture"));
        expect("the drag never reads the bitmap", false, body(page, "private void dragFigureTo(").contains(".picture"));
        expect("the chat pane shows the bitmap only of a CPU frame", true, body(page, "private void showCameraFrame(")
            .contains("if (frame instanceof PreviewFrame.Cpu) {\n                    cameraView.setImageBitmap(((PreviewFrame.Cpu) frame).picture);"));
        expect("the floating box shows the bitmap only of a CPU frame", true, body(read("src/local/pcphone/CameraPreview.java"), "private void showFrame(")
            .contains("if (frame instanceof PreviewFrame.Cpu) {\n                    image.setImageBitmap(((PreviewFrame.Cpu) frame).picture);"));
    }

    private static String bitmapFields(Class<?> type) {
        StringBuilder names = new StringBuilder();
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            if (field.getType().getName().equals("android.graphics.Bitmap")) {
                names.append(names.length() == 0 ? "" : ",").append(field.getName());
            }
        }
        return names.toString();
    }

    private static boolean onlyPrivateConstructors(Class<?> type) {
        for (java.lang.reflect.Constructor<?> made : type.getDeclaredConstructors()) {
            if (!made.isSynthetic() && !java.lang.reflect.Modifier.isPrivate(made.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    private static boolean factoryReturns(String name, Class<?> kind) {
        boolean found = false;
        for (java.lang.reflect.Method method : PreviewFrame.class.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                found = true;
                if (method.getReturnType() != kind) {
                    return false;
                }
            }
        }
        return found;
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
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

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > CLOSE * Math.max(1, Math.abs(wanted))) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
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
