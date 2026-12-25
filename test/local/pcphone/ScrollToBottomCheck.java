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

    private static void buttonIsInThePage() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the button has its content description", true, page.contains("setContentDescription(\"Scroll to the latest message\")"));
        expect("it draws the down chevron", true, page.contains("GlyphView.Glyph.CHEVRON_DOWN"));
        expect("its touch target is 48 dp, centred at the bottom", true, page.contains("new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL)"));
        expect("a tap scrolls smoothly", true, page.contains("messagesScroll.smoothScrollTo("));
        expect("it is re-evaluated on scroll", true, page.contains("setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateScrollButton())"));
        expect("reading history keeps the place on a redraw", true, page.contains("|| readingHistory;"));
        expect("sending jumps back to the bottom", true, page.contains("jumpToBottomOnce = true;\n        send(\"chat-send "));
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
