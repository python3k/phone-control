package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ScrollToBottomCheck {

    private static final int TOLERANCE = 48;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        buttonShowsWheneverNotAtBottom();
        unseenOnlyWhileReadingHistory();
        submitFollowsTheBottom();
        buttonIsInThePage();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void buttonShowsWheneverNotAtBottom() {
        expect("at the very bottom it hides", false, ScrollToBottomRule.awayFromBottom(1000, 800, 1800, TOLERANCE));
        expect("within the tolerance it hides", false, ScrollToBottomRule.awayFromBottom(952, 800, 1800, TOLERANCE));
        expect("just past the tolerance it shows", true, ScrollToBottomRule.awayFromBottom(951, 800, 1800, TOLERANCE));
        expect("far up it shows", true, ScrollToBottomRule.awayFromBottom(0, 800, 1800, TOLERANCE));
        expect("a list shorter than the screen hides it", false, ScrollToBottomRule.awayFromBottom(0, 800, 500, TOLERANCE));
        expect("an over-scroll past the end hides it", false, ScrollToBottomRule.awayFromBottom(1100, 800, 1800, TOLERANCE));
        expect("a smaller screen (keyboard open) at the old place shows it", true, ScrollToBottomRule.awayFromBottom(1000, 500, 1800, TOLERANCE));
    }

    private static void unseenOnlyWhileReadingHistory() {
        expect("a new message while reading history is unseen", true, ScrollToBottomRule.unseenArrived(true, 5, 6));
        expect("no new message, no badge", false, ScrollToBottomRule.unseenArrived(true, 6, 6));
        expect("at the bottom a new message is seen", false, ScrollToBottomRule.unseenArrived(false, 5, 6));
        expect("a deleted message is not new", false, ScrollToBottomRule.unseenArrived(true, 6, 5));
    }

    private static void submitFollowsTheBottom() {
        long none = ScrollToBottomRule.NOT_SUBMITTED;
        expect("without a submit nothing is followed", false, ScrollToBottomRule.followingSubmit(none, 0, 1000));
        expect("right after a submit the bottom is followed", true, ScrollToBottomRule.followingSubmit(12, 1000, 1500));
        expect("also by a redraw before the message arrives", false, ScrollToBottomRule.submitLanded(12, 12));
        expect("the user's new message ends the following", true, ScrollToBottomRule.submitLanded(12, 13));
        expect("an empty chat before the submit", true, ScrollToBottomRule.submitLanded(0, 1));
        expect("a lost submit stops being followed", false,
            ScrollToBottomRule.followingSubmit(12, 1000, 1000 + ScrollToBottomRule.SUBMIT_FOLLOW_MS));
        String page = read("src/local/pcphone/ConversationActivity.java");
        String send = page.substring(page.indexOf("private void sendTyped()"), page.indexOf("sendChat(", page.indexOf("private void sendTyped()")));
        expect("the submit remembers the newest user message", true, send.contains("submittedAfterUserId = newestUserId(shownSession);"));
        String show = page.substring(page.indexOf("private void showConversation("), page.indexOf("private void restoreDrafts("));
        expect("following a submit is not reading history", true, show.contains("&& !followSubmit && awayFromBottom()"));
        expect("following a submit overrides keeping the place", true, show.contains("boolean keepPlace = !followSubmit && ("));
        expect("a redraw at the bottom still goes to the bottom", true, show.contains("messagesScroll.fullScroll(View.FOCUS_DOWN);"));
    }

    private static void buttonIsInThePage() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the button has its content description", true, page.contains("setContentDescription(\"Scroll to the latest message\")"));
        expect("it draws the down chevron", true, page.contains("GlyphView.Glyph.CHEVRON_DOWN"));
        expect("its touch target is 48 dp, centred at the bottom", true, page.contains("new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL)"));
        expect("a tap scrolls smoothly", true, page.contains("messagesScroll.smoothScrollTo("));
        expect("it is re-evaluated on scroll", true, page.contains("setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateScrollButton())"));
        expect("reading history keeps the place on a redraw", true, page.contains("|| readingHistory);"));
        expect("sending jumps back to the bottom", true, page.contains("jumpToBottomOnce = true;\n        submittedAfterUserId = newestUserId(shownSession);\n        submittedAtMs = System.currentTimeMillis();\n        sendChat("));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("the glyph is drawn", true, glyphs.contains("drawChevronDown(canvas);"));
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
