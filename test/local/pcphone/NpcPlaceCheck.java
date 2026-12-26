package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Placing a figure: the cut-out model unloads after each cut, a drag moves the latest figure and a pinch sets its height
// until it is fixed for good, otherwise pinch zooms the camera (never a tap), the zoom maps the picture, the overlay and
// taps alike, the page rotates to either side and the picture follows the display's rotation.
public final class NpcPlaceCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        modelUnloadsAfterTheCutOut();
        dragMovesTheFigureWithoutANewCutOut();
        dragGesture();
        fixingStopsTheTaps();
        placingDotFollowsTapsAndDrags();
        fixButtonInThePane();
        pinchWhilePlacingScalesTheFigure();
        figureHeightIsPerFigureAndClamped();
        pinchIsNeverATap();
        zoomIsClampedAndLabelled();
        digitalZoomMapsPictureOverlayAndTaps();
        cameraZoomOutsideAr();
        rotateButtonTurnsThePage();
        pictureFollowsTheDisplayRotation();
        arFollowsTheDisplayRotation();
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

    private static void dragMovesTheFigureWithoutANewCutOut() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String place = body(stage, "boolean placeAt(");
        expect("a tap places only the waiting figure", true, place.contains("NpcFigure figure = pending;"));
        String anchor = body(stage, "private boolean anchorAt(");
        String move = body(stage, "private void moveMovable(");
        expect("the same AR placement for placing and moving (re-anchor)", true, anchor.contains("CameraService.npcPlace(figure.id, sensor[0], sensor[1]")
            && place.contains("anchorAt(figure,") && move.contains("anchorAt(placed.get(movableId).figure,"));
        expect("no cut-out and no upload on a move", false, move.contains("cutout") || move.contains("upload(") || move.contains("worker"));
        String drag = body(stage, "void dragTo(");
        expect("a drag moves only a movable figure", true, drag.contains("if (!placing())"));
        expect("one placement in flight; the newest point waits", true, drag.contains("if (state == State.PLACING) {") && drag.contains("dragTarget = new double[] {across, down, turn};"));
        expect("the waiting point goes when the placement returns", true, body(stage, "private void placedAt(").contains("sendDragTarget();")
            && body(stage, "private void notPlaced(").contains("sendDragTarget();"));
        expect("the last point is sent when the drag ends", true, body(stage, "void dragEnd()").contains("sendDragTarget();"));
        expect("a drag is logged once, not per move", true, body(stage, "private void placedAt(").contains("if (midDrag) {")
            && body(stage, "void dragEnd()").contains("\"npc dragged id=\""));
        expect("no grab area: a drag anywhere moves the figure", false, stage.contains("movableFeetAt(") || stage.contains("GRAB_MARGIN_SHARE"));
        String tapMove = body(stage, "void moveTo(");
        expect("a tap moves only a movable figure", true, tapMove.contains("if (!placing())"));
        expect("a tap uses the same placement as a drag, one in flight", true, tapMove.contains("moveMovable(across, down, turn);")
            && tapMove.contains("if (state == State.PLACING) {") && tapMove.contains("dragTarget = new double[] {across, down, turn};"));
        String placed = body(stage, "private void placedAt(");
        expect("a move keeps the figure, only its anchor changes", true, placed.contains("boolean moved = pending == null && figure.id == movableId && placed.containsKey(figure.id);"));
        expect("a new placement becomes the movable one", true, placed.contains("movableId = figure.id;"));
        expect("moves logged", true, placed.contains("moved ? \"moved\" : \"placed\""));
        String ar = read("src/local/pcphone/ArVision.java");
        String placeNpc = body(ar, "void placeNpc(");
        expect("the new anchor replaces the old one", true, placeNpc.contains("Anchor old = npcAnchors.put(npcId, anchor);"));
        expect("the old anchor is detached", true, placeNpc.contains("old.detach();"));
        String upload = body(stage, "void upload(Uri picture)");
        expect("a new picture keeps the placed figures", false, upload.contains("placed.remove(") || upload.contains("placed.clear(") || upload.contains("npcRemove("));
        expect("a new picture fixes the figure being placed", true, upload.contains("if (placing()) {") && upload.contains("forgetMovable();"));
        String discard = body(stage, "void discardCurrent()");
        expect("the tray X removes the figure still being placed, not a fixed one", true,
            discard.contains("movableId != NONE && placed.remove(movableId) != null") && discard.contains("forgetMovable();"));
        expect("the X shows while cutting, waiting or placing", true,
            body(stage, "boolean discardable()").contains("return pending != null || state == State.CUTTING || placing();"));
        expect("no long press removal", false, stage.contains("boolean removeAt("));
        expect("AR end forgets it", true, body(stage, "void arEnded()").contains("forgetMovable();"));
        expect("clear forgets it", true, body(stage, "void clear(String reason)").contains("forgetMovable();"));
        expect("a kept tap only places a waiting figure", true, body(stage, "void arChanged()").contains("boolean waiting = pending != null && state == State.READY;"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the pane sends taps while a figure takes them", true, body(page, "private void tapOnPicture(").contains("NpcStage.shared.takesTaps()"));
        expect("hint while placing", true, stage.contains("MOVE_HINT = \"Tap or drag to move the dot, pinch to resize, twist to lean, then Fix here\"")
            && body(stage, "String message()").contains("if (message.isEmpty() && placing()) {"));
    }

    private static void dragGesture() {
        FigureDrag drag = new FigureDrag();
        drag.down(100, 100, true);
        expect("inside the slop it is not a drag yet", false, drag.move(104, 103, 10));
        expect("past the slop it drags", true, drag.move(100, 140, 10));
        double[] feet = FigureDrag.feetFor(0.6, 0.55);
        near("the feet go right under the finger across", 0.6, feet[0]);
        near("the feet go right under the finger down", 0.55, feet[1]);
        expect("kept inside the picture", 1.0, FigureDrag.feetFor(0.6, 1.3)[1]);
        expect("kept inside the picture, left", 0.0, FigureDrag.feetFor(-0.2, 0.5)[0]);
        expect("lifting ends a drag (no tap)", true, drag.end());
        expect("only once", false, drag.end());
        drag.down(100, 100, false);
        expect("with no figure being placed a touch never drags", false, drag.move(300, 300, 10));
        expect("so its lift is a tap", false, drag.end());
        drag.down(100, 100, true);
        expect("a still touch is no drag, so its lift is a tap", false, drag.end());
        drag.down(100, 100, true);
        expect("a second finger before moving ends nothing", false, drag.secondFinger());
        expect("and the pinch never becomes a drag", false, drag.move(200, 200, 10));
        drag.down(100, 100, true);
        drag.move(100, 140, 10);
        expect("a second finger ends a running drag", true, drag.secondFinger());
        expect("and it does not come back", false, drag.move(100, 200, 10));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String touch = body(page, "private void touchOnPicture(");
        expect("a drag only with one finger and no pinch", true, touch.contains("motion.getPointerCount() == 1 && !paneZoom.pinched()"));
        expect("a finished drag is skipped before the tap", true,
            touch.indexOf("if (figureDrag.end()) {") >= 0 && touch.indexOf("if (figureDrag.end()) {") < touch.indexOf("tapOnPicture("));
        expect("a second finger ends the drag", true, touch.contains("if (figureDrag.secondFinger()) {"));
        expect("a long press does nothing", false, page.contains("longPressOnPicture("));
        expect("the grab only while placing, anywhere on the picture", true,
            body(page, "private void grabFigure(").contains("figureDrag.down(x, y, shownFrame != null && NpcStage.shared.placing());"));
        expect("the feet go under the finger, no offset", true, body(page, "private void dragFigureTo(").contains("FigureDrag.feetFor(fit.across(x), fit.down(y))"));
        expect("the drag point goes through the zoom", true, body(page, "private void dragFigureTo(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
    }

    // While placing, a tap or drag moves the yellow dot and the feet together: the dot is drawn at the feet themselves,
    // hollow when no surface was found; after Fix it goes and a tap focuses with the ring again.
    private static void placingDotFollowsTapsAndDrags() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String tap = body(page, "private void tapOnPicture(");
        expect("a tap while placing moves the feet there", true, tap.contains("if (onPicture && placing) {\n                NpcStage.shared.moveTo(across, down, frame.rotation);"));
        expect("and focuses there without the ring", true, tap.contains("NpcStage.shared.moveTo(across, down, frame.rotation);\n                focusAt(x, y, false);"));
        expect("a waiting figure is placed before any move", true, tap.indexOf("NpcStage.shared.placeAt(") < tap.indexOf("NpcStage.shared.moveTo("));
        expect("otherwise a tap focuses with the ring", true, tap.contains("focusAt(x, y, true);"));
        expect("the ring only when asked", true, body(page, "private void focusAt(").contains("service.focusOn(spot) && ring"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        String draw = body(layer, "private void drawContent(");
        expect("the dot is drawn at the movable figure's feet", true, draw.contains("if (sprite.movable) {")
            && draw.contains("placingDot.draw(canvas, fit.x((float) sprite.billboard.feetX), fit.y((float) sprite.billboard.feetY), sprite.guessed);"));
        expect("in both drawing paths: sprites for the dot also on GPU, bitmaps only on CPU", true,
            draw.contains("fit != null && view != null ? NpcStage.shared.sprites(view)") && draw.contains("if (figuresOnCanvas) {\n                drawNpc("));
        expect("the overlay keeps redrawing while the dot shows", true, draw.contains("if (moving || dotShown) {"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the dot follows the outline flag, so Fix hides it", true, body(stage, "List<Sprite> sprites(ArView view)").contains("entry.getKey() == outlinedNow")
            && body(stage, "private void changed()").contains("outlinedNow = placing() ? movableId : NONE;"));
        String placed = body(stage, "private void placedAt(");
        expect("no surface found is a guess", true, placed.contains("boolean guessed = GUESSED_SOURCE.equals(source);"));
        expect("and the tray says so", true, placed.contains("show(State.IDLE, guessed ? GUESSED_TEXT : \"\");"));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("the guess is ArVision's fallback source", true, body(ar, "void placeNpc(").contains("source = \"" + NpcStage.GUESSED_SOURCE + "\";"));
        String dot = read("src/local/pcphone/PlacingDot.java");
        expect("the dot uses the focus ring's yellow", true, dot.contains("ring.setColor(FocusRing.COLOUR);") && dot.contains("centre.setColor(FocusRing.COLOUR);"));
        expect("about 14 dp", 14f, PlacingDot.SIZE_DP);
        expect("with a dark halo", true, dot.contains("canvas.drawCircle(x, y, radius, halo);"));
        expect("hollow and dimmed when guessed", true, dot.contains("ring.setAlpha(guessed ? GUESSED_ALPHA : 255);") && dot.contains("if (!guessed) {"));
        expect("no Place here button and no depth slider", false, page.contains("Place here") || page.contains("SeekBar"));
    }

    private static void fixingStopsTheTaps() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("taps place a figure only while one waits", true, body(stage, "boolean takesTaps()").contains("return pending != null;"));
        String gestures = body(stage, "private void endGestures()");
        expect("fix ends any drag", true, body(stage, "void fix()").contains("endGestures();") && gestures.contains("dragging = false;") && gestures.contains("dragTarget = null;"));
        expect("placing means movable", true, body(stage, "boolean placing()").contains("return movable();"));
        String fix = body(stage, "void fix()");
        expect("fix: the figure is no longer movable (undo can make it movable again)", true, fix.contains("forgetMovable();"));
        expect("fix drops a kept tap", true, fix.contains("endGestures();") && gestures.contains("tapWaiting = null;"));
        expect("no unlock", false, stage.contains("void unlock()") || stage.contains("boolean fixed()") || stage.contains("locked"));
        expect("a fixed figure stays placed", false, fix.contains("placed.remove("));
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
        expect("after Fix nothing grabs the figure", true, body(page, "private void grabFigure(").contains("NpcStage.shared.placing()")
            && body(stage, "void moveTo(").contains("if (!placing())"));
    }

    private static void fixButtonInThePane() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("pill text", true, page.contains("FIX_TEXT = \"\\u2713 Fix here\""));
        expect("no unlock chip", false, page.contains("FIXED_TEXT") || page.contains("Fixed \\u00B7 tap to move") || page.contains("unlock()"));
        String button = body(page, "private View npcFixButton()");
        expect("tap on the pill fixes", true, button.contains("setOnClickListener(view -> NpcStage.shared.fix())"));
        expect("red pill", true, button.contains("look.setColor(BUTTON_RED)"));
        expect("touch target at least 48dp high", true, button.contains("setMinHeight(dp(TOUCH_TARGET_DP))") && page.contains("TOUCH_TARGET_DP = 48;"));
        expect("bottom centre", true, body(page, "private FrameLayout.LayoutParams npcFixPlace(").contains("Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM"));
        String show = body(page, "private void showNpcFix(");
        expect("shown only while placing, nothing once fixed", true, show.contains("npcFix.setVisibility(placing ? View.VISIBLE : View.GONE);"));
        expect("lifted above the tray when it shows", true, show.contains("npcFixPlace(trayShown)"));
        expect("in the pane", true, body(page, "private View cameraPane()").contains("cameraPane.addView(npcFixButton(), npcFixPlace(false));"));
        expect("follows the stage", true, body(page, "private void showNpcTray()").contains("showNpcFix("));
    }

    private static void pinchWhilePlacingScalesTheFigure() {
        FigurePinch pinch = new FigurePinch();
        expect("idle until a second finger", false, pinch.active());
        pinch.start(1.7, 100);
        expect("active while placing", true, pinch.active());
        near("twice the span, twice as tall", 3.4, pinch.heightFor(200));
        near("half the span, half as tall", 0.85, pinch.heightFor(50));
        near("same span, same height", 1.7, pinch.heightFor(100));
        expect("end says a figure pinch ended", true, pinch.end());
        expect("a second end does not", false, pinch.end());
        expect("label", "1.7 m", FigurePinch.label(1.7));
        PaneZoom zoom = new PaneZoom();
        zoom.fingerDown();
        zoom.pinchElsewhere();
        expect("a figure pinch is never a tap", true, zoom.pinched());
        expect("and does not zoom the camera", false, zoom.pinchMove(400));
        near("the zoom stays", 1, zoom.zoom());
        String page = read("src/local/pcphone/ConversationActivity.java");
        String start = body(page, "private void pinchStart(");
        expect("while placing the pinch goes to the figure", true,
            start.contains("if (NpcStage.shared.placing())") && start.contains("paneZoom.pinchElsewhere();") && start.contains("figurePinch.start(NpcStage.shared.movableHeightM(), span);"));
        String touch = body(page, "private void touchOnPicture(");
        expect("moves set the figure's height before any zoom", true,
            touch.indexOf("figureShapeChanged(figurePinch.heightFor(span(motion)), figureTwist.leanFor(fingerAngle(motion)))") >= 0
                && touch.indexOf("figureShapeChanged(") < touch.indexOf("paneZoom.pinchMove("));
        String changed = body(page, "private void figureShapeChanged(");
        expect("the figure's height is set and redrawn", true, changed.contains("NpcStage.shared.setMovableHeight(metres);") && changed.contains("cameraDrawing.invalidate();"));
        expect("the label shows metres and lean, not the zoom", true, changed.contains("flashZoomLabel(FigureTwist.label("));
        expect("the end of a figure pinch is logged", true, body(page, "private void pinchEnd()").contains("NpcStage.shared.movableHeightDone();"));
    }

    private static void figureHeightIsPerFigureAndClamped() {
        near("at most 5 m", FigurePinch.MAX_M, FigurePinch.clamp(12));
        near("at least 0.2 m", FigurePinch.MIN_M, FigurePinch.clamp(0.01));
        near("within the range unchanged", 2.5, FigurePinch.clamp(2.5));
        near("NaN is the default", NpcStage.DEFAULT_HEIGHT_M, FigurePinch.clamp(Double.NaN));
        FigurePinch pinch = new FigurePinch();
        pinch.start(4, 100);
        near("a big spread stops at 5 m", 5, pinch.heightFor(1000));
        pinch.start(0.3, 100);
        near("a big squeeze stops at 0.2 m", 0.2, pinch.heightFor(1));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("each placed figure keeps its own height", true, stage.contains("volatile double heightM;") && stage.contains("Placed(NpcFigure figure, float[] feet, double frontAzimuth, boolean guessed, double heightM, double leanDegrees)"));
        String placed = body(stage, "private void placedAt(");
        expect("a new figure starts at the default (or the height Undo kept), a moved one keeps its height", true,
            placed.contains("double height = moved ? placed.get(figure.id).heightM : Double.isNaN(pendingHeightM) ? heightM : pendingHeightM;"));
        expect("drawn with its own height, from its feet", true,
            body(stage, "List<Sprite> sprites(ArView view)").contains("NpcMath.billboard(feet, one.heightM, view.pose, view.model, view.turn)"));
        String set = body(stage, "void setMovableHeight(");
        expect("only the movable figure, clamped", true, set.contains("if (!placing())") && set.contains("FigurePinch.clamp(metres)"));
        expect("status follows the current figure", true, body(stage, "private void changed()").contains("currentHeightNow = placed.containsKey(current) ? placed.get(current).heightM : heightM;"));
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
        expect("second finger starts the pinch", true, touch.contains("MotionEvent.ACTION_POINTER_DOWN") && touch.contains("pinchStart(span(motion), fingerAngle(motion))"));
        expect("outside placing the pinch zooms", true, body(page, "private void pinchStart(").contains("paneZoom.pinchStart(span);"));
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
        expect("transient label fades", true, body(page, "private void flashZoomLabel(").contains("animate().alpha(0f).setStartDelay(ZOOM_LABEL_MS)"));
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
            && body(read("src/local/pcphone/PreviewFrame.java"), "static final class Gpu ").contains("PictureFit.shown(viewWidth, viewHeight, border, width, height, window, zoom, steady)")
            && body(read("src/local/pcphone/PictureFit.java"), "static PictureFit shown(").contains("fit.zoomed(zoom, viewWidth, viewHeight)"));
        expect("only AR frames are zoomed digitally", true, body(page, "private float digitalZoom(").contains("frame != null && frame.fromAr ? paneZoom.zoom() : 1f"));
        expect("the overlay draws with it", true, body(page, "private View cameraPane()").contains("new DrawingLayer(this, (width, height) -> shownFit(width, height))"));
        String picture = body(page, "private void showZoomed()");
        expect("the picture is drawn with it", true, picture.contains("shownFit(cameraView.getWidth(), cameraView.getHeight())") && picture.contains("cameraView.setImageMatrix(pictureMatrix)"));
        expect("picture placed by matrix", true, page.contains("cameraView.setScaleType(ImageView.ScaleType.MATRIX)"));
        expect("rotation or resize redraws the zoom", true, page.contains("cameraView.addOnLayoutChangeListener(") && page.contains("-> showZoomed());"));
        expect("a drag maps through the zoom too", true, body(page, "private void dragFigureTo(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("overlay clips to the visible part", true, layer.contains("PictureFit visible = fit.visibleIn(getWidth(), getHeight());"));
        expect("AR chip stays in the visible corner", true, body(layer, "private void drawVision(").contains("drawChip(canvas, mark.text, mark.dot, visible)"));
        expect("AR frames are marked", true, read("src/local/pcphone/ArVision.java").contains("PreviewFrame.ofPicture(upright, view.turn, true)"));
        expect("Camera2 frames are not", true, read("src/local/pcphone/LiveCamera.java").contains("PreviewFrame.ofPicture(upright, rotation, false)"));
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
            toggle.contains("landscape ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE"));
        expect("no fixed orientations (they forbid the 180 degree flip)", false,
            toggle.contains("SCREEN_ORIENTATION_PORTRAIT ") || toggle.contains("SCREEN_ORIENTATION_LANDSCAPE)") || toggle.contains("SCREEN_ORIENTATION_LANDSCAPE "));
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

    private static void pictureFollowsTheDisplayRotation() {
        int[] displays = {0, 90, 180, 270};
        int[] wantedTurn = {90, 0, 270, 180};
        for (int i = 0; i < displays.length; i++) {
            int turn = DisplayTurn.pictureTurn(90, displays[i]);
            expect("back camera 90, display " + displays[i] + ": picture turn", wantedTurn[i], turn);
            expect("display " + displays[i] + ": the picture's top is the screen's top", true, uprightOnScreen(90, turn, displays[i]));
            expect("display " + displays[i] + ": a picture's shape matches the screen", displays[i] % 180 == 0, turn % 180 != 0);
            expect("display " + displays[i] + ": shown turn is the turn beyond portrait", (turn - 90 + 360) % 360, DisplayTurn.shownTurn(displays[i]));
        }
        expect("sensor 270 at display 0", 270, DisplayTurn.pictureTurn(270, 0));
        expect("sensor 270 at display 90", 180, DisplayTurn.pictureTurn(270, 90));
        expect("portrait view size", "480x640", size(DisplayTurn.viewSize(0, 480, 640)));
        expect("landscape view size", "640x480", size(DisplayTurn.viewSize(90, 480, 640)));
        expect("reverse portrait view size", "480x640", size(DisplayTurn.viewSize(180, 480, 640)));
        expect("reverse landscape view size", "640x480", size(DisplayTurn.viewSize(270, 480, 640)));
        String turn = read("src/local/pcphone/DisplayTurn.java");
        expect("a DisplayListener sees 180 degree flips", true,
            turn.contains("new DisplayManager.DisplayListener()") && turn.contains("displays.registerDisplayListener(listener,"));
        expect("it reads Display.getRotation", true, turn.contains("display.getRotation() * 90"));
        expect("unregistered when done", true, body(turn, "static void unwatch()").contains("displays.unregisterDisplayListener(listener);"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("watched while the camera service runs", true,
            body(camera, "public int onStartCommand(").contains("DisplayTurn.watch(this);") && body(camera, "public void onDestroy()").contains("DisplayTurn.unwatch();"));
        String live = read("src/local/pcphone/LiveCamera.java");
        expect("Camera2 preview turned by the display", true, body(live, "private int shownRotation()").contains("DisplayTurn.pictureTurn(sensorOrientation, DisplayTurn.degrees())"));
        expect("Camera2 preview frames use it", true, body(live, "private void deliverPreview(").contains("int rotation = shownRotation();"));
        expect("the overlay's turn for Camera2 follows the display", true, body(live, "int deviceTurn()").contains("DisplayTurn.shownTurn(DisplayTurn.degrees())"));
    }

    private static void arFollowsTheDisplayRotation() {
        String ar = read("src/local/pcphone/ArVision.java");
        String follow = body(ar, "private void followDisplay(Session session)");
        expect("setDisplayGeometry with the display's rotation", true, follow.contains("session.setDisplayGeometry(degrees / 90, size[0], size[1]);"));
        expect("only when it changed", true, follow.contains("if (degrees == geometryDegrees)"));
        expect("no fixed ROTATION_0 geometry", false, ar.contains("Surface.ROTATION_0"));
        String loop = body(ar, "private void loop(Session session)");
        expect("checked before every update (rotation and size changes)", true, loop.indexOf("followDisplay(session);") >= 0 && loop.indexOf("followDisplay(session);") < loop.indexOf("session.update()"));
        expect("set once at start", true, body(ar, "public void run()").contains("followDisplay(session);"));
        String publish = body(ar, "private void publish(");
        expect("the AR picture, figures, boxes and taps use the display's turn", true,
            publish.contains("DisplayTurn.pictureTurn(sensorOrientation, geometryDegrees)") && publish.contains("DisplayTurn.shownTurn(geometryDegrees)"));
        expect("ARCore's sensor orientation", true, ar.contains("sensorOrientation = sensorOrientationOf(session);"));
        expect("taps map back through the shown frame's turn", true,
            read("src/local/pcphone/ConversationActivity.java").contains("NpcStage.shared.placeAt(across, down, frame.rotation)"));
    }

    // A direction at angle a clockwise in the sensor image lies at a + sensorOrientation from the phone's natural top
    // (the sensor orientation turns the image upright in natural portrait). Shown turned by pictureTurn on a screen whose
    // top lies displayDegrees clockwise from the natural top (the user's up), it lies at a + pictureTurn + display.
    // Upright when both agree for every a.
    private static boolean uprightOnScreen(int sensorOrientation, int pictureTurn, int displayDegrees) {
        return ((pictureTurn + displayDegrees - sensorOrientation) % 360 + 360) % 360 == 0;
    }

    private static String size(int[] size) {
        return size[0] + "x" + size[1];
    }

    private static void noZoomButtons() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("no + button", false, pane.contains("\"+\"") || pane.contains("Zoom in"));
        expect("no - button", false, pane.contains("\"\\u2212\"") || pane.contains("\"-\"") || pane.contains("Zoom out"));
        expect("nine buttons only (no zoom buttons)", 9, count(pane, "buttons.addButton("));
    }

    private static void statusFields() {
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc_movable and camera_zoom in npc status", true,
            command.contains(".put(\"npc_movable\", stage.movableNow()).put(\"camera_zoom\", CameraService.pinchZoom)"));
        expect("no npc_locked", false, command.contains("npc_locked"));
        expect("npc_height_m is the current figure's, beside the default", true,
            command.contains(".put(\"npc_height_m\", stage.currentHeightNow()).put(\"npc_lean_deg\", Math.round(stage.currentLeanNow()))")
                && command.contains(".put(\"npc_default_height_m\", stage.heightM())"));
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
