package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class NpcCheck {

    private static int checks;
    private static int failures;
    private static final ArCameraModel MODEL = ArCameraModel.fromPixels(500, 500, 320, 240, 640, 480);
    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    public static void main(String[] args) {
        modelInputFollowsRembg();
        maskIsStretched();
        alphaIsBilinearAndSoft();
        trimFindsTheFigure();
        billboardStandsUpAndShrinksWithDistance();
        longPressHitsTheFigure();
        nearestViewAroundTheCircle();
        attachmentUsesTheDocumentPicker();
        modelPackedAndPinned();
        runtimeSessionReusedAndClosed();
        tapPlacesThroughHitTest();
        clearedWithTheSession();
        cutOutOffTheMainThread();
        drawnInTheOverlay();
        statusAndCommand();
        noticesPresent();
        readyTextFollowsAr();
        attachStartsArWithoutVision();
        nothingFromTheFigureReachesTheAi();
        arIndicatorInThePane();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void modelInputFollowsRembg() {
        int size = 2;
        int[] pixels = {0xFF808080, 0xFF000000, 0xFF400000, 0xFF000040};
        float[] input = NpcMath.modelInput(pixels, size);
        expect("planar 1x3xHxW", 12, input.length);
        near("divided by the brightest value (128), not 255: red", (1f - 0.485f) / 0.229f, input[0]);
        near("green plane follows the red one", (1f - 0.456f) / 0.224f, input[4]);
        near("blue plane last", (1f - 0.406f) / 0.225f, input[8]);
        near("black is minus mean over deviation", -0.485f / 0.229f, input[1]);
        near("half of the brightest", (0.5f - 0.485f) / 0.229f, input[2]);
        near("blue of the last pixel", (0.5f - 0.406f) / 0.225f, input[11]);
        expect("the model takes 320 x 320", 320, NpcMath.MODEL_SIZE);
    }

    private static void maskIsStretched() {
        float[] mask = NpcMath.normalizedMask(new float[] {0.2f, 0.6f, 1.0f});
        near("lowest becomes 0", 0, mask[0]);
        near("middle stays in proportion", 0.5, mask[1]);
        near("highest becomes 1", 1, mask[2]);
        float[] flat = NpcMath.normalizedMask(new float[] {0.4f, 0.4f});
        near("a flat mask is empty, not NaN", 0, flat[0]);
    }

    private static void alphaIsBilinearAndSoft() {
        int[] alpha = NpcMath.alphaFor(new float[] {0, 1, 0, 1}, 2, 2, 4, 4);
        expect("left edge clear", 0, alpha[0]);
        expect("right edge solid", 255, alpha[3]);
        expect("in between is partial, not thresholded", true, alpha[1] > 0 && alpha[1] < 255 && alpha[2] > 0 && alpha[2] < 255);
        expect("in between rises smoothly", true, alpha[1] < alpha[2]);
        expect("rows match (only x varies)", alpha[1], alpha[13]);
        expect("faint haze is dropped", 0, NpcMath.softAlpha(0.03));
        expect("near-solid becomes solid", 255, NpcMath.softAlpha(0.97));
        expect("a half-sure edge stays half", true, Math.abs(NpcMath.softAlpha(0.5) - 128) <= 2);
        int[] colour = NpcMath.withAlpha(new int[] {0xFF123456}, new int[] {77});
        expect("colour kept, alpha replaced", 0x4D123456, colour[0]);
    }

    private static void trimFindsTheFigure() {
        int width = 6;
        int height = 5;
        int[] alpha = new int[width * height];
        alpha[1 * width + 2] = 200;
        alpha[3 * width + 4] = 255;
        alpha[4 * width + 0] = 3;
        int[] bounds = NpcMath.trimBounds(alpha, width, height);
        expect("left", 2, bounds[0]);
        expect("top", 1, bounds[1]);
        expect("right is exclusive", 5, bounds[2]);
        expect("bottom is exclusive", 4, bounds[3]);
        expect("nothing visible gives null", true, NpcMath.trimBounds(new int[4], 2, 2) == null);
    }

    private static void billboardStandsUpAndShrinksWithDistance() {
        NpcMath.Billboard near = NpcMath.billboard(new float[] {0, -1.5f, -3}, 1.7, IDENTITY, MODEL, 0);
        NpcMath.Billboard far = NpcMath.billboard(new float[] {0, -1.5f, -6}, 1.7, IDENTITY, MODEL, 0);
        expect("head above the feet", true, near.headY < near.feetY);
        near("upright: head straight above", near.feetX, near.headX);
        near("feet where the anchor projects", MODEL.cy - MODEL.fy * -1.5 / 3, near.feetY);
        near("twice as far, half as tall", 0.5, (far.feetY - far.headY) / (near.feetY - near.headY));
        near("distance to the feet", Math.sqrt(1.5 * 1.5 + 9), near.distanceM);
        NpcMath.Billboard taller = NpcMath.billboard(new float[] {0, -1.5f, -3}, 3.4, IDENTITY, MODEL, 0);
        expect("taller setting, taller figure", true, taller.feetY - taller.headY > 1.9 * (near.feetY - near.headY));
        expect("behind the camera: not drawn", true, NpcMath.billboard(new float[] {0, -1.5f, 3}, 1.7, IDENTITY, MODEL, 0) == null);
        float[] walked = IDENTITY.clone();
        walked[12] = 1;
        NpcMath.Billboard moved = NpcMath.billboard(new float[] {0, -1.5f, -3}, 1.7, walked, MODEL, 0);
        expect("walking right moves the figure left in the picture", true, moved.feetX < near.feetX);
        NpcMath.Billboard turned = NpcMath.billboard(new float[] {0, -1.5f, -3}, 1.7, IDENTITY, MODEL, 90);
        near("the upright turn keeps its size on screen", Math.abs(near.feetY - near.headY) * MODEL.height,
            Math.abs(turned.feetX - turned.headX) * MODEL.height);
    }

    private static void longPressHitsTheFigure() {
        float[] sprite = NpcMath.spriteCorners(100, 200, 100, 100, 0, -1, 0.5);
        expect("on the figure", true, NpcMath.covers(sprite, 100, 150));
        expect("inside its width", true, NpcMath.covers(sprite, 124, 150));
        expect("beside it", false, NpcMath.covers(sprite, 126, 150));
        expect("below its feet", false, NpcMath.covers(sprite, 100, 210));
        expect("above its head", false, NpcMath.covers(sprite, 100, 90));
        float[] rolled = NpcMath.spriteCorners(100, 200, 100, 100, Math.sqrt(0.5), -Math.sqrt(0.5), 0.5);
        expect("rolled: along its up", true, NpcMath.covers(rolled, 100 + 50 * Math.sqrt(0.5), 200 - 50 * Math.sqrt(0.5)));
        expect("rolled: not straight above any more", false, NpcMath.covers(rolled, 100, 110));
    }

    private static void nearestViewAroundTheCircle() {
        near("camera behind +z is 0", 0, NpcMath.azimuthDegrees(new float[] {0, 0, 0}, new float[] {0, 1, 2}));
        near("camera at +x is 90", 90, NpcMath.azimuthDegrees(new float[] {0, 0, 0}, new float[] {2, 1, 0}));
        near("camera at -z is 180", 180, NpcMath.azimuthDegrees(new float[] {0, 0, 0}, new float[] {0, 1, -2}));
        near("camera at -x is 270", 270, NpcMath.azimuthDegrees(new float[] {0, 0, 0}, new float[] {-2, 1, 0}));
        double[] four = {0, 90, 180, 270};
        expect("44 is nearest 0", 0, NpcMath.nearestView(four, 44));
        expect("46 is nearest 90", 1, NpcMath.nearestView(four, 46));
        expect("350 wraps to 0", 0, NpcMath.nearestView(four, 350));
        expect("-100 wraps to 270", 3, NpcMath.nearestView(four, -100));
        expect("one view serves every angle", 0, NpcMath.nearestView(new double[] {0}, 200));
        expect("no view", -1, NpcMath.nearestView(new double[0], 10));
        String figure = read("src/local/pcphone/NpcFigure.java");
        expect("views are kept by angle", true, figure.contains("final double angleDegrees;"));
        expect("the facing view is the nearest one", true, figure.contains("NpcMath.nearestView(angles, cameraAngleDegrees)"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("angle is measured from where it was placed", true, stage.contains("NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth"));
    }

    private static void attachmentUsesTheDocumentPicker() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pick = body(page, "private void pickNpcPicture()");
        expect("document picker that browses every folder, as 3D+", true, pick.contains("Intent.ACTION_OPEN_DOCUMENT") && pick.contains("image/*"));
        expect("no longer the photo picker (gallery only)", false, pick.contains("MediaStore.ACTION_PICK_IMAGES"));
        expect("last resort: get content", true, pick.contains("Intent.ACTION_GET_CONTENT"));
        expect("only while the camera is on", true, pick.contains("CameraService.modeOn()"));
        expect("result goes to the cut-out", true, body(page, "protected void onActivityResult(").contains("NpcStage.shared.upload(data.getData())"));
        String pane = body(page, "private View cameraPane()");
        expect("button in the pane column", true, pane.contains("buttons.addButton(npcButton);"));
        expect("nine buttons in the column", 9, count(pane, "buttons.addButton("));
        expect("the column counts its own buttons", false, page.contains("PANE_BUTTONS"));
        expect("thumbnail tray in the pane", true, pane.contains("cameraPane.addView(npcTray()"));
        expect("X removes that figure, or discards the one waiting", true, body(page, "private View npcThumb(").contains("removeOneFigure(id)")
            && body(page, "private void removeOneFigure(").contains("stage.discardCurrent();"));
        String manifest = read("AndroidManifest.xml");
        expect("no new permission", 13, count(manifest, "<uses-permission "));
        expect("no storage permission", false, manifest.contains("READ_MEDIA_IMAGES") || manifest.contains("READ_EXTERNAL_STORAGE") || manifest.contains("MANAGE_EXTERNAL_STORAGE"));
        expect("glyph drawn", true, read("src/local/pcphone/GlyphView.java").contains("glyph == Glyph.PERSON_ADD) {\n            drawPersonAdd("));
    }

    private static void modelPackedAndPinned() {
        String build = read("build-phone.sh");
        expect("model pinned by SHA-256", true, build.contains("CUTOUT_SHA256=8d10d2f3bb75ae3b6d527c77944fc5e7dcd94b29809d47a739a7a728a912b491"));
        expect("model checked every build", true, build.contains("need_pinned CUTOUT_MODEL \"$CUTOUT_MODEL\" \"$CUTOUT_URL\" \"$CUTOUT_SHA256\""));
        expect("missing model says how to fetch it", true, build.contains("(fetch it: mkdir -p"));
        expect("model copied into the assets", true, build.contains("cp \"$CUTOUT_MODEL\" \"$OUT/assets/u2net.onnx\""));
        expect("model stored uncompressed", true, build.contains("-0 onnx"));
        expect("runtime pinned", true, build.contains("ORT_SHA256=82048d1f462218adae4ba76477089ab0ba76093d84f733540066db1a8ba6b827"));
        expect("runtime checked every build", true, build.contains("need_pinned ORT_AAR \"$ORT_AAR\" \"$ORT_URL\" \"$ORT_SHA256\""));
        expect("runtime on the class path", true, build.contains(":$ORT_JAR\" \"$HERE\"/src/local/pcphone/*.java"));
        expect("runtime dexed", true, build.contains("echo \"$ORT_JAR\" >> \"$OUT/d8-classes.txt\""));
        expect("runtime libraries added", true, build.contains("for lib in $ARCORE_LIBS $ORT_LIBS; do (cd \"$OUT/native\" && termux \"$AAPT\" add"));
        expect("both runtime libraries", true, build.contains("ORT_LIBS=\"libonnxruntime.so libonnxruntime4j_jni.so\""));
        String laptop = read("build.sh");
        expect("laptop build has the same model pin", true, laptop.contains("CUTOUT_SHA256=8d10d2f3bb75ae3b6d527c77944fc5e7dcd94b29809d47a739a7a728a912b491"));
        expect("laptop build stores it uncompressed", true, laptop.contains("-0 onnx"));
        String cutout = read("src/local/pcphone/NpcCutout.java");
        expect("asset name matches the build", true, cutout.contains("MODEL_ASSET = \"u2net.onnx\""));
        expect("copied out once, as the whisper models", true, cutout.contains("BundledAsset.extractOnce(context, MODEL_ASSET)"));
    }

    private static void runtimeSessionReusedAndClosed() {
        String cutout = read("src/local/pcphone/NpcCutout.java");
        String session = body(cutout, "private OrtSession session()");
        expect("an existing session is reused", true, session.contains("if (session != null) {\n            return session;"));
        String release = body(cutout, "void release()");
        expect("release closes the session", true, release.contains("session.close()"));
        expect("release closes its options", true, release.contains("options.close()"));
        String cut = body(cutout, "Bitmap cut(Bitmap source)");
        expect("tensor and result closed", true, cut.contains("try (OnnxTensor tensor = ") && cut.contains("OrtSession.Result result = model.run("));
        expect("first output, channel 0", true, cut.contains("result.get(0)"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the model is released on the worker at clear", true, body(stage, "void clear(String reason)").contains("model.release()"));
        expect("and right after every cut-out, also a failed one", true, body(stage, "void upload(Uri picture)").contains("} finally {\n                cutout.release();"));
    }

    private static void tapPlacesThroughHitTest() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String tap = body(page, "private void tapOnPicture(");
        expect("a tap with a waiting figure places it", true, tap.contains("NpcStage.shared.placeAt(across, down, frame.rotation)"));
        expect("otherwise it focuses as before", true, tap.contains("focusAt(x, y, true);"));
        expect("pane point mapped through the shown (zoomed) picture fit", true, tap.contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        expect("a long press does nothing", false, page.contains("longPressOnPicture(") || read("src/local/pcphone/NpcStage.java").contains("boolean removeAt("));
        String stage = read("src/local/pcphone/NpcStage.java");
        String place = body(stage, "boolean placeAt(");
        String anchor = body(stage, "private boolean anchorAt(");
        expect("upright point turned to the AR image", true, place.contains("anchorAt(figure, across, down, turn)")
            && anchor.contains("ArMath.uprightToSensor(across, down, turn)"));
        expect("asks the AR session", true, anchor.contains("CameraService.npcPlace("));
        expect("no Scan frame hint any more", false, stage.contains("Scan frame (AR)"));
        expect("tap before tracking is kept", true, place.contains("view == null || !view.tracking") && place.contains("tapWaiting = new double[] {across, down, turn};"));
        String arChanged = body(stage, "void arChanged()");
        expect("kept tap placed once tracking", true, arChanged.contains("view.tracking") && arChanged.contains("placeAt(tap[0], tap[1], (int) tap[2]);"));
        String ar = read("src/local/pcphone/ArVision.java");
        String placeNpc = body(ar, "void placeNpc(");
        expect("hit test first", true, placeNpc.indexOf("hitTest(frame") >= 0 && placeNpc.indexOf("hitTest(frame") < placeNpc.indexOf("depthAt(frame"));
        expect("then depth at that pixel", true, placeNpc.contains("depthAt(frame, sensorX, sensorY)"));
        expect("then 2 m along the ray", true, placeNpc.contains("ArPlacement.FALLBACK_DISTANCE_M"));
        expect("an anchor at the feet", true, placeNpc.contains("session.createAnchor(Pose.makeTranslation(feet[0], feet[1], feet[2]))"));
        String hit = body(ar, "private static float[] hitTest(");
        expect("image point mapped to the view for the hit test", true, hit.contains("Coordinates2d.IMAGE_NORMALIZED") && hit.contains("Coordinates2d.VIEW"));
        expect("depth points count", true, hit.contains("instanceof DepthPoint"));
        expect("anchors published each frame", true, ar.contains("anchorPoints(), npcPoints(), false)") && ar.contains("anchorPoints(), npcPoints(), true)"));
        expect("depth image closed", true, body(ar, "private static double depthAt(").contains("try (Image image = frame.acquireDepthImage16Bits())"));
    }

    private static void clearedWithTheSession() {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("conversation change clears", true, voice.contains("NpcStage.shared.clear(\"the conversation changed\")"));
        expect("app quit clears", true, voice.contains("NpcStage.shared.clear(\"the app quits\")"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("camera off clears", true, body(camera, "public void onDestroy()").contains("NpcStage.shared.clear(\"the camera turned off\")"));
        expect("AR end forgets the placed ones", true, body(camera, "private void arEnded(").contains("NpcStage.shared.arEnded()"));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("anchors detached when AR closes", true, body(ar, "private void close(").contains("detachNpcs(\"AR ended\")"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("no cut-out is written to a file", false, stage.contains("FileOutputStream") || stage.contains("compress("));
        expect("an older build's cache folder is removed once at start", true, body(stage, "void start(Context appContext)").contains("deleteOldCache(oldCache)"));
        expect("late cut-outs after a clear are dropped", true, body(stage, "private void cutDone(").contains("ticket != generation"));
    }

    private static void cutOutOffTheMainThread() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String upload = body(stage, "void upload(Uri picture)");
        expect("cut on the worker", true, upload.contains("worker.execute("));
        expect("chip text while cutting", true, upload.contains("show(State.CUTTING, CUTTING_TEXT)") && stage.contains("\"Cutting out\\u2026\""));
        expect("time logged", true, upload.contains("\"npc cutout ms=\" + took + \" size=\""));
        expect("decoded no larger than needed", true, stage.contains("MAX_SIDE = 1600"));
        expect("a new upload replaces the waiting figure", true, upload.contains("pending = null;"));
    }

    private static void drawnInTheOverlay() {
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("sprites from the current AR view", true, layer.contains("ArView view = CameraService.arView();") && layer.contains("NpcStage.shared.sprites(view)"));
        expect("figures left to GL when it draws them", true, layer.contains("view != null && !view.gpu"));
        String draw = body(layer, "private void drawNpc(");
        expect("the same screen-facing sprite as GL and long press", true, draw.contains("ArGlRenderer.spriteOnSurface(sprite.billboard, sprite.widthPerHeight(), sprite.leanDegrees, sprite.footShift, fit)"));
        expect("bitmap corners onto the sprite's corners", true, draw.contains("drawView(canvas, sprite, sprite.picture, fit, alpha, null);")
            && body(layer, "private boolean mapView(").contains("npcMatrix.setPolyToPoly(new float[] {0, h, w, h, 0, 0, w, 0}, 0, own, 0, 4);"));
        expect("faded while tracking is lost", true, draw.contains("sprite.tracking ? 255 : 128"));
    }

    private static void statusAndCommand() {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("status npc_pending", true, voice.contains("builder.put(\"npc_pending\", NpcStage.shared.pendingNow())"));
        expect("status npc_placed", true, voice.contains("builder.put(\"npc_placed\", NpcStage.shared.placedCount())"));
        expect("status npc_cutout_ms", true, voice.contains("builder.put(\"npc_cutout_ms\", NpcStage.shared.cutoutMs())"));
        expect("npc lines routed", true, voice.contains("NpcCommand.handles(command.trim())"));
        expect("npc", true, NpcCommand.handles("npc"));
        expect("npc height", true, NpcCommand.handles("npc height 1.8"));
        expect("not npcx", false, NpcCommand.handles("npcx"));
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("clear removes waiting and placed", true, command.contains("stage.discardCurrent();\n                stage.clearPlaced("));
        expect("height default 1.7 m", true, read("src/local/pcphone/NpcStage.java").contains("DEFAULT_HEIGHT_M = 1.7"));
    }

    private static void noticesPresent() {
        String ort = read("licenses/onnxruntime.txt");
        expect("ONNX Runtime MIT notice", true, ort.contains("MIT License") && ort.contains("Copyright (c) Microsoft Corporation"));
        expect("ONNX Runtime third-party notices", true, ort.contains("ThirdPartyNotices"));
        String model = read("licenses/u2net.txt");
        expect("U2-Net Apache notice", true, model.contains("Apache License") && model.contains("xuebinqin/U-2-Net"));
        expect("rembg conversion MIT notice", true, model.contains("Copyright (c) 2020 Daniel Gatis"));
        String licenses = read("src/local/pcphone/Licenses.java");
        expect("runtime listed in the app", true, licenses.contains("\"onnxruntime.txt\""));
        expect("model listed in the app", true, licenses.contains("\"u2net.txt\""));
        expect("names and files line up", count(licenses, ".txt\""), count(body(licenses, "NAMES = {"), "\",") + 1);
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > 1e-3) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void readyTextFollowsAr() {
        expect("starting", "AR starting \u2014 move the phone slowly", NpcMath.readyText(ArStatus.Mode.STARTING, ""));
        expect("being switched on", ArStatus.STARTING_TEXT, NpcMath.readyText(ArStatus.Mode.OFF, ""));
        expect("tracking", NpcStage.READY_TEXT, NpcMath.readyText(ArStatus.Mode.TRACKING, ""));
        expect("lost", "AR lost \u2014 too dark", NpcMath.readyText(ArStatus.Mode.LOST, "too dark"));
        expect("unavailable", "AR not available: ARCore not installed", NpcMath.readyText(ArStatus.Mode.UNAVAILABLE, "ARCore not installed"));
        expect("figure chip without a known count", "AR tracking", ArStatus.figureChip(ArStatus.Mode.TRACKING, ""));
        expect("figure chip while starting", ArStatus.STARTING_TEXT, ArStatus.figureChip(ArStatus.Mode.STARTING, ""));
        expect("no figure chip when off", null, ArStatus.figureChip(ArStatus.Mode.OFF, ""));
    }

    private static void attachStartsArWithoutVision() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String changed = body(stage, "private void changed()");
        expect("a figure cutting, waiting, placing or placed asks for AR", true,
            changed.contains("pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty()"));
        expect("the camera is told", true, changed.contains("CameraService.npcChanged();"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("npcChanged re-evaluates AR", true, body(camera, "static void npcChanged()").contains("visionChanged();"));
        expect("AR asked by a figure alone", true, body(camera, "private boolean arAsked()").contains("NpcStage.shared.wantsAr()"));
        expect("AR stops when nothing asks", true, body(camera, "private void updateArMode()").contains("leaveAr(!asked ?"));
        expect("camera does not switch Scan frame on", false, camera.contains("VisionMode.shared.setOn("));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String result = body(page, "protected void onActivityResult(");
        expect("picked photo goes to the cut-out", true, result.contains("NpcStage.shared.upload(data.getData());"));
        expect("picked photo does not touch vision", false, result.contains("Vision") || result.contains("TOGGLE"));
        expect("attach button does not touch vision", false, body(page, "private void pickNpcPicture()").contains("Vision"));
        String vision = read("src/local/pcphone/VisionMode.java");
        String redraw = body(vision, "private void redraw(");
        expect("AR chip for a figure with Scan frame off", true, redraw.contains("ArStatus.figureChip(mode, ArStatus.reason())"));
        expect("AR frames redraw with Scan frame off", false, body(vision, "void arFrame()").contains("if (on)"));
    }

    private static void nothingFromTheFigureReachesTheAi() {
        String[] files = {"NpcStage", "NpcCutout", "NpcMath", "NpcFigure", "NpcCommand"};
        String[] banned = {"VisionMode", "VisionItem", "VisionQueue", "pictureTaken", "CameraFrames", "takePicture", "takeNewPhoto", "toggleInterval"};
        for (String file : files) {
            String source = read("src/local/pcphone/" + file + ".java");
            for (String word : banned) {
                expect(file + " stays away from " + word, false, source.contains(word));
            }
        }
        String vision = read("src/local/pcphone/VisionMode.java");
        expect("vision queue still only while Scan frame is on", true, body(vision, "void pictureTaken(").contains("if (!on || orientation == null)"));
        expect("vision anchoring needs the AR switch", true, body(vision, "private boolean arAnchoring()").contains("VoiceService.arAnchorOn(context)"));
    }

    private static void arIndicatorInThePane() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("small AR text", true, body(page, "private View arBadge()").contains("text(\"AR\", 11, GREY)"));
        expect("in the pane", true, page.contains("cameraPane.addView(arBadge(), arBadgePlace());"));
        expect("top corner", true, body(page, "private FrameLayout.LayoutParams arBadgePlace()").contains("Gravity.END | Gravity.TOP"));
        String show = body(page, "private void showArBadge()");
        expect("green while AR runs, grey otherwise", true, show.contains("CameraService.arRunning()") && show.contains("badge == ArBadge.OFF ? GREY : GREEN"));
        expect("follows camera changes", true, body(page, "private void showVisionButtons()").contains("showArBadge();"));
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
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
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
