package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Turning a placed figure around its vertical axis with a two-finger twist (FigureYaw): the angle step and its wrap
// across +-180, the dead zone that keeps a pinch from turning, the 0..360 wrap, the views mode azimuth offset, the
// facing for live meshes and splats, the turn kept per figure and across a move, and the wiring in the pane.
public final class FigureYawCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        wrapAndOffsets();
        twistFollowsTheFingers();
        deadZoneKeepsPinchesStill();
        wrapAcrossHalfTurn();
        turnIsKeptPerFigure();
        paneWiring();
        turnButton();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void wrapAndOffsets() {
        near("wrap keeps 45", 45, FigureYaw.wrap360(45));
        near("wrap -10 is 350", 350, FigureYaw.wrap360(-10));
        near("wrap 360 is 0", 0, FigureYaw.wrap360(360));
        near("wrap 725 is 5", 5, FigureYaw.wrap360(725));
        near("wrap NaN is 0", 0, FigureYaw.wrap360(Double.NaN));
        near("no turn: the view at the camera's angle", 30, FigureYaw.viewAzimuth(30, 0));
        near("turned 90: the camera sees the view 90 further back", 300, FigureYaw.viewAzimuth(30, 90));
        near("negative angle from the front wraps", 260, FigureYaw.viewAzimuth(-10, 90));
        near("live mesh faces front plus turn", 130, FigureYaw.facing(100, 30));
        expect("label", "turn 45\u00b0", FigureYaw.label(45));
        expect("label wraps", "turn 350\u00b0", FigureYaw.label(-10));
        expect("label never shows 360", "turn 0\u00b0", FigureYaw.label(359.7));
    }

    private static void twistFollowsTheFingers() {
        FigureYaw yaw = new FigureYaw();
        expect("not active before a twist", false, yaw.active());
        yaw.start(7, 20, 0);
        expect("active", true, yaw.active());
        expect("for that figure", 7L, yaw.id());
        near("past the dead zone the turn starts from there", 20, yaw.yawFor(-10));
        expect("committed", true, yaw.committed());
        near("counterclockwise on screen grows the yaw", 50, yaw.yawFor(-40));
        near("clockwise on screen lowers it", 0, yaw.yawFor(10));
        near("and wraps below 0", 340, yaw.yawFor(30));
        expect("the end of a turn is reported", true, yaw.end());
        expect("only once", false, yaw.end());
        expect("not active after", false, yaw.active());
    }

    private static void deadZoneKeepsPinchesStill() {
        FigureYaw yaw = new FigureYaw();
        yaw.start(3, 90, 10);
        near("a small wobble does not turn", 90, yaw.yawFor(13));
        near("nor back the other way", 90, yaw.yawFor(6));
        expect("not committed", false, yaw.committed());
        expect("a pinch without a turn reports nothing", false, yaw.end());
        yaw.start(3, 90, 10);
        near("just under the dead zone", 90, yaw.yawFor(10 + FigureYaw.DEAD_ZONE_DEGREES - 0.1));
        yawFor(yaw, 10 + FigureYaw.DEAD_ZONE_DEGREES + 0.1);
        expect("past it commits", true, yaw.committed());
    }

    private static void yawFor(FigureYaw yaw, double angle) {
        yaw.yawFor(angle);
    }

    private static void wrapAcrossHalfTurn() {
        FigureYaw yaw = new FigureYaw();
        yaw.start(1, 0, 170);
        yaw.yawFor(-170);
        expect("170 to -170 is a 20 degree step, not 340", true, yaw.committed());
        near("which starts the turn without a jump", 0, yaw.yawFor(-170));
        near("further clockwise across -180 keeps going", 350, yaw.yawFor(-160));
        FigureYaw round = new FigureYaw();
        round.start(1, 0, 0);
        round.yawFor(-10);
        double now = 0;
        for (int step = 1; step <= 36; step++) {
            now = round.yawFor(FigureTwist.wrap(-10 - step * 10));
        }
        near("a full counterclockwise round comes back to the start", 0, now);
    }

    private static void turnIsKeptPerFigure() {
        near("a moved figure keeps facing the same way", 40, FigureYaw.yawAfterMove(100, 30, 90));
        near("and the sum is the old facing", FigureYaw.wrap360(100 + 30), FigureYaw.wrap360(FigureYaw.facing(90, FigureYaw.yawAfterMove(100, 30, 90))));
        near("wraps", 350, FigureYaw.yawAfterMove(10, 0, 20));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("each placed figure keeps its own turn", true, stage.contains("volatile double turnDegrees;") && stage.contains("volatile boolean turned;"));
        expect("views mode picks the view less the turn", true,
            body(stage, "private static NpcFigure.Blend blendOf(").contains("FigureYaw.viewAzimuth(NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth, one.turnDegrees)"));
        expect("live meshes and splats turn with it", true,
            body(stage, "double frontAzimuthFor(long id)").contains("FigureYaw.facing(one.frontAzimuth, one.turnDegrees)"));
        String placed = body(stage, "private void placedAt(");
        expect("a move keeps a turned figure's facing", true,
            placed.contains("if (before != null && before.turned)") && placed.contains("FigureYaw.yawAfterMove(before.frontAzimuth, before.turnDegrees, now.frontAzimuth)"));
        expect("the turn is clamped to 0..360", true, body(stage, "void setTurn(long id, double degrees)").contains("FigureYaw.wrap360(degrees)"));
        expect("the end of a turn is logged once", true,
            body(stage, "void turnDone(long id, String how)").contains("\"npc rotated id=%d yaw=%.0f (%s)\", id, one.turnDegrees, how"));
        expect("no views are rendered again on a turn", false, body(stage, "void setTurn(long id, double degrees)").contains("build"));
        expect("the twist finds the figure as it is drawn and grabbed", true,
            body(stage, "long figureAt(").contains("NpcMath.coversNear(corners, x, y, margin)"));
    }

    private static void paneWiring() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String touch = body(page, "private void touchOnPicture(");
        expect("the yaw starts with the second finger", true,
            touch.indexOf("yawStart(motion);") > touch.indexOf("pinchStart(span(motion), fingerAngle(motion));"));
        expect("one-finger drags stay as they are", true, touch.contains("motion.getPointerCount() == 1 && !paneZoom.pinched()"));
        expect("the figure twist (lean) comes before the turn", true,
            touch.indexOf("figureShapeChanged(") < touch.indexOf("figureTurned("));
        expect("zoom and turn in the same gesture", true,
            touch.indexOf("paneZoom.pinchMove(span(motion))") < touch.indexOf("figureTurned(figureYaw.yawFor(fingerAngle(motion)))"));
        String start = body(page, "private void yawStart(");
        expect("no turn while a figure is being placed (the twist leans it)", true, start.contains("if (NpcStage.shared.placing() || figurePinch.active())"));
        expect("the figure under the fingers' midpoint", true, start.contains("NpcStage.shared.figureAt(") && start.contains("(motion.getX(0) + motion.getX(1)) / 2"));
        expect("from the figure's own turn", true, start.contains("figureYaw.start(id, NpcStage.shared.turnDegrees(id), fingerAngle(motion));"));
        expect("only past the dead zone", true, body(page, "private void figureTurned(").contains("if (!figureYaw.committed())"));
        expect("the end is logged", true, body(page, "private void pinchEnd()").contains("NpcStage.shared.turnDone(figureYaw.id(), \"twist\");"));
    }

    // The yellow turn handle beside the placing dot: a press and sideways slide turns a 3D figure being placed.
    private static void turnButton() {
        near("no drag, no turn", 30, FigureYaw.yawForDrag(30, 0, 1080));
        near("a full width to the right is one turn", 30, FigureYaw.yawForDrag(30, 1080, 1080));
        near("a quarter width to the right turns clockwise from above (yaw down, as a clockwise twist)", 300, FigureYaw.yawForDrag(30, 270, 1080));
        near("a quarter width to the left turns the other way", 120, FigureYaw.yawForDrag(30, -270, 1080));
        near("no width keeps the yaw", 30, FigureYaw.yawForDrag(30, 500, 0));
        FigureYaw twist = new FigureYaw();
        twist.start(7, 30, 0);
        twist.yawFor(10);
        double twisted = twist.yawFor(100);
        near("same direction as the twist: clockwise lowers the yaw", 300, twisted);
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("no turn arrows on the thumbnails any more", false, page.contains("addTurnButton") || page.contains("NPC_CORNER_TOUCH"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("only placed, shown 3D figures turn", true, body(stage, "boolean turnable(long id)").contains("one != null && !visibility.hidden(id) && one.figure.threeD()"));
        expect("3D: a mesh or splat, or more than one view", true, body(read("src/local/pcphone/NpcFigure.java"), "boolean threeD()").contains("return mesh != null || viewCount() > 1;"));
        expect("a 2D figure never turns, by any path", true, body(stage, "void setTurn(long id, double degrees)").contains("if (one == null || !turnable(id)) {"));
        expect("the twist finds only 3D figures", true, body(stage, "long figureAt(").contains("&& turnable(sprite.id)"));
        expect("the sprite says whether it turns", true, body(stage, "List<Sprite> sprites(ArView view)").contains("one.figure.threeD()"));
        // The handle beside the dot: right of it by default, left only when it would leave the picture.
        float density = 3;
        float distance = PlacingDot.TURN_HANDLE_DISTANCE_DP * density;
        near("right of the dot", 500 + distance, PlacingDot.turnHandleX(500, density, 0, 1080));
        near("left of the dot near the right edge", 1070 - distance, PlacingDot.turnHandleX(1070, density, 0, 1080));
        near("right again when neither side fits", 30 + distance, PlacingDot.turnHandleX(30, density, 0, 80));
        double dotRadius = PlacingDot.SIZE_DP / 2;
        expect("a gap of about one dot radius: 2.5 to 3 radii centre to centre", true,
            PlacingDot.TURN_HANDLE_DISTANCE_DP >= 2.5 * dotRadius && PlacingDot.TURN_HANDLE_DISTANCE_DP <= 3 * dotRadius);
        expect("a 48 dp target", true, PlacingDot.TURN_TOUCH_DP * 2 >= 48);
        expect("a press on the handle takes it", true, PlacingDot.onTurnHandle(560, 400, 560 + 20, 400 + 20, density));
        expect("a press far from it does not", false, PlacingDot.onTurnHandle(560, 400, 560 + 100, 400, density));
        String dot = read("src/local/pcphone/PlacingDot.java");
        expect("the same dot, by the same code, with arrows", true, body(dot, "void drawTurnHandle(").contains("draw(canvas, x, y, false);")
            && body(dot, "void drawTurnHandle(").contains("FocusRing.COLOUR") && body(dot, "void drawTurnHandle(").contains("HALO"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        String draw = body(layer, "private void drawContent(");
        expect("drawn with the dot, at its height, only for a 3D figure", true, draw.contains("if (movable.turnable) {")
            && draw.contains("placingDot.drawTurnHandle(canvas, handleX, dotY);") && draw.indexOf("placingDot.draw(canvas") < draw.indexOf("drawTurnHandle("));
        expect("forgotten when it does not show", true, draw.indexOf("turnHandleId = 0;") < draw.indexOf("if (fit == null"));
        expect("hit test only while drawn", true, body(layer, "long turnHandleAt(").contains("turnHandleId != 0 && PlacingDot.onTurnHandle("));
        String touch = body(page, "private void touchOnPicture(");
        expect("a press on the handle takes the whole touch", true, touch.indexOf("handleTurnId = cameraDrawing.turnHandleAt(motion.getX(), motion.getY());") >= 0
            && touch.indexOf("turnByHandle(motion);\n            return;") < touch.indexOf("switch (motion.getActionMasked())"));
        String turn = body(page, "private void turnByHandle(");
        expect("never moves, drags or picks a figure", false, turn.contains("dragTo(") || turn.contains("moveTo(") || turn.contains("placeAt(") || turn.contains("select(") || turn.contains("tapOnPicture("));
        expect("the drag's touch slop", true, turn.contains("getScaledTouchSlop()"));
        expect("live from the press, by the screen width", true, turn.contains("FigureYaw.yawForDrag(handleTurnStartYaw, slide, getResources().getDisplayMetrics().widthPixels)")
            && turn.contains("stage.setTurn(handleTurnId, yaw);"));
        expect("logged on release", true, turn.contains("stage.turnDone(handleTurnId, \"handle\");"));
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
