package local.pcphone;

import java.util.List;

public final class SessionDirectoryCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        SessionDirectory directory = new SessionDirectory(LEASE);
        expect("nothing selected at first", null, directory.selected());
        directory.connectionOpened("aaaa1111", "workspace aaaa", false, 1000);
        expect("an open connection is green", true, directory.green("aaaa1111", 1000));
        expect("refresh picks the only green session", null, directory.refreshSelection(1000));
        expect("the only green session is selected", "aaaa1111", directory.selected());

        directory.connectionOpened("bbbb2222", "workspace bbbb", false, 2000);
        directory.refreshSelection(2000);
        expect("a second session does not steal the selection", "aaaa1111", directory.selected());
        expect("the selected session may speak", true, directory.maySpeak("aaaa1111"));
        expect("another session may not speak", false, directory.maySpeak("bbbb2222"));

        directory.connectionClosed("aaaa1111", 3000);
        expect("closed but within the lease stays green", true, directory.green("aaaa1111", 3000 + LEASE - 1));
        expect("closed and past the lease turns grey", false, directory.green("aaaa1111", 3000 + LEASE));
        expect("refresh within the lease drops nothing", null, directory.refreshSelection(3000 + LEASE - 1));
        expect("refresh after the lease names the dropped session", "aaaa1111", directory.refreshSelection(3000 + LEASE));
        expect("the selection does not move to another session", "aaaa1111", directory.selected());
        expect("a grey selection is not reachable, so listening ends", false, directory.selectedReachable(3000 + LEASE));
        expect("the grey selection is reported only once", null, directory.refreshSelection(3000 + LEASE + 5000));
        expect("the other session still may not speak", false, directory.maySpeak("bbbb2222"));
        directory.connectionOpened("aaaa1111", "workspace aaaa", false, 3000 + LEASE + 6000);
        expect("the selected session coming back is reachable again", true, directory.selectedReachable(3000 + LEASE + 6000));
        directory.connectionClosed("aaaa1111", 3000 + LEASE + 7000);
        expect("going grey again is reported again", "aaaa1111", directory.refreshSelection(3000 + 2 * LEASE + 7000));

        directory.connectionClosed("bbbb2222", 4000);
        long allGrey = 4000 + 3 * LEASE;
        expect("no session green", false, directory.anyGreen(allGrey));
        expect("the user picks another session", true, directory.select("bbbb2222"));
        expect("a newly picked grey session is reported once", "bbbb2222", directory.refreshSelection(allGrey));

        SessionDirectory none = new SessionDirectory(LEASE);
        expect("with nothing selected anyone may speak", true, none.maySpeak("bbbb2222"));
        expect("with nothing selected listening is allowed", true, none.selectedReachable(0));
        expect("select by name", true, directory.select("workspace aaaa"));
        expect("selected by name", "aaaa1111", directory.selected());
        expect("select by id prefix", true, directory.select("bbbb"));
        expect("unknown session cannot be selected", false, directory.select("zzzz"));

        directory.connectionOpened("aaaa1111", "my task", true, 100000);
        directory.connectionOpened("aaaa1111", "workspace aaaa", false, 100001);
        List<SessionDirectory.Session> list = directory.newestFirst(100001);
        expect("an explicit name is kept over a default one", "my task", list.get(0).name);
        expect("newest first", "aaaa1111", list.get(0).id);
        expect("green flag in the copy", true, list.get(0).green);
        expect("grey flag in the copy", false, list.get(1).green);

        directory.addMessage("aaaa1111", SessionDirectory.FROM_USER, "hello there", false, 7, true, 100002);
        directory.addMessage("aaaa1111", SessionDirectory.FROM_CLAUDE, "hi", false, -1, true, 100003);
        SessionDirectory.Session withMessages = directory.newestFirst(100003).get(0);
        expect("a user turn is not delivered yet", false, withMessages.messages.get(0).delivered);
        expect("a reply counts as delivered", true, withMessages.messages.get(1).delivered);
        directory.markDelivered("aaaa1111", 7);
        expect("acked turn is delivered", true, directory.newestFirst(100003).get(0).messages.get(0).delivered);

        for (int i = 0; i < SessionDirectory.MAX_MESSAGES + 5; i++) {
            directory.addMessage("bbbb2222", SessionDirectory.FROM_CLAUDE, "line " + i, false, -1, true, 20000 + i);
        }
        SessionDirectory.Session capped = find(directory.newestFirst(30000), "bbbb2222");
        expect("messages capped", SessionDirectory.MAX_MESSAGES, capped.messages.size());
        expect("the oldest messages go first", "line 5", capped.messages.get(0).text);

        SessionDirectory many = new SessionDirectory(LEASE);
        for (int i = 0; i < SessionDirectory.MAX_CONVERSATIONS + 3; i++) {
            many.connectionOpened("id" + i, "s" + i, false, i * LEASE * 2);
            many.connectionClosed("id" + i, i * LEASE * 2);
        }
        expect("conversations capped", SessionDirectory.MAX_CONVERSATIONS, many.newestFirst(LEASE * 1000).size());

        directory.addMessage("aaaa1111", SessionDirectory.FROM_USER, "tab\there\nnew line \\ slash", true, 9, false, 40000);
        SessionDirectory copy = SessionDirectory.decode(directory.encode(), LEASE);
        SessionDirectory.Session restored = find(copy.newestFirst(40000), "aaaa1111");
        SessionDirectory.Message last = restored.messages.get(restored.messages.size() - 1);
        expect("text survives saving", "tab\there\nnew line \\ slash", last.text);
        expect("typed flag survives saving", true, last.typed);
        expect("name survives saving", "my task", restored.name);
        expect("selection survives saving", directory.selected(), copy.selected());
        expect("after loading no connection is open", false, copy.green("aaaa1111", 200000 + LEASE));
        expect("a broken file gives an empty directory", 0, SessionDirectory.decode("S\tx\nM\tbad", LEASE).newestFirst(0).size());

        directory.clearHistory(100003);
        List<SessionDirectory.Session> cleared = directory.newestFirst(100003);
        expect("clearing keeps only green sessions", 1, cleared.size());
        expect("clearing empties their messages", 0, cleared.get(0).messages.size());

        SessionDirectory fresh = new SessionDirectory(LEASE);
        fresh.seen("cccc3333", 1000);
        fresh.addMessage("cccc3333", SessionDirectory.FROM_CLAUDE, "hi", false, -1, true, 1000);
        expect("a one-shot command does not create a session", 0, fresh.newestFirst(1000).size());
        expect("unknown session", false, fresh.known("cccc3333"));
        fresh.refreshSelection(1000);
        expect("so it cannot take the selection", null, fresh.selected());

        expect("default name", "workspace abcd", SessionDirectory.defaultName("workspace", "abcd1234"));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static SessionDirectory.Session find(List<SessionDirectory.Session> sessions, String id) {
        for (SessionDirectory.Session session : sessions) {
            if (session.id.equals(id)) {
                return session;
            }
        }
        throw new IllegalStateException("no session " + id);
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
