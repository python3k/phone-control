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

// Several figures, edited per figure (mockup L1_TAP_TO_ADJUST): attaching adds a figure and fixes the one being placed;
// the figures stand in a vertical list at the pane's left, one thumbnail each in attach order, scrolling with a thin
// yellow bar; a tap on a thumbnail makes that figure adjustable again (the one adjusted before is fixed first), its X
// removes only that figure; the eraser clears all; there is no undo/redo; closing the camera or the pane wipes all;
// nothing goes to disk.
public final class NpcMultiCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        attachAdds();
        tapToAdjust();
        removeOne();
        listOrderIsFixed();
        noUndoRedo();
        verticalList();
        closingWipesAll();
        nothingOnDisk();
        statusReportsFigures();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void attachAdds() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String upload = body(stage, "void upload(Uri picture)");
        expect("earlier figures stay", false, upload.contains("placed.remove(") || upload.contains("placed.clear(") || upload.contains("npcRemove("));
        expect("the figure being placed is fixed first", true, upload.contains("if (placing()) {")
            && upload.indexOf("forgetMovable();") > upload.indexOf("if (placing()) {"));
        expect("no more replacing", false, stage.contains("replacePlaced"));
        expect("several placed figures drawn", true, body(stage, "List<Sprite> sprites(ArView view)").contains("for (Long id : NpcMath.farthestFirst(view.npcs, camera)) {"));
        expect("the new one waits; the first tap places it", true, body(stage, "boolean takesTaps()").contains("return pending != null;"));
        expect("only the latest placed one is movable", true, body(stage, "private void placedAt(").contains("movableId = figure.id;"));
    }

    private static void tapToAdjust() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String select = body(stage, "boolean select(long id)");
        expect("only a placed figure", true, select.contains("if (!placed.containsKey(id)) {\n            return false;"));
        expect("not while one waits or is cut out", true, select.contains("if (pending != null || state == State.CUTTING || visibility.hidden(id)) {\n            return false;"));
        expect("the one adjusted before is fixed first", true, select.contains("AppLog.info(\"npc fixed id=\" + movableId + \" (another figure picked)\");")
            && select.indexOf("(another figure picked)") < select.indexOf("movableId = id;"));
        expect("a move in flight is dropped", true, select.contains("generation++;") && select.contains("endGestures();")
            && select.indexOf("generation++;") < select.indexOf("movableId = id;"));
        expect("it becomes movable: dot, drag, pinch, twist, Fix here", true, select.contains("movableId = id;") && select.contains("show(State.IDLE, \"\");")
            && body(stage, "private boolean movable()").contains("movableId != NONE && pending == null && state != State.CUTTING && placed.containsKey(movableId)"));
        expect("a dropped move puts the anchor back at its point", true, body(stage, "private void placedAt(").contains("anchor(figure.id, kept.feet);"));
        expect("the moved figure keeps its height and lean", true, body(stage, "private void placedAt(").contains("double height = moved ? placed.get(figure.id).heightM"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String thumb = body(page, "private View npcThumb(");
        expect("a tap on a thumbnail adjusts that figure", true, thumb.contains("thumb.setOnClickListener(view -> adjustFigure(id));"));
        expect("refused while one waits: the tray says why", true, body(page, "private void adjustFigure(").contains("flashTrayNote(NpcStage.WAITING_FIRST_TEXT);"));
        expect("text", true, stage.contains("WAITING_FIRST_TEXT = \"Place or remove the waiting figure first\""));
        expect("the selected one has a yellow border", true, thumb.contains("backing.setStroke(dp(current ? 3 : 2), current ? PANE_RING : NPC_THUMB_EDGE);"));
    }

    private static void removeOne() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String remove = body(stage, "boolean remove(long id)");
        expect("only that figure and its anchor", true, remove.contains("placed.remove(id);") && remove.contains("CameraService.npcRemove(id);")
            && !remove.contains("placed.clear("));
        expect("a move in flight for it is dropped", true, remove.contains("if (wasMovable) {\n            endGestures();\n            generation++;\n            forgetMovable();"));
        expect("AR stops with no figure left", true, body(stage, "private void changed()").contains(
            "boolean wanted = pending != null || state == State.CUTTING || state == State.PLACING || !placed.isEmpty();"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("every thumbnail has an X", true, body(page, "private View npcThumb(").contains("discard.setOnClickListener(view -> removeOneFigure(id));")
            && !body(page, "private View npcThumb(").contains("if (current) {"));
        expect("X on a placed figure removes it, else the waiting one is discarded", true,
            body(page, "private void removeOneFigure(").contains("if (!stage.remove(id)) {\n            stage.discardCurrent();"));
        expect("ids in the list's order, NONE for a cut-out", true, body(stage, "List<Long> trayIds()").contains("ids.add(NONE);"));
    }

    private static void noUndoRedo() {
        expect("no FigureHistory", false, new java.io.File("src/local/pcphone/FigureHistory.java").exists());
        expect("no AnchorDiff", false, new java.io.File("src/local/pcphone/AnchorDiff.java").exists());
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("no history in the stage", false, stage.contains("history") || stage.contains("undo") || stage.contains("redo"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("no arrows", false, page.contains("npcUndo") || page.contains("npcRedo") || page.contains("Glyph.UNDO") || page.contains("Glyph.REDO"));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("no arrow glyphs", false, glyphs.contains("UNDO") || glyphs.contains("drawUndo"));
    }

    private static void verticalList() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String tray = body(page, "private View npcTray()");
        expect("a vertical scrolling list", true, tray.contains("npcTray = new android.widget.ScrollView(this);")
            && tray.contains("npcThumbs.setOrientation(LinearLayout.VERTICAL);"));
        expect("thin yellow scroll bar, always shown", true, tray.contains("npcTray.setScrollbarFadingEnabled(false);")
            && tray.contains("npcTray.setScrollBarSize(dp(NPC_SCROLLBAR_DP));") && tray.contains("bar.setColor(PANE_RING);")
            && tray.contains("npcTray.setVerticalScrollbarThumbDrawable(bar);"));
        String place = body(page, "private FrameLayout.LayoutParams npcTrayPlace()");
        expect("at the pane's left, top to bottom", true, place.contains("place.gravity = Gravity.START | Gravity.TOP;")
            && place.contains("place.topMargin = dp(8);") && place.contains("place.bottomMargin = dp(8);"));
        String show = body(page, "private void showNpcTray()");
        expect("one thumbnail per figure, in attach order", true, show.contains("showNpcThumbs(pictures, stage.trayIds(), stage.trayViewCounts(), stage.trayHidden(), stage.trayCurrent());"));
        expect("a new one scrolls into view", true, body(page, "private void showNpcThumbs(").contains("npcTray.post(() -> npcTray.fullScroll(View.FOCUS_DOWN));"));
        expect("the tray text sits right of the list", true, body(page, "private FrameLayout.LayoutParams npcTextPlace(").contains("besideList ? npcListRight() + dp(6) : dp(12)"));
        expect("the vision chip keeps clear of the list", true, show.contains("cameraDrawing.keepLeftClear(listed ? npcListRight() : 0);")
            && body(read("src/local/pcphone/DrawingLayer.java"), "private void drawChip(").contains("float left = Math.max(fit.left + inset, leftClear);"));
        String fix = body(page, "private FrameLayout.LayoutParams npcFixPlace()");
        expect("Fix here at the top centre", true, fix.contains("place.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;"));
        expect("below the zoom label", true, fix.contains("place.topMargin = dp(FIX_TOP_DP);") && page.contains("FIX_TOP_DP = 36;")
            && body(page, "private FrameLayout.LayoutParams zoomLabelPlace()").contains("place.topMargin = dp(8);"));
        expect("clear of the list and the button column", true, fix.contains("place.setMarginStart(dp(12 + PANE_BUTTON_DP + 12));")
            && fix.contains("place.setMarginEnd(dp(12 + PANE_BUTTON_DP + 12));") && 12 + 44 + 12 > 6 + 52 + 4 + 2);
        expect("the tray chip no longer steps over Fix here", false, page.contains("aboveFix"));
    }

    // The user saw a thumbnail jump when a figure was adjusted: the list follows the attach order (ids are handed out
    // one up at each attach), never the map's order, so select, move, pinch, fix and removing another keep it.
    private static void listOrderIsFixed() {
        Map<Long, String> map = new LinkedHashMap<>();
        map.put(1L, "A");
        map.put(2L, "B");
        map.put(3L, "C");
        map.put(4L, "D");
        map.remove(2L);
        map.put(2L, "B moved");
        map.put(1L, "A pinched");
        map.remove(4L);
        expect("select, move, pinch, fix, remove another: the rest keep their order", Arrays.asList(1L, 2L, 3L), NpcMath.attachOrder(map.keySet()));
        expect("whatever order the ids come in", Arrays.asList(1L, 5L, 9L), NpcMath.attachOrder(Arrays.asList(9L, 1L, 5L)));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("thumbnails in attach order", true, body(stage, "List<Bitmap> trayPictures()").contains("for (Long id : NpcMath.attachOrder(placed.keySet())) {"));
        expect("their ids in the same order", true, body(stage, "List<Long> trayIds()").contains("List<Long> ids = NpcMath.attachOrder(placed.keySet());"));
        expect("the border on the same index", true, body(stage, "int trayCurrent()").contains("return NpcMath.attachOrder(placed.keySet()).indexOf(movableId);"));
        expect("ids one up per attach", true, body(stage, "void upload(Uri picture)").contains("long id = nextId++;"));
        expect("picking a figure does not touch the figures", false, body(stage, "boolean select(long id)").contains("placed.put(") || body(stage, "boolean select(long id)").contains("placed.remove("));
    }

    private static void closingWipesAll() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String clear = body(stage, "void clear(String reason)");
        expect("clear: figures and the waiting one", true, clear.contains("placed.clear();") && clear.contains("pending = null;")
            && clear.contains("CameraService.npcRemoveAll(reason);"));
        String camera = read("src/local/pcphone/CameraService.java");
        expect("camera off clears", true, body(camera, "public void onDestroy()").contains("NpcStage.shared.clear(\"the camera turned off\")"));
        expect("pane closed clears", true, body(camera, "static void showIn(").contains("if (page && !on && pageView) {\n            NpcStage.shared.clear(\"the camera pane closed\");"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("conversation change and app quit clear", true, voice.contains("NpcStage.shared.clear(\"the conversation changed\")")
            && voice.contains("NpcStage.shared.clear(\"the app quits\")"));
        expect("the npc clear command removes every anchor", true, body(stage, "void clearPlaced(").contains("CameraService.npcRemoveAll(reason);"));
    }

    private static void nothingOnDisk() {
        for (String name : new String[] {"NpcStage", "NpcFigure", "NpcCutout"}) {
            String source = read("src/local/pcphone/" + name + ".java");
            expect(name + " writes no file", false, source.contains("FileOutputStream") || source.contains(".compress(") || source.contains("Files.write")
                || source.contains("createTempFile") || source.contains("openFileOutput"));
        }
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the only preference is the default height", 1, count(stage, ".edit()"));
    }

    private static void statusReportsFigures() {
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc status reports the number of figures", true, command.contains(".put(\"npc_figures\", stage.figureCount())"));
        expect("no undo/redo fields", false, command.contains("npc_can_undo") || command.contains("npc_can_redo"));
        expect("old fields kept", true, command.contains(".put(\"npc_pending\", stage.pendingNow()).put(\"npc_placed\", stage.placedCount())"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("counted on the main thread, read from any", true, body(stage, "private void changed()").contains("figuresNow = placed.size() + (pending != null ? 1 : 0);"));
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
