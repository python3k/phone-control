package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Leaning a figure while it is being placed: a two-finger twist turns the sprite in the picture around its feet, together
// with the pinch; the lean belongs to the figure, survives drags and Undo, stops at Fix, and the canvas, the outline and
// the grab area share one set of corners.
public final class NpcLeanCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        twistAngleMaths();
        pinchAndTwistTogether();
        leanIsPerFigureAndKept();
        noTwistAfterFix();
        rotatedCornersAndGrabArea();
        statusAndLabel();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void twistAngleMaths() {
        near("finger line pointing right", 0, FigureTwist.fingerAngle(0, 0, 10, 0));
        near("finger line pointing down is +90 (clockwise on screen)", 90, FigureTwist.fingerAngle(0, 0, 0, 10));
        near("wrap keeps small angles", 35, FigureTwist.wrap(35));
        near("wrap 190 to -170", -170, FigureTwist.wrap(190));
        near("wrap -190 to 170", 170, FigureTwist.wrap(-190));
        near("wrap -180 to 180", 180, FigureTwist.wrap(-180));
        near("wrap 720 to 0", 0, FigureTwist.wrap(720));
        near("NaN wraps to 0", 0, FigureTwist.wrap(Double.NaN));
        near("snap near 0", 0, FigureTwist.snap(4));
        near("snap near 90", 90, FigureTwist.snap(86));
        near("snap near -90", -90, FigureTwist.snap(-94.5));
        near("no snap outside 5 degrees", 80, FigureTwist.snap(80));
        FigureTwist twist = new FigureTwist();
        expect("idle until a second finger", false, twist.active());
        twist.start(0, 10);
        expect("active", true, twist.active());
        near("fingers turned 35 degrees lean 35", 35, twist.leanFor(45));
        near("fingers turned back lean back", -35, twist.leanFor(-25));
        near("a jitter stays upright (snap)", 0, twist.leanFor(13));
        twist.start(0, 170);
        near("finger line crossing 180 is a small turn", 20, twist.leanFor(-170));
        twist.start(170, 0);
        near("lean past 180 wraps", -170, twist.leanFor(20));
        twist.start(35, 0);
        near("starts from the figure's own lean", 55, twist.leanFor(20));
        expect("end says a twist ended", true, twist.end());
        expect("a second end does not", false, twist.end());
    }

    private static void pinchAndTwistTogether() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String start = body(page, "private void pinchStart(");
        expect("the twist starts with the figure pinch, from the figure's lean", true,
            start.contains("figurePinch.start(NpcStage.shared.movableHeightM(), span);")
                && start.contains("figureTwist.start(NpcStage.shared.movableLeanDegrees(), fingerAngle);"));
        String touch = body(page, "private void touchOnPicture(");
        expect("one move sets height and lean together", true,
            touch.contains("figureShapeChanged(figurePinch.heightFor(span(motion)), figureTwist.leanFor(fingerAngle(motion)))"));
        String changed = body(page, "private void figureShapeChanged(");
        expect("both set and redrawn", true, changed.contains("NpcStage.shared.setMovableHeight(metres);")
            && changed.contains("NpcStage.shared.setMovableLean(leanDegrees);") && changed.contains("cameraDrawing.invalidate();"));
        expect("the end of a twist is logged", true, body(page, "private void pinchEnd()").contains("NpcStage.shared.movableLeanDone();"));
        expect("the finger angle uses the same two fingers as the span", true,
            body(page, "private static double fingerAngle(").contains("motion.getX(0), motion.getY(0), motion.getX(1), motion.getY(1)"));
        FigurePinch pinch = new FigurePinch();
        FigureTwist twist = new FigureTwist();
        pinch.start(1.7, 100);
        twist.start(0, 0);
        near("spread and turn: twice as tall", 3.4, pinch.heightFor(200));
        near("spread and turn: leaned", 30, twist.leanFor(30));
    }

    private static void leanIsPerFigureAndKept() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("each placed figure keeps its own lean", true, stage.contains("volatile double leanDegrees;"));
        String placed = body(stage, "private void placedAt(");
        expect("a drag keeps the lean, a new figure starts upright (or as Undo kept it)", true,
            placed.contains("double lean = moved ? placed.get(figure.id).leanDegrees : pendingLeanDegrees;")
                && placed.contains("new Placed(figure, NpcMath.azimuthDegrees(feet, camera), height, lean)"));
        expect("the eraser keeps the lean for Undo", true, body(stage, "boolean removeFigure(").contains("one.heightM, one.leanDegrees,"));
        expect("Undo at the same spot restores it", true, body(stage, "private void restored(").contains("taken.heightM, taken.leanDegrees)"));
        expect("Undo as waiting keeps it for the next placement", true,
            body(stage, "private void restoreAsPending(").contains("pendingLeanDegrees = taken.leanDegrees;"));
        expect("a new picture starts upright", true, body(stage, "void upload(Uri picture)").contains("pendingLeanDegrees = 0;"));
        expect("drawn with its own lean", true, body(stage, "List<Sprite> sprites(ArView view)").contains("one.leanDegrees));"));
    }

    private static void noTwistAfterFix() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("only the movable figure leans", true, body(stage, "void setMovableLean(").contains("if (!placing())"));
        expect("no movable figure, no lean to start from", true,
            body(stage, "double movableLeanDegrees()").contains("return placing() ? placed.get(movableId).leanDegrees : 0;"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String start = body(page, "private void pinchStart(");
        expect("after Fix two fingers zoom the camera, no twist", true,
            start.indexOf("figureTwist.start(") < start.indexOf("} else {") && start.contains("paneZoom.pinchStart(span);"));
    }

    private static void rotatedCornersAndGrabArea() {
        float[] upright = NpcMath.spriteCorners(100, 400, 100, 100, 0, -1, 0.5, 0);
        nearAll("upright: bottom left, bottom right, top left, top right", new double[] {25, 400, 175, 400, 25, 100, 175, 100}, upright);
        nearAll("no lean is the unleaned sprite", toDouble(NpcMath.spriteCorners(100, 400, 100, 100, 0, -1, 0.5)), upright);
        float[] lying = NpcMath.spriteCorners(100, 400, 100, 100, 0, -1, 0.5, 90);
        nearAll("leaned 90 clockwise: head to the right of the feet", new double[] {100, 325, 100, 475, 400, 325, 400, 475}, lying);
        double[] up = NpcMath.leaned(0, -1, 90);
        near("leaned up x", 1, up[0]);
        near("leaned up y", 0, up[1]);
        expect("lying figure covers a point right of its feet", true, NpcMath.coversNear(lying, 300, 400, 0));
        expect("lying figure no longer covers where its head was", false, NpcMath.coversNear(lying, 100, 150, 0));
        expect("upright figure covers where its head is", true, NpcMath.coversNear(upright, 100, 150, 0));
        expect("margin around the lying figure", true, NpcMath.coversNear(lying, 300, 490, 20));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the sprite's corners are the shared ones, leaned", true,
            body(stage, "float[] corners(").contains("billboard.upX, billboard.upY, widthPerHeight(), leanDegrees);"));
        expect("the grab area uses the leaned corners", true,
            body(stage, "double[] movableFeetAt(").contains("NpcMath.coversNear(sprite.corners(pictureWidth, pictureHeight),"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        String draw = body(layer, "private void drawNpc(");
        expect("the Canvas draws GL's corners with the lean", true,
            draw.contains("ArGlRenderer.spriteOnSurface(sprite.billboard, sprite.widthPerHeight(), sprite.leanDegrees, fit)"));
        expect("the outline follows the same corners", true, draw.contains("path.moveTo(corners[0], corners[1]);"));
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("GL turns the quad around the feet by the lean", true,
            body(gl, "static float[] spriteOnSurface(").contains("NpcMath.spriteCorners(feetX, feetY, headX, headY, b.upX, b.upY, widthPerHeight, leanDegrees)")
                && body(gl, "private void drawFigures(").contains("figure.leanDegrees, fit);"));
        String vision = read("src/local/pcphone/ArVision.java");
        expect("each GL figure carries its own lean from the stage", true,
            body(vision, "private List<ArGlRenderer.Figure> figures(").contains("NpcStage.shared.leanFor(entry.getKey())"));
        expect("leanFor reads the published figures (AR thread)", true, body(stage, "double leanFor(long id)").contains("placedNow.get(id)"));
    }

    private static double[] toDouble(float[] values) {
        double[] out = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i];
        }
        return out;
    }

    private static void statusAndLabel() {
        expect("label with height and lean", "1.7 m \u00b7 35\u00b0", FigureTwist.label(1.7, 35));
        expect("negative lean", "2.0 m \u00b7 -90\u00b0", FigureTwist.label(2, -90));
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc_lean_deg in npc status", true, command.contains(".put(\"npc_lean_deg\", Math.round(stage.currentLeanNow()))"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("status follows the current figure", true,
            body(stage, "private void changed()").contains("currentLeanNow = placed.containsKey(current) ? placed.get(current).leanDegrees : 0;"));
        expect("hint names the twist", true, stage.contains("twist to lean"));
    }

    private static void nearAll(String name, double[] wanted, float[] actual) {
        for (int i = 0; i < wanted.length; i++) {
            near(name + " [" + i + "]", wanted[i], actual[i]);
        }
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
