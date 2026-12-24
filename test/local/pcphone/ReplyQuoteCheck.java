package local.pcphone;

public final class ReplyQuoteCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        ReplyQuote toClaude = ReplyQuote.of(true, "08:12", "NVDA is up 2.4%\n\novernight.");
        expect("line for Claude", "[reply to Claude's message of 08:12: \"NVDA is up 2.4% overnight.\"] why?", toClaude.line("why?"));
        ReplyQuote toMe = ReplyQuote.of(false, "21:05", "turn the \"torch\" on");
        expect("line for my own message, inner quotes made single",
            "[reply to my message of 21:05: \"turn the 'torch' on\"] and off again", toMe.line("and off again"));
        expect("author Claude", "Claude", toClaude.author());
        expect("author you", "You", toMe.author());
        expect("strip title Claude", "\u21A9 Replying to Claude", toClaude.stripTitle());
        expect("strip title you", "\u21A9 Replying to you", toMe.stripTitle());

        ReplyQuote read = ReplyQuote.leading(toClaude.line("why?\nsecond line"));
        expect("read back: to Claude", true, read.toClaude);
        expect("read back: time", "08:12", read.time);
        expect("read back: quote", "NVDA is up 2.4% overnight.", read.quoted);
        expect("text without quote keeps its lines", "why?\nsecond line", ReplyQuote.withoutQuote(toClaude.line("why?\nsecond line")));
        expect("read back: my own message", false, ReplyQuote.leading(toMe.line("x")).toClaude);
        expect("text with brackets after the quote", "see \"this\"] too", ReplyQuote.withoutQuote(toMe.line("see \"this\"] too")));
        expect("plain message has no quote", null, ReplyQuote.leading("hello [reply to my message of 08:12: \"x\"] y"));
        expect("plain message stays whole", "hello", ReplyQuote.withoutQuote("hello"));
        expect("old saved message has no quote", null, ReplyQuote.leading("[typed] hello"));

        expect("short text stays", "a b c", ReplyQuote.shorten("  a \n b\tc ", 70));
        expect("long text cut with an ellipsis", "abcde\u2026", ReplyQuote.shorten("abcdefgh", 5));
        expect("no space before the ellipsis", "ab\u2026", ReplyQuote.shorten("ab cd", 3));
        expect("never splits a surrogate pair", "ab\u2026", ReplyQuote.shorten("ab\uD83D\uDE00cd", 3));
        StringBuilder long1 = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            long1.append('x');
        }
        expect("long quote is marked shortened", true, ReplyQuote.of(true, "1:00", long1.toString()).shortened);
        expect("short quote is not shortened", false, toClaude.shortened);
        expect("a quote ending in an ellipsis of its own is not shortened", false, ReplyQuote.of(true, "1:00", "wait\u2026").shortened);
        expect("quote kept to 300 characters plus ellipsis", ReplyQuote.QUOTE_MAX + 1, ReplyQuote.of(true, "1:00", long1.toString()).quoted.length());
        expect("a long quote reads back", ReplyQuote.QUOTE_MAX + 1,
            ReplyQuote.leading(ReplyQuote.of(true, "1:00", long1.toString()).line("ok")).quoted.length());
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAIL " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
