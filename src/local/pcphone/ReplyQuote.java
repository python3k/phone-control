package local.pcphone;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A typed reply carries the message it answers as a readable prefix, so Claude sees what it refers to and the chat can
// show it again as a quote: [reply to Claude's message of 08:12: "snippet"] text
final class ReplyQuote {

    static final int QUOTE_MAX = 300;
    static final int STRIP_MAX = 70;
    private static final Pattern PREFIX =
        Pattern.compile("^\\[reply to (Claude's|my) message of (\\d{1,2}:\\d{2}): \"([^\"]*)\"\\] ?", Pattern.DOTALL);

    final boolean toClaude;
    final String time;
    final String quoted;
    final boolean shortened;

    private ReplyQuote(boolean toClaude, String time, String quoted, boolean shortened) {
        this.toClaude = toClaude;
        this.time = time;
        this.quoted = quoted;
        this.shortened = shortened;
    }

    // Double quotes inside the quote become single ones, so the prefix always ends at the first closing quote.
    static ReplyQuote of(boolean toClaude, String time, String text) {
        String quoted = shorten(text.replace('"', '\''), QUOTE_MAX);
        return new ReplyQuote(toClaude, time, quoted, quoted.endsWith("\u2026") && !shorten(text, Integer.MAX_VALUE).endsWith("\u2026"));
    }

    static ReplyQuote leading(String line) {
        Matcher match = PREFIX.matcher(line);
        return match.find() ? new ReplyQuote(match.group(1).equals("Claude's"), match.group(2), match.group(3), false) : null;
    }

    static String withoutQuote(String line) {
        Matcher match = PREFIX.matcher(line);
        return match.find() ? line.substring(match.end()) : line;
    }

    static String shorten(String text, int max) {
        String line = text.replaceAll("\\s+", " ").trim();
        if (line.length() <= max) {
            return line;
        }
        int cut = Character.isHighSurrogate(line.charAt(max - 1)) ? max - 1 : max;
        return line.substring(0, cut).trim() + "\u2026";
    }

    String line(String text) {
        return "[reply to " + (toClaude ? "Claude's" : "my") + " message of " + time + ": \"" + quoted + "\"] " + text;
    }

    String shortenedNotice() {
        return "Quote shortened: Claude gets only the first " + QUOTE_MAX + " characters";
    }

    String author() {
        return toClaude ? "Claude" : "You";
    }

    String stripTitle() {
        return "\u21A9 Replying to " + (toClaude ? "Claude" : "you");
    }
}
