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
        expect("the selection is cleared, not moved", null, directory.selected());
        expect("no automatic pick of another tab", null, directory.refreshSelection(3000 + LEASE + 5000));
        expect("still nothing selected", null, directory.selected());
        expect("with nothing selected the selection does not block say (the microphone is off)", true, directory.maySpeak("bbbb2222"));
        expect("the user picks the other tab", true, directory.select("bbbb2222"));
        expect("picked tab is reachable", true, directory.selectedReachable(3000 + LEASE + 5000));

        directory.connectionClosed("bbbb2222", 4000);
        long allGrey = 4000 + 3 * LEASE;
        expect("no session green", false, directory.anyGreen(allGrey));
        expect("the picked tab going grey is reported", "bbbb2222", directory.refreshSelection(allGrey));
        expect("and cleared", null, directory.selected());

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
        SessionDirectory work = new SessionDirectory(LEASE);
        work.connectionOpened("busy1", "busy one", true, 1000);
        expect("not busy at first", false, work.busy("busy1", 1000));
        work.addMessage("busy1", SessionDirectory.FROM_USER, "question", true, 1, false, 1000);
        expect("a message alone does not make it busy", false, work.busy("busy1", 1500));
        work.markBusy("busy1", 2000);
        expect("busy after the AI's received", true, work.busy("busy1", 2000));
        expect("still busy after 4 minutes", true, work.busy("busy1", 2000 + 4 * 60 * 1000));
        expect("no longer busy after the limit", false, work.busy("busy1", 2000 + SessionDirectory.BUSY_LIMIT_MS));
        expect("the copy says busy", true, work.newestFirst(3000).get(0).busy);
        work.markBusy("busy1", 3000);
        work.clearBusy("busy1");
        expect("idle stops the dots without a reply", false, work.busy("busy1", 3500));
        work.markBusy("busy1", 3600);
        work.addMessage("busy1", SessionDirectory.FROM_CLAUDE, "answer", false, -1, false, 4000);
        expect("not busy after the reply", false, work.busy("busy1", 4000));
        work.markBusy("busy1", 5000);
        work.connectionClosed("busy1", 5000);
        expect("not busy once offline", false, work.busy("busy1", 5000 + LEASE + 1));
        work.markBusy("nobody", 5000);
        expect("an unknown session is never busy", false, work.busy("nobody", 5000));
        work.connectionOpened("busy2", "busy two", true, 10000);
        long parent = work.addMessage("busy2", SessionDirectory.FROM_CLAUDE, "first", false, -1, false, 10000);
        work.addMessage("busy2", SessionDirectory.FROM_USER, "in the thread", true, 2, false, false, parent, 10100);
        work.markBusy("busy2", 10200);
        expect("busy in the thread", true, work.busyIn("busy2", parent, 10200));
        expect("no dots in the main chat for a thread turn", false, work.busyIn("busy2", SessionDirectory.MAIN_CHAT, 10200));
        expect("the copy names the thread", parent, work.newestFirst(10300).get(0).busyThreadOf);
        work.addMessage("busy2", SessionDirectory.FROM_CLAUDE, "thread answer", false, -1, false, false, parent, 10400);
        expect("a thread answer stops the thread dots", false, work.busyIn("busy2", parent, 10400));
        work.markBusy("busy2", 10500);
        work.addMessage("busy2", SessionDirectory.FROM_CLAUDE, "main answer", false, -1, false, 10600);
        expect("an answer in the main chat also stops them", false, work.busyIn("busy2", parent, 10600));
        work.markBusy("busy2", 10700);
        work.clearBusy("busy2");
        expect("idle stops the thread dots", false, work.busyIn("busy2", parent, 10800));
        work.markBusy("busy2", 11000);
        expect("thread dots stop after the limit", false, work.busyIn("busy2", parent, 11000 + SessionDirectory.BUSY_LIMIT_MS));
        work.addMessage("busy2", SessionDirectory.FROM_USER, "back in main", true, 3, false, 12000);
        work.markBusy("busy2", 12100);
        expect("a main chat turn puts the dots back in the main chat", true, work.busyIn("busy2", SessionDirectory.MAIN_CHAT, 12100));
        expect("and not in the thread", false, work.busyIn("busy2", parent, 12100));
        SessionDirectory rich = new SessionDirectory(LEASE);
        rich.connectionOpened("r1", "rich", true, 0);
        rich.addMessage("r1", SessionDirectory.FROM_CLAUDE, "# Head\n| a |\n|---|\n| b |", false, -1, false, true, 0);
        rich.addMessage("r1", SessionDirectory.FROM_CLAUDE, "plain", false, -1, false, 0);
        SessionDirectory reloaded = SessionDirectory.decode(rich.encode(), LEASE);
        java.util.List<SessionDirectory.Session> richCopies = reloaded.newestFirst(0);
        expect("rich flag survives a restart", true, richCopies.get(0).messages.get(0).markdown);
        expect("rich text with newlines survives", true, richCopies.get(0).messages.get(0).text.equals("# Head\n| a |\n|---|\n| b |"));
        expect("plain message stays plain", true, !richCopies.get(0).messages.get(1).markdown);
        SessionDirectory old = SessionDirectory.decode("S\tr1\trich\t0\nM\t0\tclaude\t0\t1\t0\t-1\told text\n", LEASE);
        expect("an old saved message loads as plain", true, !old.newestFirst(0).get(0).messages.get(0).markdown);
        SessionDirectory named = new SessionDirectory(LEASE);
        named.connectionOpened("old1", "IBX", true, 0);
        named.connectionClosed("old1", 0);
        named.connectionOpened("new1", "IBX", true, 10);
        named.connectionOpened("pc1", "PCPHONE", true, 20);
        expect("a job finds the connected tab by name, selected or not", "pc1", named.greenIdNamed("PCPHONE", 30));
        expect("of two tabs with the name the newest connected one", "new1", named.greenIdNamed("IBX", 30));
        expect("a name nobody has", null, named.greenIdNamed("NOPE", 30));
        named.connectionClosed("pc1", 40);
        expect("an offline tab gets no job", null, named.greenIdNamed("PCPHONE", 40 + LEASE));

        SessionDirectory figures = new SessionDirectory(LEASE);
        expect("no session at all: nobody gets it", null, figures.figurePromptTarget("abc", 10));
        figures.connectionOpened("pc2", "PCPHONE-2", true, 10);
        expect("nothing selected, one connected: that one", "pc2", figures.figurePromptTarget("abc", 10));
        figures.connectionOpened("pc3", "PCPHONE-3", true, 11);
        expect("nothing selected, two connected: nobody", null, figures.figurePromptTarget("abc", 11));
        figures.select("pc3");
        expect("a figure no chat shows: the selected one", "pc3", figures.figurePromptTarget("abc", 11));
        figures.addMessage("pc2", SessionDirectory.FROM_CLAUDE, "![Figure](chat-model:abc)", false, -1, false, true, SessionDirectory.MAIN_CHAT, 12);
        expect("the session that showed it, not the selected one", "pc2", figures.figurePromptTarget("abc", 12));
        figures.addMessage("pc3", SessionDirectory.FROM_USER, "chat-model:abc", true, -1, true, false, SessionDirectory.MAIN_CHAT, 13);
        expect("a message of the user does not count", "pc2", figures.figurePromptTarget("abc", 13));
        figures.connectionClosed("pc2", 14);
        expect("offline, it still is that session's (queued)", "pc2", figures.figurePromptTarget("abc", 14 + LEASE));
        figures.addMessage("pc3", SessionDirectory.FROM_CLAUDE, "![Figure](chat-model:abc)", false, -1, false, true, SessionDirectory.MAIN_CHAT, 15);
        expect("shown by two: the newest", "pc3", figures.figurePromptTarget("abc", 15));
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
