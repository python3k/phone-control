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

    public static void main(String[] args) {
        displayTurns();
        uprightSizes();
        pictureLandsOnItsFit();
        glProjectionMatchesTheOverlay();
        behindTheCameraIsSkipped();
        viewMatrixInvertsThePose();
        billboardFacesTheCamera();
        figureMatchesTheLongPressBillboard();
        tapsMapThroughTheSameZoomedFit();
        rendererWiring();
        chatPaneWiring();
        fallbackWiring();
        readme();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void displayTurns() {
        expect("portrait, sensor 90", 90, GlGeometry.turnForDisplay(90, 0));
        expect("display 90", 0, GlGeometry.turnForDisplay(90, 90));
        expect("display 180", 270, GlGeometry.turnForDisplay(90, 180));
        expect("display 270", 180, GlGeometry.turnForDisplay(90, 270));
        expect("sensor 270, display 90", 180, GlGeometry.turnForDisplay(270, 90));
        expect("surface rotation degrees", 270, ArScreen.degrees(android.view.Surface.ROTATION_270));
    }

    private static void uprightSizes() {
        expect("turned sideways", "480x640", size(GlGeometry.uprightSize(640, 480, 90)));
        expect("upside down", "640x480", size(GlGeometry.uprightSize(640, 480, 180)));
        expect("as read", "640x480", size(GlGeometry.uprightSize(640, 480, 0)));
    }

    private static void pictureLandsOnItsFit() {
        PictureFit fit = PictureFit.shown(600, 400, 0, 480, 640, 1.7f);
        float[] m = GlGeometry.pictureToSurface(fit, 600, 400);
        float[] bottomLeft = GlGeometry.apply(m, -1, -1, 0, 1);
        float[] topRight = GlGeometry.apply(m, 1, 1, 0, 1);
        near("left edge", fit.left, (bottomLeft[0] + 1) / 2 * 600);
        near("bottom edge", fit.top + fit.height, (1 - bottomLeft[1]) / 2 * 400);
        near("right edge", fit.left + fit.width, (topRight[0] + 1) / 2 * 600);
        near("top edge", fit.top, (1 - topRight[1]) / 2 * 400);
        float[] clip = GlGeometry.apply(m, 0.5f * 3, -0.25f * 3, 0, 3);
        near("works in clip space (w kept)", 3, clip[3]);
    }

    private static void glProjectionMatchesTheOverlay() {
        float[][] poses = {poseAt(0, 0, 0, 0), poseAt(1.2f, 1.4f, -0.5f, 35), poseAt(-2f, 0.3f, 4f, -120)};
        float[][] points = {{0.3f, 0.2f, -2f}, {-0.6f, -0.4f, -3.5f}, {0.1f, 0.9f, -1.2f}};
        for (float[] pose : poses) {
            for (int turn : new int[] {0, 90, 180, 270}) {
                float[] clipFromWorld = GlGeometry.modelViewProjection(pose, MODEL, turn);
                for (float[] local : points) {
                    float[] world = ArMath.transform(pose, local);
                    double[] sensor = ArMath.project(world, MODEL, pose);
                    double[] overlay = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
                    double[] gl = GlGeometry.shares(clipFromWorld, world);
                    near("GL x = overlay x, turn " + turn, overlay[0], gl[0]);
                    near("GL y = overlay y, turn " + turn, overlay[1], gl[1]);
                }
            }
        }
    }

    private static void behindTheCameraIsSkipped() {
        float[] pose = poseAt(0, 0, 0, 0);
        expect("behind", null, GlGeometry.shares(GlGeometry.modelViewProjection(pose, MODEL, 90), new float[] {0, 0, 2}));
        expect("overlay agrees", null, ArMath.project(new float[] {0, 0, 2}, MODEL, pose));
    }

    private static void viewMatrixInvertsThePose() {
        float[] pose = poseAt(1, 2, 3, 47);
        float[] product = GlGeometry.multiply(GlGeometry.rigidInverse(pose), pose);
        float[] identity = GlGeometry.identity();
        near("view times pose is identity", 0, GlGeometry.largestGap(product, identity));
    }

    private static void billboardFacesTheCamera() {
        float[] corners = new float[12];
        GlGeometry.billboardCorners(new float[] {0, 0, 0}, new float[] {0, 1.5f, 3}, 1.7f, 0.8f, corners);
        near("bottom left is left of the feet", -0.4, corners[0]);
        near("bottom right", 0.4, corners[3]);
        near("feet on the ground", 0, corners[1]);
        near("top at the height", 1.7, corners[10]);
        near("faces the camera (no depth across)", 0, corners[5] - corners[2]);
        GlGeometry.billboardCorners(new float[] {1, 0, 1}, new float[] {4, 1.5f, 1}, 2f, 1f, corners);
        near("seen from the side: width along z", 1, Math.abs(corners[5] - corners[2]));
        near("camera above the feet still gives a width", 1, widthOf(cornersAbove()));
    }

    private static void figureMatchesTheLongPressBillboard() {
        float[] pose = poseAt(0.5f, 1.4f, 2f, 15);
        float[] feet = {0.2f, 0f, -1f};
        for (int turn : new int[] {0, 90, 270}) {
            NpcMath.Billboard canvas = NpcMath.billboard(feet, 1.7, pose, MODEL, turn);
            float[] clipFromWorld = GlGeometry.modelViewProjection(pose, MODEL, turn);
            float[] corners = new float[12];
            GlGeometry.billboardCorners(feet, ArMath.translation(pose), 1.7f, 0.6f, corners);
            double[] glFeet = GlGeometry.shares(clipFromWorld, mid(corners, 0, 3));
            double[] glHead = GlGeometry.shares(clipFromWorld, mid(corners, 6, 9));
            near("feet where long press looks, turn " + turn, canvas.feetX, glFeet[0]);
            near("feet y, turn " + turn, canvas.feetY, glFeet[1]);
            near("head where long press looks, turn " + turn, canvas.headX, glHead[0]);
            near("head y, turn " + turn, canvas.headY, glHead[1]);
        }
    }

    private static void tapsMapThroughTheSameZoomedFit() {
        int width = 1080;
        int height = 1300;
        PictureFit fit = PictureFit.shown(width, height, 0, 480, 640, 2.5f);
        float[] surfaceFromPicture = GlGeometry.pictureToSurface(fit, width, height);
        float tapX = 700;
        float tapY = 420;
        double across = fit.across(tapX);
        double down = fit.down(tapY);
        float[] drawn = GlGeometry.apply(surfaceFromPicture, (float) (across * 2 - 1), (float) (1 - down * 2), 0, 1);
        near("GL draws the tapped picture point under the finger (x)", tapX, (drawn[0] + 1) / 2 * width);
        near("GL draws the tapped picture point under the finger (y)", tapY, (1 - drawn[1]) / 2 * height);
    }

    private static void rendererWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("camera texture handed to ARCore", true, vision.contains("session.setCameraTextureName(texture);"));
        expect("OES texture made", true, read("src/local/pcphone/OffscreenGl.java").contains("GL_TEXTURE_EXTERNAL_OES"));
        expect("OES sampled", true, gl.contains("samplerExternalOES") && gl.contains("GL_TEXTURE_EXTERNAL_OES"));
        String match = body(vision, "private void matchGeometry(");
        expect("NDC to texture through ARCore", true, match.contains("Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, corners, Coordinates2d.TEXTURE_NORMALIZED"));
        String draw = body(vision, "private void drawGpu(");
        expect("ARCore view matrix for figures", true, draw.contains("camera.getViewMatrix(viewMatrix, 0)"));
        expect("ARCore projection matrix for figures", true, draw.contains("camera.getProjectionMatrix(projectionMatrix, 0"));
        expect("display rotation honoured", true, body(vision, "private void applyDisplayGeometry(").contains("session.setDisplayGeometry(rotation, size[0], size[1])"));
        expect("GL preview takes no CPU image", false, draw.contains("acquireCameraImage") || body(vision, "private void publishGpu(").contains("acquireCameraImage"));
        expect("CPU image only for pictures and the CPU fallback", 2, count(vision, "frame.acquireCameraImage()"));
        expect("loop uses the GL publish when GL draws", true, body(vision, "private void loop(").contains("publishGpu(camera, tracking)"));
        expect("figures blended", true, gl.contains("GL_ONE_MINUS_SRC_ALPHA"));
        expect("dashed edge for the movable figure", true, gl.contains("u_outlined") && gl.contains("mod(along, u_dash.z)"));
        expect("zoom applied to GL through the pane's fit", true, gl.contains("PictureFit.shown(width, height, 0, pictureWidth, pictureHeight, screen.zoom)"));
        expect("window-capable EGL config", true, read("src/local/pcphone/OffscreenGl.java").contains("EGL14.EGL_WINDOW_BIT"));
        expect("depth stays on", true, vision.contains("config.setDepthMode(Config.DepthMode.AUTOMATIC)"));
    }

    private static void chatPaneWiring() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("pane zoom handed to its GL screen", true, body(page, "private void showZoomed(").contains("arScreen.zoom = digitalZoom(frame)"));
        expect("taps use the same fit", true, body(page, "private void tapOnPicture(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        expect("GL screen under the picture view", true, page.indexOf("cameraPane.addView(arScreen.view") < page.indexOf("cameraPane.addView(cameraView"));
        expect("floating box has a GL screen", true, read("src/local/pcphone/CameraPreview.java").contains("new ArScreen(context, false)"));
        expect("GL screen hidden when the camera goes", true, body(page, "private void showCameraPane(").contains("arScreen.show(false)"));
    }

    private static void fallbackWiring() {
        String vision = read("src/local/pcphone/ArVision.java");
        expect("GL init failure logged, CPU path kept", true, body(vision, "private ArGlRenderer startRenderer(").contains("ar gpu off, CPU picture path"));
        expect("GL failure while running falls back", true, body(vision, "private void drawGpu(").contains("gpuOff("));
        expect("CPU publish still there", true, body(vision, "private void publish(").contains("uprightBitmap"));
        expect("own geometry when ARCore's differs", true, body(vision, "private void matchGeometry(").contains("GlGeometry.modelViewProjection(pose, model(camera), shownTurn)"));
        expect("status shows the path", true, read("src/local/pcphone/NpcCommand.java").contains("\"ar_preview\""));
    }

    private static void readme() {
        String readme = read("README.md");
        expect("README GPU path", true, readme.contains("GPU path"));
        expect("README status fields", true, readme.contains("`ar_preview`") && readme.contains("`ar_ms_gl`"));
    }

    private static float[] cornersAbove() {
        float[] corners = new float[12];
        GlGeometry.billboardCorners(new float[] {0, 0, 0}, new float[] {0, 3, 0}, 1f, 1f, corners);
        return corners;
    }

    private static double widthOf(float[] corners) {
        return Math.hypot(corners[3] - corners[0], corners[5] - corners[2]);
    }

    private static float[] mid(float[] corners, int a, int b) {
        return new float[] {(corners[a] + corners[b]) / 2, (corners[a + 1] + corners[b + 1]) / 2, (corners[a + 2] + corners[b + 2]) / 2};
    }

    private static String size(int[] size) {
        return size[0] + "x" + size[1];
    }

    // A camera at (x, y, z), turned yaw degrees to the left about world up (column-major, as Pose.toMatrix).
    private static float[] poseAt(float x, float y, float z, double yawDegrees) {
        float c = (float) Math.cos(Math.toRadians(yawDegrees));
        float s = (float) Math.sin(Math.toRadians(yawDegrees));
        return new float[] {c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, x, y, z, 1};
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
