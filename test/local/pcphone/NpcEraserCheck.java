package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// The eraser (T1, C1): the last pane button, only while a figure exists, removes it at once; "Figure removed · Undo"
// shows for 5 s and Undo brings the figure back as it was, or as waiting to be placed when AR stopped.
public final class NpcEraserCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        undoWindow();
        buttonOnlyWithAFigure();
        removesAtOnce();
        undoRestores();
        barGoesAfterFiveSeconds();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void undoWindow() {
        FigureUndo<String> undo = new FigureUndo<>();
        expect("nothing to undo at first", false, undo.available(0));
        undo.offer("figure", 1000);
        expect("offered right after", true, undo.available(1000));
        expect("still within 5 s", true, undo.available(5999));
        expect("gone after 5 s", false, undo.available(6000));
        expect("too late gives nothing", null, undo.take(6000));
        undo.offer("figure", 1000);
        expect("in time gives it back", "figure", undo.take(3000));
        expect("only once", null, undo.take(3001));
        undo.offer("figure", 1000);
        undo.clear();
        expect("cleared", false, undo.available(1001));
        expect("the window is 5 s", 5000L, FigureUndo.WINDOW_MS);
    }

    private static void buttonOnlyWithAFigure() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("last in the column, after full screen", true, pane.indexOf("buttons.addButton(eraserButton());") > pane.indexOf("buttons.addButton(fullscreenButton);")
            && pane.indexOf("buttons.addButton(eraserButton());") < pane.indexOf("cameraPane.addView(buttons, right);"));
        String button = body(page, "private View eraserButton()");
        expect("eraser glyph", true, button.contains("icon.setGlyph(GlyphView.Glyph.ERASER);"));
        expect("accessibility label", true, button.contains("roundButton(icon, \"Remove figure\")"));
        expect("red tint", true, button.contains("tint.setColor(ERASER_TINT);") && page.contains("ERASER_TINT = 0x80C62828;"));
        expect("hidden until a figure exists", true, button.contains("eraserButton.setVisibility(View.GONE);"));
        String tray = body(page, "private void showNpcTray()");
        expect("shown exactly while a figure exists", true, tray.contains("boolean figure = stage.hasFigure();")
            && tray.contains("eraserButton.setVisibility(figure ? View.VISIBLE : View.GONE);"));
        expect("the column wraps again", true, tray.contains("paneButtons.requestLayout();"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("a figure: waiting, being placed or fixed", true, body(stage, "boolean hasFigure()").contains("return pending != null || !placed.isEmpty();"));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("glyph drawn", true, glyphs.contains("glyph == Glyph.ERASER) {\n            drawEraser(canvas);"));
        expect("tilted two-tone block over a line", true, body(glyphs, "private void drawEraser(").contains("canvas.rotate(-45f, 12.5f, 10.5f);")
            && body(glyphs, "private void drawEraser(").contains("canvas.drawPath(rubber, fill);")
            && body(glyphs, "private void drawEraser(").contains("canvas.drawLine(12.5f, 20.5f, 21f, 20.5f, stroke);"));
    }

    private static void removesAtOnce() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String remove = body(stage, "boolean removeFigure(");
        expect("anchors detached", true, remove.contains("CameraService.npcRemove(id);") && remove.contains("placed.clear();"));
        expect("a waiting figure goes too", true, remove.contains("pending = null;"));
        expect("pending placements are dropped", true, remove.contains("generation++;"));
        expect("offered for undo with height and state", true, remove.contains("undo.offer(taken, nowMs);")
            && remove.contains("new Removed(one.figure, true, last.getKey() == movableId, one.heightM, one.leanDegrees, one.frontAzimuth, feet,\n                one.guessed);"));
        expect("the stage reports the change (AR stops when nothing wants it)", true, remove.contains("show(State.IDLE, \"\");")
            && body(stage, "private void changed()").contains("boolean wanted = pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty();"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("tap removes and shows the bar", true, body(page, "private void removeFigure()").contains("NpcStage.shared.removeFigure(System.currentTimeMillis())")
            && body(page, "private void removeFigure()").contains("undoBar.setVisibility(View.VISIBLE);"));
        expect("bar text", true, stage.contains("REMOVED_TEXT = \"Figure removed\"") && body(page, "private View undoBar()").contains("\"Undo\""));
    }

    private static void undoRestores() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String undo = body(stage, "boolean undoRemove(");
        expect("only within the window", true, undo.contains("undo.take(nowMs)"));
        expect("same spot while AR tracks", true, undo.contains("taken.wasPlaced && taken.feet != null && tracking && CameraService.npcRestore(taken.figure.id, taken.feet,"));
        expect("else waits to be placed again", true, undo.contains("restoreAsPending(ticket, taken);"));
        String restored = body(stage, "private void restored(");
        expect("height and lean kept", true, restored.contains("new Placed(taken.figure, taken.frontAzimuth, taken.guessed, taken.heightM, taken.leanDegrees)"));
        expect("placing or fixed kept", true, restored.contains("movableId = taken.wasMovable ? taken.figure.id : NONE;"));
        String pending = body(stage, "private void restoreAsPending(");
        expect("as pending, with its height, and says so", true, pending.contains("pending = taken.figure;") && pending.contains("pendingHeightM = taken.heightM;")
            && pending.contains("RESTORED_AS_PENDING_TEXT"));
        expect("the kept height is used when placed", true, body(stage, "private void placedAt(").contains("Double.isNaN(pendingHeightM) ? heightM : pendingHeightM"));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("a new anchor at the same point", true, body(ar, "void restoreNpc(").contains("session.createAnchor(Pose.makeTranslation(feet[0], feet[1], feet[2]))"));
        expect("a new upload drops the undo", true, body(stage, "void upload(Uri picture)").contains("undo.clear();"));
    }

    private static void barGoesAfterFiveSeconds() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("hidden after the window", true, body(page, "private void removeFigure()").contains("undoBar.postDelayed(hideUndoBar, FigureUndo.WINDOW_MS);"));
        expect("hiding ends the undo", true, body(page, "private void hideUndoBar()").contains("NpcStage.shared.forgetUndo();"));
        expect("Undo hides it", true, body(page, "private View undoBar()").contains("undoBar.setVisibility(View.GONE);\n            NpcStage.shared.undoRemove("));
        expect("Undo touch target 48dp", true, body(page, "private View undoBar()").contains("undo.setMinHeight(dp(TOUCH_TARGET_DP));"));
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

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
