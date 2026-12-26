package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class PaneFullscreenCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        stateToggles();
        buttonIsLastInTheColumn();
        pageGivesThePaneEverything();
        systemBarsHideAndComeBack();
        backLeavesFullScreenFirst();
        leavesOnItsOwn();
        toggleOnlyChangesLayout();
        tapsUseTheCurrentSize();
        statusAndReadme();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void stateToggles() {
        PaneFullscreen state = new PaneFullscreen();
        expect("starts in the page", false, state.on());
        expect("a hidden pane cannot fill the screen", false, state.toggle(false));
        expect("still in the page", false, state.on());
        expect("a shown pane can", true, state.toggle(true));
        expect("now full screen", true, state.on());
        expect("status follows", true, PaneFullscreen.shown);
        expect("the same button leaves it", true, state.toggle(true));
        expect("back in the page", false, state.on());
        expect("status follows back", false, PaneFullscreen.shown);
        expect("Back in the page is not taken", false, state.backTaken());
        state.toggle(true);
        expect("Back while full screen is taken", true, state.backTaken());
        expect("and leaves it", false, state.on());
        state.toggle(true);
        expect("camera off leaves it", true, state.leave(PaneFullscreen.Leave.CAMERA_OFF));
        expect("leaving twice changes nothing", false, state.leave(PaneFullscreen.Leave.CAMERA_OFF));
        expect("reason reads plainly", "conversation changed", PaneFullscreen.reason(PaneFullscreen.Leave.CONVERSATION_CHANGED));
    }

    private static void buttonIsLastInTheColumn() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("full screen button comes last but for the eraser", pane.lastIndexOf("buttons.addButton("), pane.indexOf("buttons.addButton(eraserButton())"));
        expect("the eraser follows full screen", true, pane.indexOf("buttons.addButton(eraserButton())") > pane.indexOf("buttons.addButton(fullscreenButton)"));
        expect("it starts with the maximise glyph", true, pane.contains("fullscreenIcon.setGlyph(GlyphView.Glyph.FULLSCREEN);"));
        expect("it is described", true, pane.contains("roundButton(fullscreenIcon, \"Camera full screen\")"));
        String show = body(page, "private void showFullscreen(");
        expect("the glyph turns to restore while full screen", true, show.contains("on ? GlyphView.Glyph.FULLSCREEN_EXIT : GlyphView.Glyph.FULLSCREEN"));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("maximise is drawn", true, glyphs.contains("glyph == Glyph.FULLSCREEN) {\n            drawFullscreen(canvas, false);"));
        expect("restore is drawn", true, glyphs.contains("glyph == Glyph.FULLSCREEN_EXIT) {\n            drawFullscreen(canvas, true);"));
    }

    private static void pageGivesThePaneEverything() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("toggling fills the page with the pane or gives the rows back", true, body(page, "private void showFullscreen(").contains("page.fillWithPane(on);"));
        String folding = read("src/local/pcphone/FoldingPage.java");
        String measure = body(folding, "protected void onMeasure(");
        expect("the pane is measured at the whole page", true, measure.contains("pane.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));"));
        expect("the buttons are laid out for the whole page", true, measure.contains("report(height);"));
        expect("back in the page the buttons get the unfolded height again", true, measure.contains("report(expandedHeight);"));
        String layout = body(folding, "protected void onLayout(");
        expect("the pane covers the page", true, layout.contains("child.layout(0, 0, right - left, bottom - top);"));
        expect("title bar, chat list and input row get no room", true, layout.contains("child.layout(0, 0, 0, 0);"));
        expect("in the page the normal layout runs", true, layout.contains("super.onLayout(changed, left, top, right, bottom);"));
        String show = body(page, "private void showFullscreen(");
        expect("the keyboard is put away on entering", true, show.contains("hideKeyboard();"));
        expect("the menu closes on entering", true, show.contains("slideMenu(false);"));
        expect("the menu cannot be dragged open while full screen", true, page.contains("dragging = !menuOpen && !fullscreen.on() && event.getX() < dp(EDGE_DP);"));
        expect("a re-render does not put the cursor back in the hidden input", true, body(page, "private void keepMainInputFocus()").contains("!fullscreen.on()"));
    }

    private static void systemBarsHideAndComeBack() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("immersive follows the state", true, body(page, "private void showFullscreen(").contains("ImmersiveWindow.apply(getWindow(), on);"));
        expect("immersive comes back with window focus", true, body(page, "public void onWindowFocusChanged(").contains("ImmersiveWindow.apply(getWindow(), true);"));
        expect("and after a turn", true, body(page, "public void onConfigurationChanged(").contains("ImmersiveWindow.apply(getWindow(), true);"));
        String window = read("src/local/pcphone/ImmersiveWindow.java");
        expect("API 30+: bars hidden", true, window.contains("controller.hide(WindowInsets.Type.systemBars());"));
        expect("API 30+: a swipe shows them briefly", true, window.contains("controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);"));
        expect("API 30+: bars shown again", true, window.contains("controller.show(WindowInsets.Type.systemBars());"));
        expect("before API 30: sticky immersive flags", true, window.contains("View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY") && window.contains("View.SYSTEM_UI_FLAG_HIDE_NAVIGATION") && window.contains("View.SYSTEM_UI_FLAG_FULLSCREEN"));
        expect("before API 30: flags cleared", true, window.contains("setSystemUiVisibility(immersive ? LEGACY_FLAGS : 0)"));
        expect("edge to edge past the cut-out", true, window.contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES"));
    }

    private static void backLeavesFullScreenFirst() {
        String back = body(read("src/local/pcphone/ConversationActivity.java"), "public void onBackPressed()");
        int leave = back.indexOf("fullscreen.backTaken()");
        expect("Back asks full screen first", true, leave >= 0 && leave < back.indexOf("menuOpen"));
        expect("and returns before the page moves away", true, back.indexOf("return;", leave) < back.indexOf("moveTaskToBack(true)"));
    }

    private static void leavesOnItsOwn() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String camera = body(page, "private void showCameraPane(");
        expect("camera off leaves full screen", true, camera.indexOf("leaveFullscreen(PaneFullscreen.Leave.CAMERA_OFF)") > camera.indexOf("} else {"));
        String conversation = body(page, "private void showConversation(");
        expect("conversation change leaves full screen", true, conversation.contains("shownSession.id, session == null ? null : session.id)) {\n            leaveFullscreen(PaneFullscreen.Leave.CONVERSATION_CHANGED);"));
        expect("another conversation is a change", true, PaneFullscreen.conversationChanged("a", "b"));
        expect("the same conversation redrawn is not", false, PaneFullscreen.conversationChanged("a", "a"));
        expect("none before and none after is not", false, PaneFullscreen.conversationChanged(null, null));
        expect("losing the conversation is", true, PaneFullscreen.conversationChanged("a", null));
        expect("getting one is", true, PaneFullscreen.conversationChanged(null, "a"));
        expect("keyboard leaves full screen", true, body(page, "private void keyboardShown(").contains("leaveFullscreen(PaneFullscreen.Leave.KEYBOARD);"));
        expect("closing the page clears the status", true, body(page, "protected void onDestroy()").contains("fullscreen.leave(PaneFullscreen.Leave.PAGE_CLOSED);"));
    }

    private static void toggleOnlyChangesLayout() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String toggling = body(page, "private void toggleFullscreen()") + body(page, "private void leaveFullscreen(") + body(page, "private void showFullscreen(");
        for (String restart : new String[] {"CameraService.", "previewSinks", "NpcStage", "DrawingBoard", "resetZoom", "setRequestedOrientation", "removeView", "addView", "recreate("}) {
            expect("toggling never touches " + restart, false, toggling.contains(restart));
        }
    }

    private static void tapsUseTheCurrentSize() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("a tap maps through the pane's current size", true, body(page, "private void tapOnPicture(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        expect("a drag too", true, body(page, "private void dragFigureTo(").contains("shownFit(cameraView.getWidth(), cameraView.getHeight())"));
        expect("a new pane size redraws the picture's transform", true, page.contains("cameraView.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> showZoomed());"));
        expect("the overlay fits the size it is given", true, page.contains("new DrawingLayer(this, (width, height) -> shownFit(width, height))"));
    }

    private static void statusAndReadme() {
        expect("npc status has pane_fullscreen", true, read("src/local/pcphone/NpcCommand.java").contains(".put(\"pane_fullscreen\", PaneFullscreen.shown)"));
        expect("the help lists pane_fullscreen", true, read("client/pcphone.js").contains("pane_fullscreen"));
        expect("the README documents the button", true, read("README.md").contains("pane_fullscreen") && read("README.md").contains("four corners"));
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
