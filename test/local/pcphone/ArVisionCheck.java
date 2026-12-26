package local.pcphone;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArVisionCheck {

    private static int checks;
    private static int failures;
    private static final ArCameraModel MODEL = ArCameraModel.fromPixels(500, 500, 320, 240, 640, 480);
    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    public static void main(String[] args) {
        uprightTurnsRoundTrip();
        unprojectProjectRoundTrip();
        sidewaysMoveShiftsThePoint();
        behindTheCameraIsRejected();
        depthFallbacks();
        boxSizeSurvivesTheRoundTrip();
        speedGateHysteresis();
        chipTexts();
        settingDefaultsOffWithConfigKey();
        scanFrameStartsAr();
        autoPause();
        planeFindingDisabled();
        imagesClosed();
        anchorsDetached();
        lensAndFocusDisabled();
        fallbackWhenUnavailable();
        statusAndDiag();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void uprightTurnsRoundTrip() {
        for (int turn : new int[] {0, 90, 180, 270}) {
            double[] sensor = ArMath.uprightToSensor(0.2, 0.7, turn);
            double[] back = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
            near("upright round trip at " + turn, 0.2, back[0]);
            near("upright round trip y at " + turn, 0.7, back[1]);
        }
        double[] corner = ArMath.sensorToUpright(0, 0, 90);
        near("portrait: the sensor's top-left goes to the top-right", 1, corner[0]);
        near("portrait: still at the top", 0, corner[1]);
    }

    private static void unprojectProjectRoundTrip() {
        float[] pose = poseAt(0.3f, 1.2f, -0.5f, 25);
        float[] world = ArMath.unproject(0.31, 0.62, 1.7, MODEL, pose);
        double[] pixel = ArMath.project(world, MODEL, pose);
        near("same pose, same pixel x", 0.31, pixel[0]);
        near("same pose, same pixel y", 0.62, pixel[1]);
        float[] centre = ArMath.unproject(MODEL.cx, MODEL.cy, 2, MODEL, IDENTITY);
        near("the principal point lies straight ahead", -2, centre[2]);
        near("on the axis", 0, centre[0]);
        double along = ArMath.depthAlongRay(1.0, MODEL.cy, 2, MODEL);
        float[] edge = ArMath.unproject(1.0, MODEL.cy, along, MODEL, IDENTITY);
        near("2 m along the ray", 2, Math.sqrt(edge[0] * edge[0] + edge[1] * edge[1] + edge[2] * edge[2]));
    }

    private static void sidewaysMoveShiftsThePoint() {
        float[] world = ArMath.unproject(0.5, 0.5, 2, MODEL, IDENTITY);
        float[] moved = poseAt(1, 0, 0, 0);
        double[] pixel = ArMath.project(world, MODEL, moved);
        near("1 m to the right at 2 m: the point moves left by fx/2", 0.5 - MODEL.fx * 0.5, pixel[0]);
        near("and stays at the same height", 0.5, pixel[1]);
    }

    private static void behindTheCameraIsRejected() {
        float[] world = ArMath.unproject(0.5, 0.5, 2, MODEL, IDENTITY);
        expect("behind the camera", null, ArMath.project(world, MODEL, poseAt(0, 0, 0, 180)));
        expect("too close", null, ArMath.project(new float[] {0, 0, -0.01f}, MODEL, IDENTITY));
        float[] points = ArPlacement.anchorRequest(new VisionBox(0.4, 0.4, 0.2, 0.2), capture(IDENTITY, 90, null)).points;
        expect("no box behind the camera", null, ArPlacement.place(points, poseAt(0, 0, 0, 180), MODEL, 90));
    }

    private static void depthFallbacks() {
        short[] depth = new short[160 * 120];
        java.util.Arrays.fill(depth, (short) 1500);
        ArPlacement.Request measured = ArPlacement.anchorRequest(new VisionBox(0.45, 0.45, 0.1, 0.1), capture(IDENTITY, 0, depth));
        near("depth from the window", 1.5, measured.depthM);
        expect("not approx", false, measured.approx);
        short[] holey = new short[160 * 120];
        for (int row = 20; row < 100; row++) {
            for (int column = 20; column < 140; column++) {
                holey[row * 160 + column] = 3000;
            }
        }
        for (int row = 50; row < 70; row++) {
            for (int column = 70; column < 90; column++) {
                holey[row * 160 + column] = 0;
            }
        }
        ArPlacement.Request boxed = ArPlacement.anchorRequest(new VisionBox(0.2, 0.2, 0.6, 0.6), capture(IDENTITY, 0, holey));
        near("no depth at the centre: the median in the box", 3, boxed.depthM);
        ArPlacement.Request none = ArPlacement.anchorRequest(new VisionBox(0.45, 0.45, 0.1, 0.1), capture(IDENTITY, 0, null));
        expect("no depth image: approx", true, none.approx);
        near("2 m ahead", -2, none.points[2]);
    }

    private static void boxSizeSurvivesTheRoundTrip() {
        for (int turn : new int[] {0, 90, 270}) {
            VisionBox box = new VisionBox(0.3, 0.2, 0.2, 0.3);
            float[] pose = poseAt(0.1f, 0.2f, 0.3f, 10);
            ArPlacement.Request request = ArPlacement.anchorRequest(box, capture(pose, turn, null));
            VisionBox again = ArPlacement.place(request.points, pose, MODEL, turn);
            near("box x at turn " + turn, box.x, again.x);
            near("box y at turn " + turn, box.y, again.y);
            near("box w at turn " + turn, box.w, again.w);
            near("box h at turn " + turn, box.h, again.h);
        }
    }

    private static void speedGateHysteresis() {
        SpeedGate gate = new SpeedGate();
        gate.feed(3.5, 0);
        expect("one fast sample is not enough", false, gate.paused(0));
        gate.feed(1, 1000);
        gate.feed(3.5, 2000);
        expect("not in a row", false, gate.paused(2000));
        gate.feed(3.5, 3000);
        expect("two in a row pause", true, gate.paused(3000));
        gate.feed(1, 10_000);
        expect("still paused before 30 s", true, gate.paused(32_999));
        expect("resumes 30 s after the last fast sample", false, gate.paused(33_000));
        gate.feed(2.7, 40_000);
        gate.feed(2.7, 41_000);
        expect("walking (under 10 km/h) never pauses", false, gate.paused(41_000));
        gate.feed(3, 50_000);
        gate.feed(3, 51_000);
        gate.feed(3, 70_000);
        expect("a fast sample while paused restarts the quiet time", true, gate.paused(95_000));
        expect("and ends 30 s after it", false, gate.paused(100_000));
        near("the limit is 10 km/h", 10 / 3.6, SpeedGate.LIMIT_MPS);
    }

    private static void chipTexts() {
        expect("starting", "AR starting \u2014 move the phone slowly", ArStatus.chip(ArStatus.Mode.STARTING, "", 0));
        expect("tracking", "AR tracking \u00b7 3 known", ArStatus.chip(ArStatus.Mode.TRACKING, "", 3));
        expect("lost dark", "AR lost \u2014 too dark", ArStatus.chip(ArStatus.Mode.LOST, ArStatus.lostReason("INSUFFICIENT_LIGHT"), 3));
        expect("lost motion", "move slower", ArStatus.lostReason("EXCESSIVE_MOTION"));
        expect("lost detail", "not enough detail", ArStatus.lostReason("INSUFFICIENT_FEATURES"));
        expect("photo", "Full photo \u2014 AR paused", ArStatus.chip(ArStatus.Mode.PAUSED, "", 3));
        expect("moving", "AR paused \u2014 moving fast", ArStatus.chip(ArStatus.Mode.MOVING, "", 3));
        expect("off: the P1 chip", null, ArStatus.chip(ArStatus.Mode.OFF, "", 3));
        expect("unavailable: the P1 chip", null, ArStatus.chip(ArStatus.Mode.UNAVAILABLE, "x", 3));
        expect("green while tracking", ArStatus.GREEN, ArStatus.dot(ArStatus.Mode.TRACKING));
        expect("red when lost", ArStatus.RED, ArStatus.dot(ArStatus.Mode.LOST));
        expect("amber when starting", ArStatus.AMBER, ArStatus.dot(ArStatus.Mode.STARTING));
        expect("amber when paused", ArStatus.AMBER, ArStatus.dot(ArStatus.Mode.PAUSED));
        expect("amber when moving", ArStatus.AMBER, ArStatus.dot(ArStatus.Mode.MOVING));
    }

    private static void settingDefaultsOffWithConfigKey() {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("default off (AR vision parked)", true, voice.contains("static final boolean AR_ANCHOR_DEFAULT = false;"));
        expect("stored key", true, voice.contains("static final String AR_ANCHOR_KEY = \"ar_anchor\";"));
        expect("config key", true, voice.contains("} else if (trimmed.startsWith(\"config ar-anchor \")) {"));
        expect("config tells the camera", true, body(voice, "private void setArAnchor(").contains("CameraService.arSettingChanged();"));
        String settings = read("src/local/pcphone/SettingsActivity.java");
        expect("switch title", true, settings.contains("\"Anchor boxes in 3D (AR)\""));
        expect("small print says parked and off", true, settings.contains("\"Parked, off by default. For Scan frame only; figures use AR without it. Uses about 250 MB memory and more battery\""));
        expect("same command as pcphone config", true, body(settings, "private View arAnchorRow(").contains("\"config ar-anchor \", \"on\", \"off\""));
        expect("default in the screen", true, settings.contains("stored.getBoolean(VoiceService.AR_ANCHOR_KEY, VoiceService.AR_ANCHOR_DEFAULT)"));
        expect("client usage", true, read("client/pcphone.js").contains("ar-anchor on|off"));
    }

    private static void scanFrameStartsAr() {
        String service = read("src/local/pcphone/CameraService.java");
        String wanted = body(service, "private boolean arWanted()");
        String visionAsks = body(service, "private boolean visionArAsked()");
        expect("vision AR needs Scan frame", true, visionAsks.contains("VisionMode.shared.on()"));
        expect("vision AR needs the switch", true, visionAsks.contains("VoiceService.arAnchorOn(this)"));
        expect("asked by vision or a figure", true, body(service, "private boolean arAsked()").contains("visionArAsked() || NpcStage.shared.wantsAr()"));
        expect("needs the camera", true, wanted.contains("current == this") && wanted.contains("arAsked()"));
        String vision = read("src/local/pcphone/VisionMode.java");
        String anchoring = body(vision, "private boolean arAnchoring()");
        expect("vision boxes follow AR only with the switch", true, anchoring.contains("CameraService.arRunning()") && anchoring.contains("VoiceService.arAnchorOn(context)"));
        expect("result anchoring gated by the switch", true, body(vision, "private void anchor(").contains("if (!arAnchoring())"));
        expect("redraw uses the gated AR view", true, body(vision, "private void redraw(").contains("ArView arView = visionArView();"));
        expect("VisionMode asks CameraService.arView only through the gate", 1, count(vision, "CameraService.arView()"));
        expect("Scan frame tells the camera", true, body(vision, "String setOn(boolean wanted, String why)").contains("CameraService.visionChanged();"));
        String update = body(service, "private void updateArMode()");
        expect("starts AR", true, update.contains("enterAr();"));
        expect("leaves AR", true, update.contains("leaveAr("));
        expect("the camera view starting with Scan frame on goes straight to AR", true, body(service, "public int onStartCommand(").contains("updateArMode();"));
        expect("LiveCamera closes before AR opens", true, body(service, "private void enterAr()").contains("old.close(() -> {"));
        expect("LiveCamera returns after AR", true, body(service, "private void arEnded(").contains("openLiveWhenArIsClosed("));
        expect("interval pictures from AR", true, body(service, "private void capture(").contains("vision.takeFrame("));
        expect("camera button pauses AR", true, body(service, "private void fullPhotoDuringAr(").contains("vision.pauseCamera("));
        expect("and resumes it", true, body(service, "private void photoWhileArPaused(").contains("vision.resumeCamera();"));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("preview from the CPU image", true, body(ar, "private void publish(").contains("frame.acquireCameraImage()"));
        expect("into the same preview sinks", true, service.contains("public void preview(PreviewFrame frame) {\n                showPreview(frame);"));
    }

    private static void autoPause() {
        String service = read("src/local/pcphone/CameraService.java");
        expect("the gate decides", true, body(service, "private boolean arWanted()").contains("!speedGate.paused("));
        expect("AR pose speed feeds the gate", true, service.contains("mainHandler.post(() -> speedSample(metresPerSecond));"));
        expect("GPS speed when allowed", true, service.contains("new SpeedWatch(this, this::speedSample)"));
        String watch = read("src/local/pcphone/SpeedWatch.java");
        expect("checks the permission", true, watch.contains("checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)"));
        expect("logs when there is none", true, watch.contains("no location permission"));
        expect("no new permission", 13, count(read("AndroidManifest.xml"), "<uses-permission "));
        expect("chip while moving", true, body(service, "private void showIdleArState(").contains("ArStatus.Mode.MOVING"));
    }

    private static void planeFindingDisabled() {
        String ar = read("src/local/pcphone/ArVision.java");
        expect("plane finding off", true, ar.contains("config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);"));
        expect("depth automatic", true, ar.contains("config.setDepthMode(Config.DepthMode.AUTOMATIC);"));
        expect("texture before resume", true, body(ar, "public void run()").indexOf("setCameraTextureName(") < body(ar, "public void run()").indexOf("session.resume();"));
    }

    private static void imagesClosed() {
        String ar = read("src/local/pcphone/ArVision.java");
        int acquired = count(ar, ".acquireCameraImage()") + count(ar, ".acquireDepthImage16Bits()");
        int closed = count(ar, "try (Image image = frame.acquireCameraImage())") + count(ar, "try (Image image = frame.acquireDepthImage16Bits())");
        expect("every image in try-with-resources", acquired, closed);
        expect("heap logged every 10 s", true, ar.contains("static final long HEAP_LOG_EVERY_MS = 10_000;") && ar.contains("\"ar heap MB"));
        expect("own GL thread", true, ar.contains("new Thread(this, \"ar-vision\")") && body(ar, "public void run()").contains("OffscreenGl.create()"));
        expect("stop never waits", false, body(ar, "void stop(String reason)").contains("join("));
        String close = body(ar, "private void close(Session session, OffscreenGl gl)");
        expect("pause before close", true, close.indexOf("session.pause();") < close.indexOf("session.close();"));
        expect("GL released", true, close.contains("gl.release();"));
    }

    private static void anchorsDetached() {
        String ar = read("src/local/pcphone/ArVision.java");
        expect("session end detaches", true, body(ar, "private void close(Session session, OffscreenGl gl)").contains("detachAnchors("));
        expect("a new anchor replaces the old", true, body(ar, "void anchor(long objectId, float[] points)").contains("old.anchor.detach();"));
        expect("detach loop", true, body(ar, "private void detachAnchors(String reason)").contains("held.anchor.detach();"));
        String vision = read("src/local/pcphone/VisionMode.java");
        expect("clear detaches", true, body(vision, "void clear(String reason)").contains("CameraService.arDetachAll(reason);"));
        expect("Scan frame off detaches", true, body(vision, "String setOn(boolean wanted, String why)").contains("CameraService.arDetachAll(\"Scan frame off\");"));
        expect("forgotten objects lose their anchors", true, body(vision, "private void anchor(").contains("CameraService.arKeepOnly(store.ids());"));
        expect("capture dropped when done", true, body(vision, "private void finish(long id)").contains("item.ar = null;"));
    }

    private static void lensAndFocusDisabled() {
        String service = read("src/local/pcphone/CameraService.java");
        expect("no tap-focus in AR", true, body(service, "boolean focusOn(FocusSpot spot)").contains("ar == null && !arSwitching"));
        expect("no lens switch in AR", true, body(service, "void switchLens(CameraLens target)").contains("if (ar != null || arSwitching) {"));
        String button = read("src/local/pcphone/CameraSwitchButton.java");
        expect("lens button greyed", true, body(button, "static void show(View button)").contains("button.setAlpha(inAr ? AR_DIMMED : 1f);"));
        expect("and not tappable", true, body(button, "static void show(View button)").contains("button.setEnabled(!inAr);"));
    }

    private static void fallbackWhenUnavailable() {
        String service = read("src/local/pcphone/CameraService.java");
        String ended = body(service, "private void arEnded(");
        expect("a failed AR is not tried again in this Scan frame run", true, ended.contains("arRefused = true;"));
        expect("unavailable shown", true, body(service, "private void showIdleArState(").contains("ArStatus.Mode.UNAVAILABLE"));
        String settings = read("src/local/pcphone/SettingsActivity.java");
        String row = body(settings, "private View arAnchorRow(");
        expect("greyed when ARCore is unavailable", true, row.contains("toggle.setEnabled(unavailable == null);"));
        expect("with the reason", true, row.contains("unavailable == null ? AR_ANCHOR_NOTE : unavailable"));
        String probe = read("src/local/pcphone/ArProbeCommand.java");
        expect("the probe refuses while AR vision runs", true, body(probe, "private void start()").contains("failure(AR_VISION_BUSY)"));
        String vision = read("src/local/pcphone/VisionMode.java");
        expect("P1 chip when AR is off", true, body(vision, "private void redraw(boolean force)").contains("arChip == null ? chip : arChip"));
    }

    private static void statusAndDiag() {
        String voice = read("src/local/pcphone/VoiceService.java");
        for (String field : new String[] {"ar_anchor", "ar_mode", "ar_reason", "ar_anchors"}) {
            expect("status " + field, true, voice.contains("builder.put(\"" + field + "\""));
        }
        expect("diag line", "vision diag ar placed=1/2 first=(0.50,0.25) pose=0.10,0.20,-0.30",
            VisionDiag.ar(1, 2, new VisionBox(0.4, 0.2, 0.2, 0.1), new float[] {0.1f, 0.2f, -0.3f}));
        expect("dashed when lost", true, body(read("src/local/pcphone/VisionMode.java"), "private void arRedraw(").contains("!view.tracking"));
        expect("README documents it", true, read("README.md").contains("## AR vision (parked)"));
        expect("out of scope noted", true, read("src/local/pcphone/ArPlacement.java").contains("a moving object keeps its anchor"));
        expect("sources exist", true, new File("src/local/pcphone/ArVision.java").exists());
    }

    private static ArCapture capture(float[] pose, int turn, short[] depth) {
        return new ArCapture(pose, MODEL, turn, depth, depth == null ? 0 : 160, depth == null ? 0 : 120, ArDepthCrop.WHOLE);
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
            throw new IllegalStateException(path, e);
        }
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > 1e-4) {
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
