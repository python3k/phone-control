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

    private ReplyQuote(boolean toClaude, String time, String quoted) {
        this.toClaude = toClaude;
        this.time = time;
        this.quoted = quoted;
    }

    // Double quotes inside the quote become single ones, so the prefix always ends at the first closing quote.
    static ReplyQuote of(boolean toClaude, String time, String text) {
        return new ReplyQuote(toClaude, time, shorten(text.replace('"', '\''), QUOTE_MAX));
    }

    static ReplyQuote leading(String line) {
        Matcher match = PREFIX.matcher(line);
        return match.find() ? new ReplyQuote(match.group(1).equals("Claude's"), match.group(2), match.group(3)) : null;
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

    String author() {
        return toClaude ? "Claude" : "You";
    }

    String stripTitle() {
        return "\u21A9 Replying to " + (toClaude ? "Claude" : "you");
    }
}
