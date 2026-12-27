package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

// Hiding a placed figure with the eye on its thumbnail (FigureVisibility): the hidden set and its published copy, gone
// figures losing their state, a hidden figure left out of every drawing and touch path (canvas sprites, GL figures,
// occlusion, figureAt, twist, selection) while it keeps its place, and the eye in the thumbnail's bottom left corner
// clear of the 3D badge.
public final class FigureHideCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        hiddenSet();
        goneFiguresForgotten();
        leftOutOfDrawing();
        leftOutOfTouch();
        keepsItsPlacement();
        thumbnailButton();
        commandAndLog();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void hiddenSet() {
        FigureVisibility visibility = new FigureVisibility();
        expect("starts shown", false, visibility.hidden(3));
        expect("hiding changes it", true, visibility.set(3, true));
        expect("hidden on the main thread", true, visibility.hidden(3));
        expect("published for the drawing threads", true, visibility.hiddenNow(3));
        expect("hiding again changes nothing", false, visibility.set(3, true));
        expect("others stay shown", false, visibility.hiddenNow(4));
        visibility.set(5, true);
        expect("listed in the order given", "3,5", visibility.text(Arrays.asList(1L, 3L, 5L)));
        expect("showing changes it", true, visibility.set(3, false));
        expect("shown again", false, visibility.hiddenNow(3));
        expect("showing again changes nothing", false, visibility.set(3, false));
    }

    private static void goneFiguresForgotten() {
        FigureVisibility visibility = new FigureVisibility();
        visibility.set(2, true);
        visibility.set(7, true);
        visibility.keepOnly(Arrays.asList(1L, 7L));
        expect("a removed figure loses its state", false, visibility.hiddenNow(2));
        expect("one still placed keeps it", true, visibility.hiddenNow(7));
        visibility.keepOnly(Arrays.<Long>asList());
        expect("all gone, none hidden", "", visibility.text(Arrays.asList(7L)));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("every change trims the hidden set to the placed figures", true,
            body(stage, "private void changed()").contains("visibility.keepOnly(placed.keySet());"));
        expect("not on disk", false, read("src/local/pcphone/FigureVisibility.java").contains("SharedPreferences"));
    }

    private static void leftOutOfDrawing() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("canvas sprites, shadows, outline and dot skip it", true,
            body(stage, "List<Sprite> sprites(ArView view)").contains("if (one == null || visibility.hiddenNow(id)) {\n                continue;"));
        expect("no views blended for it", true,
            body(stage, "NpcFigure.Blend blendFor(").contains("one == null || visibility.hiddenNow(id) ? null"));
        String vision = read("src/local/pcphone/ArVision.java");
        String figures = body(vision, "private List<ArGlRenderer.Figure> figures(");
        int keep = figures.indexOf("kept.add(mesh);");
        int skip = figures.indexOf("if (NpcStage.shared.hiddenNow(id)) {\n                continue;");
        int add = figures.indexOf("figures.add(");
        expect("GL views, live mesh and splat skip it", true, skip > 0 && skip < add);
        expect("its mesh stays loaded while hidden", true, keep > 0 && keep < skip);
        expect("occlusion counts only the figures drawn", true,
            body(vision, "private void occlude(").contains("!figures.isEmpty()"));
    }

    private static void leftOutOfTouch() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String figureAt = body(stage, "long figureAt(");
        expect("figureAt walks the shown sprites", true, figureAt.contains("List<Sprite> shown = sprites(view);"));
        expect("figureAt never returns a hidden one", true, figureAt.contains("&& turnable(sprite.id)")
            && body(stage, "boolean turnable(long id)").contains("!visibility.hidden(id)"));
        expect("no turn for a hidden one", true, body(stage, "void setTurn(long id, double degrees)").contains("if (one == null || !turnable(id)) {"));
        expect("a hidden one cannot be made adjustable", true, body(stage, "boolean select(long id)").contains("visibility.hidden(id)) {\n            return false;"));
        String hide = body(stage, "boolean setHidden(long id, boolean hide)");
        expect("hiding the adjustable one fixes it first", true, hide.contains("if (hide && placing() && movableId == id) {")
            && hide.contains("forgetMovable();") && hide.contains("generation++;") && hide.contains("endGestures();"));
        expect("only a placed figure", true, hide.contains("if (!placed.containsKey(id)) {\n            return false;"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("a tap on a hidden thumbnail says to show it first", true, body(page, "private void adjustFigure(").contains("flashTrayNote(NpcStage.HIDDEN_TEXT);"));
    }

    private static void keepsItsPlacement() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String hide = body(stage, "boolean setHidden(long id, boolean hide)");
        expect("no anchor removed", false, hide.contains("npcRemove") || hide.contains("placed.remove("));
        expect("height, lean and turn untouched", false, hide.contains("heightM =") || hide.contains("leanDegrees =") || hide.contains("turnDegrees ="));
        expect("the mesh queue still keeps hidden figures", true, body(stage, "private List<Long> figureIds()").contains("new ArrayList<>(placed.keySet())"));
    }

    private static void thumbnailButton() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String thumb = body(page, "private View npcThumb(");
        expect("placed thumbnails get the eye", true, thumb.contains("if (hidden != null) {\n            addEyeButton(holder, id, hidden);"));
        expect("a hidden thumbnail is dimmed", true, thumb.contains("thumb.setAlpha(dimmed ? NPC_HIDDEN_ALPHA : 1f);"));
        String eye = body(page, "private void addEyeButton(");
        expect("eye or crossed-out eye", true, eye.contains("hidden ? GlyphView.Glyph.EYE_OFF : GlyphView.Glyph.EYE"));
        expect("a tap toggles it", true, eye.contains("NpcStage.shared.toggleHidden(id)"));
        expect("bottom left corner, the X's size", true, eye.contains("dp(NPC_THUMB_BUTTON_DP), dp(NPC_THUMB_BUTTON_DP), Gravity.BOTTOM | Gravity.START"));
        expect("the X has the same size", true, thumb.contains("dp(NPC_THUMB_BUTTON_DP), dp(NPC_THUMB_BUTTON_DP), Gravity.TOP | Gravity.END"));
        expect("the touch area is larger than the dot", true, eye.contains("dp(NPC_EYE_TOUCH_WIDTH_DP), dp(NPC_EYE_TOUCH_HEIGHT_DP)"));
        String badge = body(page, "private void addViewsBadge(");
        expect("the 3D badge moves to the bottom right, clear of the eye", true, badge.contains("Gravity.BOTTOM | Gravity.END"));
        expect("the 3D badge is short", true, page.contains("VIEWS_BADGE = \"3D\\u00b7\""));
        expect("the thumbnails are rebuilt when a figure is hidden or shown", true,
            body(page, "private void showNpcThumbs(").contains("hidden.equals(shownHidden)"));
    }

    private static void commandAndLog() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("logs npc shown / hidden id=N", true,
            body(stage, "boolean setHidden(long id, boolean hide)").contains("AppLog.info(\"npc \" + (hide ? \"hidden\" : \"shown\") + \" id=\" + id);"));
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc hide N and show N", true, command.contains("case \"hide\":") && command.contains("case \"show\":") && command.contains("stage.setHidden(id, hide)"));
        expect("status lists ids and hidden ones", true, command.contains(".put(\"npc_ids\", stage.figureIdsText()).put(\"npc_hidden\", stage.hiddenIdsText())"));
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
