package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// The eraser (T1, C1): the last pane button, only while a figure exists, removes all figures at once as one undoable
// step; "All figures removed · Undo" shows for 5 s and Undo (or the tray's undo arrow later) brings them all back.
public final class NpcEraserCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        buttonOnlyWithAFigure();
        removesAllAtOnce();
        undoRestores();
        barGoesAfterFiveSeconds();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void buttonOnlyWithAFigure() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("last in the column, after full screen", true, pane.indexOf("buttons.addButton(eraserButton());") > pane.indexOf("buttons.addButton(fullscreenButton);")
            && pane.indexOf("buttons.addButton(eraserButton());") < pane.indexOf("cameraPane.addView(buttons, right);"));
        String button = body(page, "private View eraserButton()");
        expect("eraser glyph", true, button.contains("icon.setGlyph(GlyphView.Glyph.ERASER);"));
        expect("accessibility label", true, button.contains("roundButton(icon, \"Remove all figures\")"));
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

    private static void removesAllAtOnce() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String remove = body(stage, "boolean removeAll()");
        expect("every anchor detached", true, remove.contains("for (Long id : new ArrayList<>(placed.keySet())) {\n            CameraService.npcRemove(id);") && remove.contains("placed.clear();"));
        expect("a waiting figure goes too", true, remove.contains("pending = null;"));
        expect("pending placements and a running cut-out are dropped", true, remove.contains("generation++;"));
        expect("one step in the history, recorded before", true, remove.contains("List<Shot> before = snapshot();") && remove.contains("history.record(before);"));
        expect("nothing to remove: no step", true, remove.indexOf("if (!hasFigure()) {\n            return false;") < remove.indexOf("history.record(before);"));
        expect("the stage reports the change", true, remove.contains("show(State.IDLE, \"\");"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("tap removes all and shows the bar", true, body(page, "private void removeFigure()").contains("NpcStage.shared.removeAll()")
            && body(page, "private void removeFigure()").contains("undoBar.setVisibility(View.VISIBLE);"));
        expect("bar text", true, stage.contains("REMOVED_TEXT = \"All figures removed\"") && body(page, "private View undoBar()").contains("\"Undo\""));
    }

    private static void undoRestores() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("Undo on the bar is the history's undo", true, body(page, "private View undoBar()").contains("hideUndoBar();\n            undoFigures();"));
        String stage = read("src/local/pcphone/NpcStage.java");
        String apply = body(stage, "private void apply(");
        expect("each placed figure comes back with its height, lean and state", true,
            apply.contains("new Placed(shot.figure, shot.feet, shot.frontAzimuth, shot.guessed, shot.heightM, shot.leanDegrees)")
                && apply.contains("if (shot.movable) {\n                movableId = shot.figure.id;"));
        expect("anchored again at its world point", true, apply.contains("anchor(id, placed.get(id).feet);"));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("a new anchor at the same point", true, body(ar, "void restoreNpc(").contains("session.createAnchor(Pose.makeTranslation(feet[0], feet[1], feet[2]))"));
        expect("AR stays on while a step can be undone, so the world points stay valid", true,
            body(stage, "private void changed()").contains("|| history.canUndo() || history.canRedo();"));
    }

    private static void barGoesAfterFiveSeconds() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("hidden after 5 s", true, body(page, "private void removeFigure()").contains("undoBar.postDelayed(hideUndoBar, UNDO_BAR_MS);")
            && page.contains("UNDO_BAR_MS = 5000;"));
        expect("hiding keeps the history (the arrow still undoes)", false, body(page, "private void hideUndoBar()").contains("NpcStage"));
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
