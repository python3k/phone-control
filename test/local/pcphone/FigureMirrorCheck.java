package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

// Mirroring a 2D figure with the mirror handle beside the placing dot: a tap flips it left to right and back, the flag
// stays with the figure (Fix here, moves, hide and show), only 2D figures have it, every draw path shows the picture
// flipped through scale x -1, and the tap never moves, drags or picks a figure.
public final class FigureMirrorCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        toggle();
        kept();
        onlyTwoD();
        drawPaths();
        handle();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void toggle() {
        FigureFlags mirrors = new FigureFlags();
        expect("starts unmirrored", false, mirrors.hasNow(4));
        expect("a tap mirrors", true, mirrors.set(4, !mirrors.has(4)));
        expect("mirrored for the drawing threads", true, mirrors.hasNow(4));
        expect("a second tap flips back", true, mirrors.set(4, !mirrors.has(4)));
        expect("back to unmirrored", false, mirrors.hasNow(4));
        String stage = read("src/local/pcphone/NpcStage.java");
        String toggle = body(stage, "boolean toggleMirror(long id)");
        expect("the tap toggles the flag", true, toggle.contains("boolean on = !mirrors.has(id);") && toggle.contains("mirrors.set(id, on);"));
        expect("logged on and off", true, toggle.contains("AppLog.info(\"npc mirrored id=\" + id + \" \" + (on ? \"on\" : \"off\"));"));
        expect("the flipped picture is made at the tap, not in a frame", true, toggle.indexOf("mirrorOf(") < toggle.indexOf("mirrors.set(id, on);"));
    }

    private static void kept() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("kept by id, apart from the placed figure (a move makes a new one)", true, stage.contains("private final FigureFlags mirrors = new FigureFlags();"));
        expect("forgotten only with the figure", true, body(stage, "private void changed()").contains("mirrors.keepOnly(placed.keySet());"));
        expect("not touched by Fix here, moves or hide and show", false, body(stage, "void fix()").contains("mirrors")
            || body(stage, "private void placedAt(").contains("mirrors") || body(stage, "boolean setHidden(").contains("mirrors"));
        FigureFlags mirrors = new FigureFlags();
        mirrors.set(2, true);
        mirrors.keepOnly(Arrays.asList(1L, 2L));
        expect("a figure still placed stays mirrored", true, mirrors.hasNow(2));
        expect("status lists the mirrored ones", true, read("src/local/pcphone/NpcCommand.java").contains(".put(\"npc_mirrored\", stage.mirroredIdsText())"));
    }

    private static void onlyTwoD() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("only a placed, shown 2D figure mirrors", true, body(stage, "boolean mirrorable(long id)").contains("one != null && !visibility.has(id) && !one.figure.threeD()"));
        expect("the tap refuses others", true, body(stage, "boolean toggleMirror(long id)").contains("if (!mirrorable(id)) {\n            return false;"));
        expect("a 3D figure is never drawn mirrored", true, body(stage, "private NpcFigure.Blend blendOf(").contains("if (mirrors.hasNow(id) && !one.figure.threeD()) {"));
        String draw = body(read("src/local/pcphone/DrawingLayer.java"), "private void drawContent(");
        expect("3D gets the turn handle, 2D the mirror handle", true, draw.contains("if (movable.turnable) {\n                placingDot.drawTurnHandle(canvas, handleX, dotY);\n            } else {\n                placingDot.drawMirrorHandle(canvas, handleX, dotY);"));
        expect("hidden figures have no sprite, so no handle", true, body(stage, "List<Sprite> sprites(ArView view)").contains("visibility.hasNow(id)"));
    }

    private static void drawPaths() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String mirror = body(stage, "static Bitmap mirrorOf(Bitmap picture)");
        expect("flipped through scale x -1", true, mirror.contains("flip.setScale(-1, 1);") && mirror.contains("Bitmap.createBitmap(picture, 0, 0, picture.getWidth(), picture.getHeight(), flip, true)"));
        expect("made once per picture", true, mirror.contains("MIRRORED.get(picture)") && mirror.contains("MIRRORED.put(picture, known);"));
        String blend = body(stage, "private NpcFigure.Blend blendOf(");
        expect("the blend carries the flipped picture", true, blend.contains("return NpcFigure.still(mirrorOf(one.figure.front().picture));"));
        expect("the canvas path draws from the blend", true, body(stage, "List<Sprite> sprites(ArView view)").contains("NpcFigure.Blend blend = blendOf(id, one, feet, camera);"));
        expect("the GL path draws from the blend", true, body(stage, "NpcFigure.Blend blendFor(").contains("blendOf(id, one, feet, camera)")
            && read("src/local/pcphone/ArVision.java").contains("NpcStage.shared.blendFor(id, feet, cameraAt)"));
        expect("shadow and feet trim follow the picture shown", true, body(stage, "List<Sprite> sprites(ArView view)").contains("Bitmap picture = blend.first.picture;")
            && body(stage, "List<Sprite> sprites(ArView view)").contains("NpcShadow.under(id, picture,"));
    }

    private static void handle() {
        String dot = read("src/local/pcphone/PlacingDot.java");
        String draw = body(dot, "void drawMirrorHandle(");
        expect("the same dot by the same code", true, draw.contains("draw(canvas, x, y, false);"));
        expect("a vertical line and two triangles facing apart", true, draw.contains("canvas.drawLine(x, y - line,") && draw.contains("for (int side = -1; side <= 1; side += 2) {"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the press asks which handle it is", true, body(page, "private void touchOnPicture(").contains("handleMirrors = cameraDrawing.handleMirrors();"));
        String tap = body(page, "private void mirrorByHandle(");
        expect("a tap within the touch slop toggles", true, tap.contains("getScaledTouchSlop()") && tap.contains("if (!handleTurning && NpcStage.shared.toggleMirror(handleTurnId)) {"));
        expect("never moves, drags or picks a figure", false, tap.contains("dragTo(") || tap.contains("moveTo(") || tap.contains("placeAt(") || tap.contains("select(") || tap.contains("tapOnPicture("));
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
