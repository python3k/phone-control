package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Placing a figure: the cut-out model unloads after each cut, taps move the latest figure until it is fixed, pinch
// zooms the camera (never a tap), the zoom maps the picture, the overlay and taps alike, and the page rotates.
public final class NpcPlaceCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        modelUnloadsAfterTheCutOut();
        tapMovesTheFigureWithoutANewCutOut();
        fixingStopsTheTaps();
        fixButtonInThePane();
        pinchIsNeverATap();
        zoomIsClampedAndLabelled();
        digitalZoomMapsPictureOverlayAndTaps();
        cameraZoomOutsideAr();
        rotateButtonTurnsThePage();
        noZoomButtons();
        statusFields();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void modelUnloadsAfterTheCutOut() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String upload = body(stage, "void upload(Uri picture)");
        expect("released on the worker after every cut-out", true, upload.indexOf("finally {\n                cutout.release();") > upload.indexOf("cutout.cut(source)"));
        String cutout = read("src/local/pcphone/NpcCutout.java");
        String release = body(cutout, "void release()");
        expect("session closed", true, release.contains("session.close()"));
        expect("options closed", true, release.contains("options.close()"));
        expect("references dropped", true, release.contains("session = null;") && release.contains("options = null;") && release.contains("inputName = null;"));
        expect("heap logged before and after", true, release.contains("\"npc model released, heap MB native=%.1f->%.1f java=%.1f\"") && release.contains("nativeBefore"));
        expect("loaded again lazily for the next picture", true, body(cutout, "private OrtSession session()").contains("createSession("));
    }

    private static void tapMovesTheFigureWithoutANewCutOut() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String place = body(stage, "boolean placeAt(");
        expect("the waiting figure first, else the movable one", true, place.contains("pending != null ? pending : placing() ? placed.get(movableId).figure : null"));
        expect("the same AR placement for both (re-anchor)", true, place.contains("CameraService.npcPlace(figure.id, sensor[0], sensor[1]"));
        expect("no cut-out and no upload on a move", false, place.contains("cutout") || place.contains("upload(") || place.contains("worker"));
        String placed = body(stage, "private void placedAt(");
        expect("a move keeps the figure, only its anchor changes", true, placed.contains("boolean moved = pending == null && figure.id == movableId && placed.containsKey(figure.id);"));
        expect("a new placement becomes the movable one", true, placed.contains("movableId = figure.id;") && placed.contains("locked = false;"));
        expect("moves logged", true, placed.contains("moved ? \"moved\" : \"placed\""));
        String ar = read("src/local/pcphone/ArVision.java");
        String placeNpc = body(ar, "void placeNpc(");
        expect("the new anchor replaces the old one", true, placeNpc.contains("Anchor old = npcAnchors.put(npcId, anchor);"));
        expect("the old anchor is detached", true, placeNpc.contains("old.detach();"));
        String upload = body(stage, "void upload(Uri picture)");
        expect("a new picture replaces a movable figure", true, upload.contains("replaceMovable();"));
        String replace = body(stage, "private void replaceMovable()");
        expect("only a movable one goes; a fixed one stays", true, replace.contains("movableId != NONE && !locked && placed.remove(movableId) != null"));
        expect("its anchor goes too", true, replace.contains("CameraService.npcRemove(movableId);"));
        expect("long press on the movable one forgets it", true, body(stage, "boolean removeAt(").contains("forgetMovable();"));
        expect("AR end forgets it", true, body(stage, "void arEnded()").contains("forgetMovable();"));
        expect("clear forgets it", true, body(stage, "void clear(String reason)").contains("forgetMovable();"));
        expect("a kept tap moves once AR tracks", true, body(stage, "void arChanged()").contains("placing() && state != State.PLACING"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the pane sends taps while a figure takes them", true, body(page, "private void tapOnPicture(").contains("NpcStage.shared.takesTaps()"));
    }

    private static void fixingStopsTheTaps() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("taps go to a figure only while waiting or placing", true, body(stage, "boolean takesTaps()").contains("return pending != null || placing();"));
        expect("placing means movable and not locked", true, body(stage, "boolean placing()").contains("return movable() && !locked;"));
        expect("fixed means movable and locked", true, body(stage, "boolean fixed()").contains("return movable() && locked;"));
        String fix = body(stage, "void fix()");
        expect("fix locks", true, fix.contains("locked = true;"));
        expect("fix drops a kept tap", true, fix.contains("tapWaiting = null;"));
        expect("unlock makes it movable again", true, body(stage, "void unlock()").contains("locked = false;"));
        String changed = body(stage, "private void changed()");
        expect("the outline only while placing", true, changed.contains("outlinedNow = placing() ? movableId : NONE;"));
        String sprites = body(stage, "List<Sprite> sprites(ArView view)");
        expect("sprites carry the outline flag", true, sprites.contains("entry.getKey() == outlinedNow"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        String draw = body(layer, "private void drawNpc(");
        expect("dashed yellow outline for the movable figure", true, draw.contains("if (sprite.movable)") && draw.contains("canvas.drawPath(path, npcOutline)"));
        expect("outline follows the figure's own corners", true, draw.contains("npcMatrix.setPolyToPoly(from, 0, corners, 0, 4)") && draw.contains("path.moveTo(corners[0], corners[1])"));
        expect("outline is dashed and yellow", true, layer.contains("npcOutline.setPathEffect(new DashPathEffect(") && layer.contains("npcOutline.setColor(VISION_YELLOW)"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("long press still removes", true, body(page, "private void longPressOnPicture(").contains("NpcStage.shared.removeAt("));
    }

    private static void fixButtonInThePane() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("pill text", true, page.contains("FIX_TEXT = \"\\u2713 Fix here\""));
        expect("chip text", true, page.contains("FIXED_TEXT = \"\\uD83D\\uDD12 Fixed \\u00B7 tap to move\""));
        String button = body(page, "private View npcFixButton()");
        expect("tap on the chip unlocks, on the pill fixes", true, button.contains("NpcStage.shared.unlock()") && button.contains("NpcStage.shared.fix()"));
        expect("touch target at least 48dp high", true, button.contains("setMinHeight(dp(TOUCH_TARGET_DP))") && page.contains("TOUCH_TARGET_DP = 48;"));
        expect("bottom centre", true, body(page, "private FrameLayout.LayoutParams npcFixPlace(").contains("Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM"));
        String show = body(page, "private void showNpcFix(");
        expect("shown only while placing or fixed", true, show.contains("placing || fixed ? View.VISIBLE : View.GONE"));
        expect("red pill while placing, dark chip when fixed", true, show.contains("fixed ? 0xA6000000 : BUTTON_RED"));
        expect("lifted above the tray when it shows", true, show.contains("npcFixPlace(trayShown)"));
        expect("in the pane", true, body(page, "private View cameraPane()").contains("cameraPane.addView(npcFixButton(), npcFixPlace(false));"));
        expect("follows the stage", true, body(page, "private void showNpcTray()").contains("showNpcFix("));
    }

    private static void pinchIsNeverATap() {
        PaneZoom zoom = new PaneZoom();
        zoom.fingerDown();
        expect("one finger: a tap", false, zoom.pinched());
        zoom.pinchStart(100);
        expect("a second finger makes it a pinch", true, zoom.pinched());
        expect("spreading zooms in", true, zoom.pinchMove(200));
        near("twice the span, twice the zoom", 2, zoom.zoom());
        zoom.pinchEnd();
        expect("after the second finger lifts it is still a pinch", true, zoom.pinched());
        expect("moves with one finger left do not zoom", false, zoom.pinchMove(400));
        zoom.fingerDown();
        expect("the next touch starts as a tap again", false, zoom.pinched());
        near("and keeps the zoom", 2, zoom.zoom());
        String page = read("src/local/pcphone/ConversationActivity.java");
        String touch = body(page, "private void touchOnPicture(");
        expect("lift after a pinch is skipped before tap and long press", true,
            touch.indexOf("if (paneZoom.pinched())") >= 0 && touch.indexOf("if (paneZoom.pinched())") < touch.indexOf("tapOnPicture("));
        expect("the picture's touch goes through the pinch handler", true, body(page, "private View cameraPane()").contains("touchOnPicture(motion);"));
        expect("second finger starts the pinch", true, touch.contains("MotionEvent.ACTION_POINTER_DOWN") && touch.contains("paneZoom.pinchStart(span(motion))"));
    }

    private static void zoomIsClampedAndLabelled() {
        PaneZoom zoom = new PaneZoom();
        zoom.fingerDown();
        zoom.pinchStart(100);
        zoom.pinchMove(1000);
        near("at most 4x", PaneZoom.MAX, zoom.zoom());
        zoom.pinchMove(10);
        near("at least 1x", PaneZoom.MIN, zoom.zoom());
        expect("label", "2.0x", PaneZoom.label(2f));
        zoom.pinchMove(300);
        expect("reset says it was zoomed", true, zoom.reset());
        near("reset to 1x", 1, zoom.zoom());
        near("NaN is 1x", 1, PaneZoom.clamp(Float.NaN));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("transient label fades", true, body(page, "private void flashZoomLabel()").contains("animate().alpha(0f).setStartDelay(ZOOM_LABEL_MS)"));
        expect("zoom resets when the pane's camera goes", true, body(page, "private void showCameraPane(").contains("resetZoom();"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("camera off resets the camera zoom", true, body(camera, "public void onDestroy()").contains("pinchZoom = PaneZoom.MIN;"));
    }

    private static void digitalZoomMapsPictureOverlayAndTaps() {
        PictureFit fit = PictureFit.inside(1000, 800, 0, 400, 300);
        PictureFit zoomed = fit.zoomed(2f, 1000, 800);
        near("the centre stays", fit.x(0.5f), zoomed.x(0.5f));
        near("the centre stays (down)", fit.y(0.5f), zoomed.y(0.5f));
        near("twice as wide", fit.width * 2, zoomed.width);
        float tapX = 700;
        float tapY = 250;
        float across = zoomed.across(tapX);
        float down = zoomed.down(tapY);
        near("a tap maps back through the zoom (across)", 0.5 + (tapX - 500) / 2 / fit.width, across);
        near("a tap maps back through the zoom (down)", 0.5 + (tapY - 400) / 2 / fit.height, down);
        near("and a figure drawn there lands under the finger", tapX, zoomed.x(across));
        expect("1x is the same fit", true, fit.zoomed(1f, 1000, 800) == fit);
        PictureFit visible = zoomed.visibleIn(1000, 800);
        near("visible part cut at the left edge", 0, visible.left);
        near("visible part cut at the right edge", 1000, visible.left + visible.width);
        expect("an unzoomed fit is all visible", true, fit.visibleIn(1000, 800) == fit);
        String page = read("src/local/pcphone/ConversationActivity.java");
        String shown = body(page, "private PictureFit shownFit(");
        expect("one zoomed fit for everything", true, shown.contains("frame.fitIn(width, height, 0, digitalZoom(frame))")
            && body(read("src/local/pcphone/PreviewFrame.java"), "PictureFit fitIn(").contains("PictureFit.shown(viewWidth, viewHeight, border, width, height, window, zoom)")
            && body(read("src/local/pcphone/PictureFit.java"), "static PictureFit shown(").contains("fit.zoomed(zoom, viewWidth, viewHeight)"));
        expect("only AR frames are zoomed digitally", true, body(page, "private float digitalZoom(").contains("frame != null && frame.fromAr ? paneZoom.zoom() : 1f"));
        expect("the overlay draws with it", true, body(page, "private View cameraPane()").contains("new DrawingLayer(this, (width, height) -> shownFit(width, height))"));
        String picture = body(page, "private void showZoomed()");
        expect("the picture is drawn with it", true, picture.contains("shownFit(cameraView.getWidth(), cameraView.getHeight())") && picture.contains("cameraView.setImageMatrix(pictureMatrix)"));
        expect("picture placed by matrix", true, page.contains("cameraView.setScaleType(ImageView.ScaleType.MATRIX)"));
        expect("rotation or resize redraws the zoom", true, page.contains("cameraView.addOnLayoutChangeListener(") && page.contains("-> showZoomed());"));
        expect("long press maps through the zoom too", true, body(page, "private void longPressOnPicture(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("overlay clips to the visible part", true, layer.contains("PictureFit visible = fit.visibleIn(getWidth(), getHeight());"));
        expect("AR chip stays in the visible corner", true, body(layer, "private void drawVision(").contains("drawChip(canvas, mark.text, mark.dot, visible)"));
        expect("AR frames are marked", true, read("src/local/pcphone/ArVision.java").contains("new PreviewFrame(upright, view.turn, true)"));
        expect("Camera2 frames are not", true, read("src/local/pcphone/LiveCamera.java").contains("new PreviewFrame(upright, rotation, false)"));
    }

    private static void cameraZoomOutsideAr() {
        near("pinch times the tele lens", 6, PaneZoom.cameraRatio(3f, 2f, 10f));
        near("within the camera's range", 8, PaneZoom.cameraRatio(3f, 4f, 8f));
        near("no zoom is 1", 1, PaneZoom.cameraRatio(1f, 1f, 8f));
        near("a camera without zoom keeps the lens", 1, PaneZoom.cameraRatio(1f, 3f, 1f));
        int[] crop = PaneZoom.cropRegion(4000, 3000, 2f);
        expect("crop centred, half the size", "1000,750,2000,1500", crop[0] + "," + crop[1] + "," + crop[2] + "," + crop[3]);
        String live = read("src/local/pcphone/LiveCamera.java");
        String apply = body(live, "private void applyZoom(");
        expect("API 30+: zoom ratio", true, apply.contains("CaptureRequest.CONTROL_ZOOM_RATIO, ratio"));
        expect("older: crop region", true, apply.contains("CaptureRequest.SCALER_CROP_REGION"));
        expect("uses the pane's pinch", true, apply.contains("CameraService.pinchZoom"));
        String preview = body(live, "private CaptureRequest.Builder previewRequest()");
        expect("zoom set before the focus area that sits inside the crop", true, preview.indexOf("applyZoom(preview)") < preview.indexOf("tapFocus.applyTo(preview)"));
        expect("a change re-issues the preview", true, body(live, "void zoomChanged()").contains("session.setRepeatingRequest(previewRequest().build(), scan, handler)"));
        expect("the service passes it to the live camera", true, body(read("src/local/pcphone/CameraService.java"), "static void setPinchZoom(").contains("camera.zoomChanged();"));
    }

    private static void rotateButtonTurnsThePage() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("rotate button in the column", true, pane.contains("buttons.addButton(rotateButton);"));
        expect("rotate glyph", true, pane.contains("rotateIcon.setGlyph(GlyphView.Glyph.ROTATE)"));
        String toggle = body(page, "private void toggleOrientation()");
        expect("landscape goes to portrait, else to landscape", true,
            toggle.contains("landscape ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE"));
        expect("set on the page", true, toggle.contains("setRequestedOrientation("));
        String manifest = read("AndroidManifest.xml");
        String activity = manifest.substring(manifest.indexOf("android:name=\".ConversationActivity\""));
        activity = activity.substring(0, activity.indexOf("/>"));
        expect("rotation does not recreate the page (camera pane, AR view, figure stay)", true,
            activity.contains("android:configChanges=\"orientation|screenSize|screenLayout|smallestScreenSize\""));
        String changed = body(page, "public void onConfigurationChanged(");
        expect("menu width follows the new width", true, changed.contains("menuWidth = ") && changed.contains("menu.getLayoutParams().width = menuWidth;"));
        expect("glyph drawn", true, read("src/local/pcphone/GlyphView.java").contains("glyph == Glyph.ROTATE) {\n            drawRotate("));
        expect("buttons wrap into columns in a low pane", true, read("src/local/pcphone/PaneButtonColumn.java").contains("PaneFoldRule.columns(shown, rows)"));
        expect("camera and AR live in the service, not the page", true, read("src/local/pcphone/CameraService.java").contains("public class CameraService extends Service"));
    }

    private static void noZoomButtons() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("no + button", false, pane.contains("\"+\"") || pane.contains("Zoom in"));
        expect("no - button", false, pane.contains("\"\\u2212\"") || pane.contains("\"-\"") || pane.contains("Zoom out"));
        expect("eight buttons only (no zoom buttons)", 8, count(pane, "buttons.addButton("));
    }

    private static void statusFields() {
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc_movable, npc_locked and camera_zoom in npc status", true,
            command.contains(".put(\"npc_movable\", stage.movableNow()).put(\"npc_locked\", stage.lockedNow()).put(\"camera_zoom\", CameraService.pinchZoom)"));
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > 1e-3) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (!wanted.equals(actual)) {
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
