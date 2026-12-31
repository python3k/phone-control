package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Undo, redo and reset of the AR figures' adjustments: one history per figure (FigureEdits over FigureHistory of
// FigurePose); a gesture of many small changes is one step, a gesture that changes nothing is none, a new step drops
// the redo steps, reset goes back to the pose the figure was placed with and is undoable; the arrows and reset sit in
// a row at the camera pane's bottom centre, greyed out when they would do nothing.
public final class FigureEditsCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        linearHistory();
        historyIsBounded();
        oneStepPerGesture();
        perFigure();
        resetToPlaced();
        poseSameness();
        stageRecordsEveryAdjustment();
        stageActsOnTheAdjustableFigure();
        rowAtTheBottom();
        glyphs();
        command();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void linearHistory() {
        FigureHistory<String> history = new FigureHistory<>();
        expect("starts empty", false, history.canUndo() || history.canRedo());
        history.record("a");
        history.record("b");
        expect("undo gives the state before", "b", history.undo("c"));
        expect("redo gives it back", "c", history.redo("b"));
        expect("undo again", "b", history.undo("c"));
        history.record("x");
        expect("a new step drops redo", false, history.canRedo());
        expect("nothing to redo gives null", null, history.redo("x"));
    }

    private static void historyIsBounded() {
        FigureHistory<Integer> history = new FigureHistory<>();
        for (int i = 0; i < FigureHistory.MAX_STEPS + 10; i++) {
            history.record(i);
        }
        expect("at most MAX_STEPS undo steps", FigureHistory.MAX_STEPS, history.undoSteps());
    }

    private static void oneStepPerGesture() {
        FigureEdits edits = new FigureEdits();
        float[] feet = {0, 0, 0};
        FigurePose placed = pose(feet, 1.7, 0, 0, false);
        edits.added(1, placed);
        expect("nothing to undo after placing", false, edits.canUndo(1));
        expect("nothing to reset after placing", false, edits.canReset(1, placed));
        edits.begin(1, placed);
        FigurePose half = pose(feet, 1.8, 0, 0, false);
        edits.begin(1, half);
        FigurePose pinched = pose(feet, 2.0, 5, 0, false);
        expect("a changing gesture is a step", true, edits.end(pinched));
        expect("one step", 1, edits.undoSteps(1));
        edits.begin(1, pinched);
        expect("a gesture that changes nothing is no step", false, edits.end(pose(feet, 2.0, 5, 0, false)));
        expect("still one step", 1, edits.undoSteps(1));
        FigurePose back = edits.undo(1, pinched);
        expect("undo goes back to before the whole gesture", 1.7, back.heightM);
        expect("redo", 2.0, edits.redo(1, back).heightM);
        expect("end without begin is no step", false, edits.end(pinched));
        edits.begin(1, pinched);
        expect("a figure gone ends with no step", false, edits.end(null));
    }

    private static void perFigure() {
        FigureEdits edits = new FigureEdits();
        float[] one = {0, 0, 0};
        float[] two = {1, 0, 0};
        edits.added(1, pose(one, 1.7, 0, 0, false));
        edits.added(2, pose(two, 1.7, 0, 0, false));
        edits.begin(1, pose(one, 1.7, 0, 0, false));
        edits.end(pose(new float[] {0, 0, 1}, 1.7, 0, 0, false));
        expect("figure 1 can undo", true, edits.canUndo(1));
        expect("figure 2 cannot", false, edits.canUndo(2));
        edits.forget(1);
        expect("a forgotten figure has no history", false, edits.canUndo(1) || edits.known(1));
        expect("undo of an unknown figure", null, edits.undo(1, pose(one, 1, 0, 0, false)));
        edits.begin(2, pose(two, 1.7, 0, 0, false));
        expect("open step known", 2L, edits.openId());
        edits.clear();
        expect("clear drops the open step", FigureEdits.NONE, edits.openId());
        expect("clear drops figures", false, edits.known(2));
    }

    private static void resetToPlaced() {
        FigureEdits edits = new FigureEdits();
        float[] feet = {0, 0, 0};
        float[] moved = {2, 0, 0};
        FigurePose placed = pose(feet, 1.7, 0, 0, false);
        edits.added(3, placed);
        FigurePose now = pose(moved, 2.4, 10, 90, true);
        edits.begin(3, placed);
        edits.end(now);
        expect("can reset once changed", true, edits.canReset(3, now));
        FigurePose reset = edits.reset(3, now);
        expect("reset gives the placed pose", true, reset.sameAs(placed));
        expect("reset is a step", 2, edits.undoSteps(3));
        expect("nothing to reset when already so", null, edits.reset(3, reset));
        expect("undo of reset gives the pose before it", true, edits.undo(3, reset).sameAs(now));
    }

    private static void poseSameness() {
        float[] feet = {0, 0, 0};
        expect("same values, same feet", true, pose(feet, 1, 2, 3, false).sameAs(pose(feet, 1, 2, 3, false)));
        expect("another anchor point (new array)", false, pose(feet, 1, 2, 3, false).sameAs(pose(new float[] {0, 0, 0}, 1, 2, 3, false)));
        expect("mirror counts", false, pose(feet, 1, 2, 3, false).sameAs(pose(feet, 1, 2, 3, true)));
        expect("not the same as null", false, pose(feet, 1, 2, 3, false).sameAs(null));
    }

    private static void stageRecordsEveryAdjustment() {
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("placing sets the origin", true, body(stage, "private void placedAt(").contains("edits.added(figure.id, pose(figure.id));"));
        expect("a move ends its step once it lands", true, body(stage, "private void placedAt(").contains("if (moved && !midDrag) {\n            endEdit();"));
        expect("tap move begins", true, body(stage, "void moveTo(").contains("beginEdit(movableId);"));
        expect("drag begins", true, body(stage, "void dragTo(").contains("beginEdit(movableId);"));
        expect("drag end ends", true, body(stage, "void dragEnd()").contains("endEdit();"));
        expect("pinch begins", true, body(stage, "void setMovableHeight(").contains("beginEdit(movableId);"));
        expect("pinch ends", true, body(stage, "void movableHeightDone()").contains("endEdit();"));
        expect("twist lean begins", true, body(stage, "void setMovableLean(").contains("beginEdit(movableId);"));
        expect("twist lean ends", true, body(stage, "void movableLeanDone()").contains("endEdit();"));
        expect("turn begins", true, body(stage, "void setTurn(").contains("beginEdit(id);"));
        expect("turn ends", true, body(stage, "void turnDone(").contains("endEdit();"));
        expect("mirror is one step", true, body(stage, "boolean toggleMirror(").contains("beginEdit(id);\n        mirrors.set(id, on);\n        endEdit();"));
        expect("a failed move ends with no change", true, body(stage, "private void notPlaced(").contains("endEdit();"));
        expect("Fix here ends the step", true, body(stage, "void fix()").contains("endEdit();"));
        for (String gone : new String[] {"void clearPlaced(", "void arEnded()", "void clear(String reason)", "boolean removeAll()"}) {
            expect("histories go with the figures: " + gone, true, body(stage, gone).contains("edits.clear();"));
        }
        expect("a discarded figure loses its history", true, body(stage, "void discardCurrent()").contains("edits.forget(movableId);"));
    }

    private static void stageActsOnTheAdjustableFigure() {
        String stage = read("src/local/pcphone/NpcStage.java");
        String step = body(stage, "private boolean step(String what)");
        expect("only while a figure is adjustable", true, step.contains("if (!placing()) {\n            return false;"));
        expect("the open step ends first", true, step.indexOf("endEdit();") > 0 && step.indexOf("endEdit();") < step.indexOf("FigurePose now = pose(id);"));
        expect("a move in flight is dropped", true, step.contains("endGestures();\n        generation++;"));
        String apply = body(stage, "private void apply(long id, FigurePose pose)");
        expect("a new anchor only for other feet", true, apply.contains("if (old.feet != pose.feet) {\n            anchor(id, pose.feet);"));
        expect("turn and mirror restored", true, apply.contains("now.turnDegrees = pose.turnDegrees;") && apply.contains("mirrors.set(id, pose.mirrored);"));
        String changed = body(stage, "private void changed()");
        expect("greyed state follows the adjustable figure", true, changed.contains("long selected = movableNow ? movableId : NONE;")
            && changed.contains("canResetNow = selected != NONE && edits.canReset(selected, pose(selected));"));
    }

    private static void rowAtTheBottom() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("row added to the pane", true, body(page, "private View cameraPane()").contains("cameraPane.addView(npcEditRow(), npcEditPlace());"));
        String row = body(page, "private View npcEditRow()");
        expect("undo, redo, reset in that order", true, row.indexOf("Glyph.UNDO") < row.indexOf("Glyph.REDO") && row.indexOf("Glyph.REDO") < row.indexOf("Glyph.RESET"));
        expect("they call the stage", true, row.contains("NpcStage.shared.undo()") && row.contains("NpcStage.shared.redo()") && row.contains("NpcStage.shared.reset()"));
        expect("touch targets 48 dp", true, body(page, "private View npcEditButton(").contains("new LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP))")
            && page.contains("TOUCH_TARGET_DP = 48;"));
        String place = body(page, "private FrameLayout.LayoutParams npcEditPlace()");
        expect("bottom centre", true, place.contains("Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM"));
        expect("clear of the column and the list", true, place.contains("setMarginStart(dp(12 + PANE_BUTTON_DP + 12))") && place.contains("setMarginEnd(dp(12 + PANE_BUTTON_DP + 12))"));
        String show = body(page, "private void showNpcEdits()");
        expect("shown while a figure is placed", true, show.contains("stage.placedCount() > 0 ? View.VISIBLE : View.GONE"));
        expect("greyed out when they would do nothing", true, show.contains("showEditButton(npcUndo, stage.canUndoNow());")
            && show.contains("showEditButton(npcRedo, stage.canRedoNow());") && show.contains("showEditButton(npcReset, stage.canResetNow());")
            && body(page, "private void showEditButton(").contains("button.setAlpha(enabled ? 1f : DISABLED_ALPHA);"));
        expect("the message chip moves above the row", true, body(page, "private FrameLayout.LayoutParams npcTextPlace(")
            .contains("aboveEdits ? dp(NPC_EDIT_BOTTOM_DP + TOUCH_TARGET_DP + 8) : dp(12)"));
        expect("they turn upright with the phone", true, body(page, "private void phoneTurned(").contains("npcEdits.getChildAt(i).animate().rotation(iconsTurned)"));
    }

    private static void glyphs() {
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("undo, redo, reset glyphs", true, glyphs.contains("UNDO, REDO, RESET }"));
        expect("redo is undo mirrored", true, glyphs.contains("drawUndo(canvas, true);") && body(glyphs, "private void drawUndo(").contains("canvas.scale(-1f, 1f, 12f, 12f);"));
        expect("reset: anticlockwise circle arrow round a dot", true, body(glyphs, "private void drawReset(").contains("canvas.drawArc(rect, 270f, 300f, false, stroke);")
            && body(glyphs, "private void drawReset(").contains("canvas.drawCircle(12f, centreY, 2f, fill);"));
    }

    private static void command() {
        String command = read("src/local/pcphone/NpcCommand.java");
        expect("npc undo, redo, reset", true, command.contains("case \"undo\":") && command.contains("case \"redo\":") && command.contains("case \"reset\":"));
        expect("status fields", true, command.contains(".put(\"npc_can_undo\", stage.canUndoNow())") && command.contains(".put(\"npc_can_reset\", stage.canResetNow())")
            && command.contains(".put(\"npc_selected\", stage.selectedNow())"));
        String client = read("client/pcphone.js");
        expect("client accepts them", true, client.contains("const edit = (choice === 'undo' || choice === 'redo' || choice === 'reset') && rest.length === 1;"));
    }

    private static FigurePose pose(float[] feet, double height, double lean, double turn, boolean mirrored) {
        return new FigurePose(feet, 0, false, height, lean, turn, turn != 0, mirrored);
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
