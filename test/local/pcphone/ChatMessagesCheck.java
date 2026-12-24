package local.pcphone;

import java.util.List;

public final class ChatMessagesCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        idsAndEdits();
        editPermissions();
        savingAndOldData();
        threads();
        capKeepsThreadsWhole();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void idsAndEdits() {
        SessionDirectory directory = twoSessions();
        long first = directory.addMessage("a", SessionDirectory.FROM_USER, "question", true, 1, false, 1000);
        long second = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "answer v1", false, -1, true, true, 2000);
        long third = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "later", false, -1, true, 3000);
        expect("ids are given", true, first > 0 && second > first && third > second);
        expect("no conversation, no id", 0L, directory.addMessage("nobody", SessionDirectory.FROM_CLAUDE, "x", false, -1, true, 3000));
        expect("an edit is accepted", SessionDirectory.EditResult.EDITED, directory.edit("a", second, "answer v2", false, 4000));
        expect("a second edit is accepted", SessionDirectory.EditResult.EDITED, directory.edit("a", second, "answer v3", true, 5000));
        expect("the same text again changes nothing", SessionDirectory.EditResult.UNCHANGED, directory.edit("a", second, "answer v3", true, 6000));
        List<SessionDirectory.Message> messages = session(directory, "a").messages;
        SessionDirectory.Message edited = messages.get(1);
        expect("the edit keeps its place", second, edited.id);
        expect("the edit keeps the first time", 2000L, edited.atMs);
        expect("the new text is shown", "answer v3", edited.text);
        expect("the markdown flag follows the edit", true, edited.markdown);
        expect("the edit time is kept", 5000L, edited.editedAtMs);
        expect("two earlier versions", 2, edited.earlier.size());
        expect("the oldest version first", "answer v1", edited.earlier.get(0).text);
        expect("the oldest version has the first time", 2000L, edited.earlier.get(0).atMs);
        expect("the oldest version was rich", true, edited.earlier.get(0).markdown);
        expect("the second version", "answer v2", edited.earlier.get(1).text);
        expect("the second version has the first edit time", 4000L, edited.earlier.get(1).atMs);
        expect("the second version was plain", false, edited.earlier.get(1).markdown);
        expect("an unedited message has no mark", false, messages.get(2).edited());
        for (int i = 0; i < SessionDirectory.MAX_EARLIER_VERSIONS + 5; i++) {
            directory.edit("a", third, "later " + i, false, 10000 + i);
        }
        expect("earlier versions are capped", SessionDirectory.MAX_EARLIER_VERSIONS, session(directory, "a").messages.get(2).earlier.size());
    }

    private static void editPermissions() {
        SessionDirectory directory = twoSessions();
        long user = directory.addMessage("a", SessionDirectory.FROM_USER, "mine", true, 1, false, 1000);
        long claude = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "yours", false, -1, true, 2000);
        expect("a user message cannot be edited", SessionDirectory.EditResult.NOT_CLAUDES, directory.edit("a", user, "changed", false, 3000));
        expect("another conversation cannot edit it", SessionDirectory.EditResult.OTHER_CONVERSATION, directory.edit("b", claude, "changed", false, 3000));
        expect("an unknown id", SessionDirectory.EditResult.NO_SUCH_MESSAGE, directory.edit("a", 999, "changed", false, 3000));
        expect("a command outside a conversation", SessionDirectory.EditResult.NO_CONVERSATION, directory.edit(null, claude, "changed", false, 3000));
        expect("the refused edits changed nothing", "yours", session(directory, "a").messages.get(1).text);
    }

    private static void savingAndOldData() {
        SessionDirectory directory = twoSessions();
        long parent = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "table", false, -1, true, true, 1000);
        directory.edit("a", parent, "table\twith\nmore", true, 2000);
        long reply = directory.addMessage("a", SessionDirectory.FROM_USER, "why?", true, 3, false, false, parent, 3000);
        SessionDirectory copy = SessionDirectory.decode(directory.encode(), LEASE);
        List<SessionDirectory.Message> restored = session(copy, "a").messages;
        expect("the id survives saving", parent, restored.get(0).id);
        expect("the edited text survives saving", "table\twith\nmore", restored.get(0).text);
        expect("the edit time survives saving", 2000L, restored.get(0).editedAtMs);
        expect("the earlier version survives saving", "table", restored.get(0).earlier.get(0).text);
        expect("the earlier version's flag survives saving", true, restored.get(0).earlier.get(0).markdown);
        expect("the thread link survives saving", parent, restored.get(1).threadOf);
        expect("the reply id survives saving", reply, restored.get(1).id);
        long next = copy.addMessage("a", SessionDirectory.FROM_CLAUDE, "new", false, -1, true, 4000);
        expect("new ids continue after the saved ones", true, next > reply);

        String oldFile = "SEL\ta\nS\ta\tolder\t0\nM\t10\tuser\t1\t1\t0\t4\tfirst\nM\t20\tclaude\t0\t1\t1\t-1\tsecond\t1\n"
            + "S\tb\tother\t0\nM\t30\tclaude\t0\t1\t1\t-1\tthird\n";
        SessionDirectory old = SessionDirectory.decode(oldFile, LEASE);
        List<SessionDirectory.Message> a = session(old, "a").messages;
        List<SessionDirectory.Message> b = session(old, "b").messages;
        expect("old messages all load", 3, a.size() + b.size());
        expect("old messages get ids", true, a.get(0).id > 0 && a.get(1).id > 0 && b.get(0).id > 0);
        expect("old messages get different ids", 3, new java.util.HashSet<>(java.util.Arrays.asList(a.get(0).id, a.get(1).id, b.get(0).id)).size());
        expect("old messages are in the main chat", false, a.get(0).inThread() || a.get(1).inThread());
        expect("old messages are not edited", false, a.get(1).edited());
        expect("an old message of Claude can be edited", SessionDirectory.EditResult.EDITED, old.edit("a", a.get(1).id, "changed", false, 50));
        long fresh = old.addMessage("a", SessionDirectory.FROM_CLAUDE, "new", false, -1, true, 60);
        expect("new ids follow the assigned ones", true, fresh > Math.max(a.get(0).id, Math.max(a.get(1).id, b.get(0).id)));

        SessionDirectory stray = SessionDirectory.decode("S\ta\tx\t0\nX\t5\t0\t0\nM\tbad\tclaude\t0\t1\t1\t-1\tlost\nX\t7\t0\t0\n"
            + "M\t1\tclaude\t0\t1\t1\t-1\tkept\nX\t9\t0\t0\nV\t0\t0\told\n", LEASE);
        List<SessionDirectory.Message> strayMessages = session(stray, "a").messages;
        expect("extra lines without their message are skipped", 1, strayMessages.size());
        expect("the valid message keeps its id", 9L, strayMessages.get(0).id);
        expect("the valid message keeps its version", 1, strayMessages.get(0).earlier.size());
    }

    private static void threads() {
        SessionDirectory directory = twoSessions();
        long parent = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "ranking", false, -1, true, 1000);
        long other = directory.addMessage("b", SessionDirectory.FROM_CLAUDE, "elsewhere", false, -1, true, 1000);
        expect("a main message takes a thread", null, directory.threadProblem("a", parent));
        long question = directory.addMessage("a", SessionDirectory.FROM_USER, "is it right?", true, 5, false, false, parent, 2000);
        long answer = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "yes", false, -1, true, false, parent, 3000);
        expect("a thread reply is stored", true, question > 0 && answer > 0);
        expect("the reply points at its parent", parent, session(directory, "a").messages.get(1).threadOf);
        expect("a thread inside a thread is refused", true, directory.threadProblem("a", question) != null);
        expect("so no reply is stored there", 0L, directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "deep", false, -1, true, false, question, 4000));
        expect("a parent from another conversation is refused", true, directory.threadProblem("a", other) != null);
        expect("so no reply goes there", 0L, directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "cross", false, -1, true, false, other, 4000));
        expect("an unknown parent is refused", true, directory.threadProblem("a", 999) != null);
        expect("a thread reply of Claude can be edited", SessionDirectory.EditResult.EDITED, directory.edit("a", answer, "yes, checked", false, 5000));
        expect("three messages in the conversation", 3, session(directory, "a").messages.size());
    }

    private static void capKeepsThreadsWhole() {
        SessionDirectory directory = twoSessions();
        long parent = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "old parent", false, -1, true, 0);
        for (int i = 0; i < SessionDirectory.MAX_MESSAGES - 1; i++) {
            directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "line " + i, false, -1, true, 10 + i);
        }
        long reply = directory.addMessage("a", SessionDirectory.FROM_USER, "late reply", true, 1, false, false, parent, 1000);
        List<SessionDirectory.Message> messages = session(directory, "a").messages;
        expect("still capped", SessionDirectory.MAX_MESSAGES, messages.size());
        expect("a parent with a newer reply stays", parent, messages.get(0).id);
        expect("the oldest message without replies went instead", "line 1", messages.get(1).text);
        expect("the reply is kept", reply, messages.get(messages.size() - 1).id);

        for (int i = 0; i < SessionDirectory.MAX_MESSAGES; i++) {
            directory.addMessage("a", SessionDirectory.FROM_USER, "more " + i, true, 100 + i, false, false, parent, 2000 + i);
        }
        messages = session(directory, "a").messages;
        expect("capped with a long thread", SessionDirectory.MAX_MESSAGES, messages.size());
        expect("the parent of a live thread stays", parent, messages.get(0).id);
        expect("its oldest replies went after the older plain messages", "more 1", messages.get(1).text);
        expect("no reply without its parent", 0, orphans(messages));

        SessionDirectory quiet = twoSessions();
        long oldThread = quiet.addMessage("a", SessionDirectory.FROM_CLAUDE, "parent", false, -1, true, 0);
        quiet.addMessage("a", SessionDirectory.FROM_USER, "only reply", true, 1, false, false, oldThread, 1);
        for (int i = 0; i < SessionDirectory.MAX_MESSAGES * 2; i++) {
            quiet.addMessage("a", SessionDirectory.FROM_CLAUDE, "line " + i, false, -1, true, 10 + i);
        }
        List<SessionDirectory.Message> later = session(quiet, "a").messages;
        expect("an old thread goes by age, reply first, then its parent", "line 200", later.get(0).text);
        expect("capped", SessionDirectory.MAX_MESSAGES, later.size());
        expect("no orphans after many messages", 0, orphans(later));
    }

    private static int orphans(List<SessionDirectory.Message> messages) {
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (SessionDirectory.Message message : messages) {
            ids.add(message.id);
        }
        int count = 0;
        for (SessionDirectory.Message message : messages) {
            if (message.inThread() && !ids.contains(message.threadOf)) {
                count++;
            }
        }
        return count;
    }

    private static SessionDirectory twoSessions() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("a", "first", true, 0);
        directory.connectionOpened("b", "second", true, 0);
        return directory;
    }

    private static SessionDirectory.Session session(SessionDirectory directory, String id) {
        for (SessionDirectory.Session session : directory.newestFirst(0)) {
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
