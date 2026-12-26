package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// The eraser (T1): the last pane button, only while a figure exists, is a full cleanse: all figures and the whole
// undo/redo history go at once, nothing can be undone or redone, and the tray chip reads "All figures removed".
public final class NpcEraserCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        buttonOnlyWithAFigure();
        removesAllAtOnce();
        historyGoesToo();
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
        expect("the stage reports the change", true, remove.contains("show(State.IDLE, \"\");"));
        expect("nothing to remove: nothing happens", true, remove.contains("if (!hasFigure()) {\n            return false;"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("tap removes all and says so in the tray chip", true, body(page, "private void removeFigure()").contains("if (NpcStage.shared.removeAll()) {\n            flashTrayNote(NpcStage.REMOVED_TEXT);"));
        expect("text", true, stage.contains("REMOVED_TEXT = \"All figures removed\""));
    }

    // A full cleanse: the history goes too, so neither arrow can bring anything back, and AR stops as nothing wants it.
    private static void historyGoesToo() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String remove = body(stage, "boolean removeAll()");
        expect("the whole history is cleared", true, remove.contains("history.clear();"));
        expect("the eraser is not a step", false, remove.contains("history.record("));
        expect("the history is cleared before the stage reports, so the arrows grey out", true,
            remove.indexOf("history.clear();") < remove.indexOf("show(State.IDLE, \"\");"));
        expect("AR is wanted only by figures, a cut-out, a placement or a step", true,
            body(stage, "private void changed()").contains("boolean wanted = pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty()\n            || history.canUndo() || history.canRedo();"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("no Undo bar any more", false, page.contains("undoBar") || page.contains("Undo remove"));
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
