package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Several figures with undo and redo (mockup U3_IN_TRAY): attaching adds a figure and fixes the one being placed;
// undo and redo step through one linear history of whole scenes (attach, place, move, drag, pinch and twist, Fix,
// tray X); a new action drops the redo steps; the eraser clears all figures and the history; the arrows sit first in the tray and grey out when there is
// nothing to step to; closing the camera or the pane wipes all and the history; nothing goes to disk.
public final class NpcMultiCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        linearHistory();
        attachAfterUndoDropsRedo();
        historyIsBounded();
        anchorDiff();
        attachAdds();
        everyActionIsAStep();
        undoRedoRestoresAnchors();
        trayArrowsAndThumbnails();
        closingWipesAll();
        nothingOnDisk();
        statusReportsFigures();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void linearHistory() {
        FigureHistory<String> history = new FigureHistory<>();
        expect("nothing to undo at first", false, history.canUndo());
        expect("nothing to redo at first", false, history.canRedo());
        expect("undo with nothing gives null", null, history.undo("now"));
        expect("redo with nothing gives null", null, history.redo("now"));
        history.record("empty");
        history.record("A waiting");
        expect("two steps", 2, history.undoSteps());
        expect("undo gives the scene before", "A waiting", history.undo("A placed"));
        expect("redo is possible after undo", true, history.canRedo());
        expect("redo gives the scene undone", "A placed", history.redo("A waiting"));
        expect("redo used up", false, history.canRedo());
        expect("undo again", "A waiting", history.undo("A placed"));
        expect("and again", "empty", history.undo("A waiting"));
        expect("all undone", false, history.canUndo());
        expect("two redo steps", 2, history.redoSteps());
        history.clear();
        expect("cleared: no undo", false, history.canUndo());
        expect("cleared: no redo", false, history.canRedo());
    }

    // The user's rule: after undoing, any new action (here attaching another figure) drops every redo step; no branches.
    private static void attachAfterUndoDropsRedo() {
        FigureHistory<List<String>> history = new FigureHistory<>();
        List<String> scene = scene();
        scene = act(history, scene, scene("A waiting"));
        scene = act(history, scene, scene("A movable"));
        scene = act(history, scene, scene("A fixed"));
        scene = act(history, scene, scene("A fixed", "B waiting"));
        scene = history.undo(scene);
        expect("undo attach B", scene("A fixed"), scene);
        scene = history.undo(scene);
        expect("undo fix A", scene("A movable"), scene);
        expect("two redo steps waiting", 2, history.redoSteps());
        scene = act(history, scene, scene("A fixed", "C waiting"));
        expect("attach C after undo: redo dropped", false, history.canRedo());
        expect("redo gives nothing", null, history.redo(scene));
        scene = history.undo(scene);
        expect("undo goes back along the one line", scene("A movable"), scene);
        scene = history.redo(scene);
        expect("redo comes back to C, never to B", scene("A fixed", "C waiting"), scene);
    }

    private static void historyIsBounded() {
        FigureHistory<Integer> history = new FigureHistory<>();
        for (int i = 0; i < FigureHistory.MAX_STEPS + 10; i++) {
            history.record(i);
        }
        expect("at most MAX_STEPS undo steps", FigureHistory.MAX_STEPS, history.undoSteps());
        expect("the newest kept", Integer.valueOf(FigureHistory.MAX_STEPS + 9), history.undo(-1));
    }

    private static void anchorDiff() {
        float[] spotA = {0, 0, -1};
        float[] spotB = {1, 0, -1};
        float[] spotAMoved = {0.5f, 0, -1};
        Map<Long, float[]> before = new LinkedHashMap<>();
        before.put(1L, spotA);
        before.put(2L, spotB);
        Map<Long, float[]> after = new LinkedHashMap<>();
        after.put(1L, spotAMoved);
        after.put(3L, spotA);
        AnchorDiff diff = AnchorDiff.between(before, after);
        expect("a figure gone loses its anchor", Collections.singletonList(2L), diff.removed);
        expect("moved and new figures get an anchor", Arrays.asList(1L, 3L), diff.anchored);
        Map<Long, float[]> same = new LinkedHashMap<>(before);
        AnchorDiff none = AnchorDiff.between(before, same);
        expect("same points: nothing removed", true, none.removed.isEmpty());
        expect("same points: nothing anchored again", true, none.anchored.isEmpty());
        Map<Long, float[]> equalCopy = new LinkedHashMap<>();
        equalCopy.put(1L, spotA.clone());
        equalCopy.put(2L, spotB);
        expect("another placement at an equal point is anchored again", Collections.singletonList(1L), AnchorDiff.between(before, equalCopy).anchored);
        Map<Long, float[]> empty = new LinkedHashMap<>();
        expect("eraser: every anchor goes", Arrays.asList(1L, 2L), AnchorDiff.between(before, empty).removed);
        expect("a scene placed again: every anchor comes back", Arrays.asList(1L, 2L), AnchorDiff.between(empty, before).anchored);
    }

    private static void attachAdds() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String upload = body(stage, "void upload(Uri picture)");
        expect("earlier figures stay", false, upload.contains("placed.remove(") || upload.contains("placed.clear(") || upload.contains("npcRemove("));
        expect("the figure being placed is fixed first", true, upload.contains("if (placing()) {")
            && upload.indexOf("forgetMovable();") > upload.indexOf("if (placing()) {"));
        expect("attach is one step, recorded before", true, upload.indexOf("List<Shot> before = snapshot();") < upload.indexOf("forgetMovable();")
            && upload.contains("history.record(before);"));
        expect("no more replacing", false, stage.contains("replacePlaced"));
        expect("several placed figures drawn", true, body(stage, "List<Sprite> sprites(ArView view)").contains("for (Long id : NpcMath.farthestFirst(view.npcs, camera)) {"));
        expect("the new one waits; the first tap places it", true, body(stage, "boolean takesTaps()").contains("return pending != null;"));
        expect("only the latest placed one is movable", true, body(stage, "private void placedAt(").contains("movableId = figure.id;"));
    }

    private static void everyActionIsAStep() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String placed = body(stage, "private void placedAt(");
        expect("place and tap move: one step each", true, placed.contains("if (!moved || !dragGesture) {\n            history.record(before);"));
        expect("a whole drag: one step", true, placed.contains("} else if (!dragRecorded) {\n            history.record(before);\n            dragRecorded = true;"));
        expect("a drag starts a new step", true, body(stage, "void dragTo(").contains("if (!dragging) {\n            dragGesture = true;\n            dragRecorded = false;"));
        expect("a tap move is its own step", true, body(stage, "void moveTo(").contains("dragGesture = false;"));
        expect("pinch and twist: one step per gesture", true, body(stage, "void shapeStart()").contains("shapeBefore = placing() ? snapshot() : null;")
            && body(stage, "private void shapeDone()").contains("history.record(before);"));
        expect("pinch without change: no step", true, body(stage, "private void shapeDone()").contains("shot.heightM != now.heightM || shot.leanDegrees != now.leanDegrees"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the page starts the gesture's step", true, body(page, "private void pinchStart(").contains("NpcStage.shared.shapeStart();"));
        expect("both ends close it", true, body(stage, "void movableHeightDone()").contains("shapeDone();") && body(stage, "void movableLeanDone()").contains("shapeDone();"));
        expect("Fix here: a step", true, body(stage, "void fix()").contains("history.record(snapshot());"));
        expect("eraser: no step, it clears the history", true, body(stage, "boolean removeAll()").contains("history.clear();")
            && !body(stage, "boolean removeAll()").contains("history.record("));
        expect("tray X: a step when it takes a figure", true, body(stage, "void discardCurrent()").contains("if (takes) {\n            history.record(before);"));
        expect("the scene keeps waiting, movable and fixed figures", true, body(stage, "private List<Shot> snapshot()").contains("one.figure.id == movableId")
            && body(stage, "private List<Shot> snapshot()").contains("new Shot(pending, null, false, pendingHeightM, pendingLeanDegrees, 0, false)"));
        expect("a stale placement never adds a step", true, placed.indexOf("return;") < placed.indexOf("history.record(before);"));
    }

    private static void undoRedoRestoresAnchors() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String apply = body(stage, "private void apply(");
        expect("in-flight work is dropped", true, apply.contains("generation++;") && apply.contains("endGestures();"));
        expect("anchors of figures gone are removed", true, apply.contains("for (Long id : diff.removed) {") && apply.contains("CameraService.npcRemove(id);"));
        expect("anchors of figures placed anew or elsewhere are made again", true, apply.contains("for (Long id : diff.anchored) {\n            anchor(id, placed.get(id).feet);"));
        expect("anchors through ArVision.restoreNpc", true, body(stage, "private void anchor(").contains("CameraService.npcRestore(id, feet,"));
        expect("not tracking: the anchor waits", true, body(stage, "private void notAnchored(").contains("unanchored.add(id);"));
        expect("and is made once AR tracks", true, body(stage, "void arChanged()").contains("anchor(id, one.feet);"));
        expect("the failure comes back to the main thread", true, body(stage, "private void anchor(").contains("handler.post(() -> notAnchored(id, feet, why))"));
        String placed = body(stage, "private void placedAt(");
        expect("a stale placement of a placed figure puts its anchor back at its point", true, placed.contains("anchor(figure.id, kept.feet);"));
        expect("a stale placement of a figure not placed is removed", true, placed.contains("if (kept == null) {\n                CameraService.npcRemove(figure.id);"));
        expect("the feet a placement found are kept", true, placed.contains("new Placed(figure, feet, "));
        String ar = read("src/local/pcphone/ArVision.java");
        expect("ArVision replaces an NPC's anchor", true, body(ar, "void restoreNpc(").contains("Anchor old = npcAnchors.put(npcId, anchor);"));
        expect("ArVision's work runs in order on the AR thread", true, body(ar, "void restoreNpc(").contains("tasks.add(") && body(ar, "void removeNpc(").contains("tasks.add("));
        expect("undo and redo report", true, body(stage, "boolean undo()").contains("apply(target);") && body(stage, "boolean redo()").contains("apply(target);"));
        expect("AR ends: placed figures and the history go", true, body(stage, "void arEnded()").contains("history.clear();"));
    }

    private static void trayArrowsAndThumbnails() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String tray = body(page, "private View npcTray()");
        expect("undo first, redo second, then the thumbnails", true, tray.indexOf("npcTray.addView(npcUndo") < tray.indexOf("npcTray.addView(npcRedo")
            && tray.indexOf("npcTray.addView(npcRedo") < tray.indexOf("npcTray.addView(strip"));
        expect("arrow glyphs", true, tray.contains("trayArrow(GlyphView.Glyph.UNDO, \"Undo\")") && tray.contains("trayArrow(GlyphView.Glyph.REDO, \"Redo\")"));
        expect("48dp arrows", true, tray.contains("new LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP))"));
        String show = body(page, "private void showNpcTray()");
        expect("greyed when nothing to undo", true, show.contains("showTrayArrow(npcUndo, canUndo);"));
        expect("greyed when nothing to redo", true, show.contains("showTrayArrow(npcRedo, canRedo);"));
        String arrow = body(page, "private void showTrayArrow(");
        expect("disabled and dimmed", true, arrow.contains("arrow.setEnabled(enabled);") && arrow.contains("arrow.setAlpha(enabled ? 1f : DISABLED_ALPHA);"));
        expect("the tray stays while a step can be undone or redone", true, show.contains("stage.hasFigure() || cutting || canUndo || canRedo || !message.isEmpty()"));
        expect("one thumbnail per figure", true, show.contains("showNpcThumbs(stage.trayPictures(), stage.trayCurrent());"));
        String thumb = body(page, "private View npcThumb(");
        expect("the current one with a yellow border", true, thumb.contains("backing.setStroke(dp(2), PANE_RING);"));
        expect("Undone and Redone in the tray chip", true, body(page, "private void undoFigures()").contains("flashTrayNote(NpcStage.UNDONE_TEXT);")
            && body(page, "private void redoFigures()").contains("flashTrayNote(NpcStage.REDONE_TEXT);"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("texts", true, stage.contains("UNDONE_TEXT = \"Undone\"") && stage.contains("REDONE_TEXT = \"Redone\""));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("glyphs drawn", true, glyphs.contains("glyph == Glyph.UNDO) {\n            drawUndo(canvas, false);")
            && glyphs.contains("glyph == Glyph.REDO) {\n            drawUndo(canvas, true);"));
        expect("redo mirrors undo", true, body(glyphs, "private void drawUndo(").contains("canvas.scale(-1f, 1f, 12f, 12f);"));
    }

    private static void closingWipesAll() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String clear = body(stage, "void clear(String reason)");
        expect("clear: figures, waiting one and history", true, clear.contains("placed.clear();") && clear.contains("pending = null;")
            && clear.contains("history.clear();") && clear.contains("CameraService.npcRemoveAll(reason);"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("camera off clears", true, body(camera, "public void onDestroy()").contains("NpcStage.shared.clear(\"the camera turned off\")"));
        expect("pane closed clears", true, body(camera, "static void showIn(").contains("if (page && !on && pageView) {\n            NpcStage.shared.clear(\"the camera pane closed\");"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("conversation change and app quit clear", true, voice.contains("NpcStage.shared.clear(\"the conversation changed\")")
            && voice.contains("NpcStage.shared.clear(\"the app quits\")"));
        expect("the npc clear command drops the history too", true, body(stage, "void clearPlaced(").contains("history.clear();"));
    }

    private static void nothingOnDisk() {
        for (String name : new String[] {"NpcStage", "NpcFigure", "NpcCutout", "FigureHistory", "AnchorDiff"}) {
            String source = read("src/local/pcphone/" + name + ".java");
            expect(name + " writes no file", false, source.contains("FileOutputStream") || source.contains(".compress(") || source.contains("Files.write")
                || source.contains("createTempFile") || source.contains("openFileOutput"));
        }
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the only preference is the default height", 1, count(stage, ".edit()"));
        expect("the history is not saved", false, body(stage, "String setHeight(").contains("history"));
    }

    private static void statusReportsFigures() {
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc status reports the number of figures", true, command.contains(".put(\"npc_figures\", stage.figureCount())"));
        expect("and the arrows", true, command.contains(".put(\"npc_can_undo\", stage.canUndoNow())") && command.contains(".put(\"npc_can_redo\", stage.canRedoNow())"));
        expect("old fields kept", true, command.contains(".put(\"npc_pending\", stage.pendingNow()).put(\"npc_placed\", stage.placedCount())"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("counted on the main thread, read from any", true, body(stage, "private void changed()").contains("figuresNow = placed.size() + (pending != null ? 1 : 0);"));
    }

    private static List<String> act(FigureHistory<List<String>> history, List<String> now, List<String> next) {
        history.record(now);
        return next;
    }

    private static List<String> scene(String... figures) {
        return Collections.unmodifiableList(new ArrayList<>(Arrays.asList(figures)));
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

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
