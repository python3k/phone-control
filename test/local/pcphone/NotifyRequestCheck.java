package local.pcphone;

import java.util.HashMap;
import java.util.Map;

public final class NotifyRequestCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        NotifyRequest plain = NotifyRequest.parse(fields("title", "  IBKR   login needed ", "text", "Log in on the phone.\n"));
        expect("the title is trimmed and its spaces folded", "IBKR login needed", plain.title);
        expect("the text is trimmed", "Log in on the phone.", plain.text);
        expect("no session means the caller's", "", plain.session);
        expect("without a tag the title is the key", "IBKR login needed", plain.key());
        expect("not a clear", null, plain.clear);
        expect("the chat note", "[alert] **IBKR login needed**\n\nLog in on the phone.", plain.chatNote());
        expect("the spoken line", "Alert from ibkr: IBKR login needed", plain.spokenFrom("ibkr"));

        NotifyRequest tagged = NotifyRequest.parse(fields("title", "Order filled", "text", "NVDA 10 at 120",
            "tag", "fill-42", "session", "ibkr"));
        expect("a tag is the key", "fill-42", tagged.key());
        expect("an explicit session", "ibkr", tagged.session);
        expect("the content is title and text", "Order filled\nNVDA 10 at 120", tagged.content());

        NotifyRequest clear = NotifyRequest.parse(fields("clear", " fill-42 "));
        expect("a clear names the key", "fill-42", clear.key());
        expect("a clear by a title folds spaces like the title", "IBKR login needed",
            NotifyRequest.parse(fields("clear", "IBKR  login needed")).key());

        refused("no title", fields("text", "x"));
        refused("a blank title", fields("title", "   ", "text", "x"));
        refused("no text", fields("title", "x"));
        refused("a title over 80", fields("title", repeat('a', 81), "text", "x"));
        expect("a title of 80 is fine", 80, NotifyRequest.parse(fields("title", repeat('a', 80), "text", "x")).title.length());
        refused("a text over 1000", fields("title", "x", "text", repeat('b', 1001)));
        expect("a text of 1000 is fine", 1000, NotifyRequest.parse(fields("title", "x", "text", repeat('b', 1000))).text.length());
        refused("--priority (removed)", fields("title", "x", "text", "y", "priority", "high"));
        expect("the refusal says why", NotifyRequest.PRIORITY_REMOVED, problem(fields("title", "x", "text", "y", "priority", "normal")));
        refused("a tag with spaces", fields("title", "x", "text", "y", "tag", "a b"));
        refused("a tag over 40", fields("title", "x", "text", "y", "tag", repeat('t', 41)));
        refused("an empty clear", fields("clear", "  "));

        SessionDirectory directory = new SessionDirectory(60000);
        directory.connectionOpened("aaaa1111", "ibkr", true, 1000);
        directory.connectionOpened("bbbb2222", "pcphone", true, 1000);
        expect("a session is found by its name", "aaaa1111", directory.idNamed("IBKR", 2000));
        expect("an unknown name finds nothing", null, directory.idNamed("nobody", 2000));
        directory.connectionClosed("aaaa1111", 3000);
        expect("an offline session is still found by its name", "aaaa1111", directory.idNamed("ibkr", 3000 + 120000));
        expect("its name", "ibkr", directory.nameOf("aaaa1111"));
        directory.markBusy("bbbb2222", 5000);
        long alert = directory.addAlert("bbbb2222", plain.chatNote(), 5001);
        expect("the alert goes into the chat", true, alert > 0);
        expect("the alert leaves the typing dots on", true, directory.busy("bbbb2222", 5002));
        expect("an alert for an unknown session goes nowhere", 0L, directory.addAlert("zzzz", "x", 5003));

        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Map<String, String> fields(String... pairs) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static String repeat(char c, int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            text.append(c);
        }
        return text.toString();
    }

    private static String problem(Map<String, String> fields) {
        try {
            NotifyRequest.parse(fields);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private static void refused(String what, Map<String, String> fields) {
        boolean thrown = false;
        try {
            NotifyRequest.parse(fields);
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        expect(what + " is refused", true, thrown);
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
