package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ConversationManageCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        renameWinsOverHello();
        hardDeleteRemovesEverything();
        connectedConversationIsKept();
        protocolCannotRenameOrDelete();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void renameWinsOverHello() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("t1", "PCPHONE", true, 0);
        expect("rename returns the new name", "Shopping", directory.renameByUser("t1", "  Shopping  "));
        expect("the menu shows the user's name", "Shopping", session(directory, "t1", 0).name);
        directory.connectionClosed("t1", 10);
        directory.connectionOpened("t1", "renamed by claude", true, 20);
        expect("a later hello name does not win", "Shopping", session(directory, "t1", 20).name);
        expect("the hello name is kept as the automatic name", "renamed by claude", session(directory, "t1", 20).automaticName);
        expect("a job still finds the tab by its automatic name", "t1", directory.greenIdNamed("renamed by claude", 30));
        expect("and by the user's name", "t1", directory.greenIdNamed("shopping", 30));
        SessionDirectory restarted = SessionDirectory.decode(directory.encode(), LEASE);
        expect("the user's name survives a restart", "Shopping", session(restarted, "t1", 30).name);
        expect("and still wins after it", true, session(restarted, "t1", 30).userNamed);
        restarted.connectionOpened("t1", "another title", true, 40);
        expect("a hello after the restart does not win", "Shopping", session(restarted, "t1", 40).name);
        expect("whitespace is folded", "a b", restarted.renameByUser("t1", " a \t\n b "));
        String longName = new String(new char[100]).replace('\0', 'x');
        expect("a long name is cut", SessionDirectory.MAX_NAME_LENGTH, restarted.renameByUser("t1", longName).length());
        expect("an empty name gives back the automatic name", "another title", restarted.renameByUser("t1", "   "));
        expect("which follows the tab again", false, session(restarted, "t1", 40).userNamed);
        restarted.connectionOpened("t1", "newest title", true, 50);
        expect("the tab's own name updates again", "newest title", session(restarted, "t1", 50).name);
        expect("an unknown conversation is not renamed", null, restarted.renameByUser("zz", "x"));
        SessionDirectory oldFile = SessionDirectory.decode("S\tt1\tPCPHONE\t0\n", LEASE);
        expect("a file from before renames loads as automatic", false, session(oldFile, "t1", 0).userNamed);
    }

    private static void hardDeleteRemovesEverything() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("gone", "OLD", true, 0);
        directory.connectionOpened("kept", "KEPT", true, 0);
        long parent = directory.addMessage("gone", SessionDirectory.FROM_CLAUDE, "secret one", false, -1, true, 1);
        directory.addMessage("gone", SessionDirectory.FROM_USER, "secret reply", true, 3, true, false, parent, 2);
        directory.edit("gone", parent, "secret edited", false, 3);
        directory.addMessage("kept", SessionDirectory.FROM_USER, "stays", true, 4, true, 4);
        directory.select("gone");
        directory.renameByUser("gone", "Named");
        directory.connectionClosed("gone", 5);
        directory.connectionClosed("kept", 5);
        long later = 5 + LEASE;
        expect("an offline conversation is deleted", SessionDirectory.ConversationDeleteResult.DELETED,
            directory.deleteConversationByUser("gone", later));
        expect("its entry is gone", false, directory.known("gone"));
        expect("the selection is cleared", null, directory.selected());
        String saved = directory.encode();
        expect("nothing of it is left in storage", false, saved.contains("secret") || saved.contains("gone") || saved.contains("Named"));
        expect("the other conversation stays", true, saved.contains("stays"));
        expect("deleting it again finds nothing", SessionDirectory.ConversationDeleteResult.NO_SUCH_CONVERSATION,
            directory.deleteConversationByUser("gone", later));
        expect("a message for it has nowhere to go", 0L,
            directory.addMessage("gone", SessionDirectory.FROM_CLAUDE, "late", false, -1, true, later));
        directory.connectionOpened("gone", "OLD", true, later + 1);
        expect("the same tab coming back starts empty", 0, session(directory, "gone", later + 1).messages.size());
        expect("under its automatic name", "OLD", session(directory, "gone", later + 1).name);
    }

    private static void connectedConversationIsKept() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("live", "LIVE", true, 0);
        directory.addMessage("live", SessionDirectory.FROM_USER, "hi", true, 1, true, 1);
        expect("a connected conversation is refused", SessionDirectory.ConversationDeleteResult.CONNECTED,
            directory.deleteConversationByUser("live", 2));
        expect("and keeps its messages", 1, session(directory, "live", 2).messages.size());
        directory.connectionClosed("live", 3);
        expect("within the lease it still counts as connected", SessionDirectory.ConversationDeleteResult.CONNECTED,
            directory.deleteConversationByUser("live", 3 + LEASE - 1));
        expect("once grey it can be deleted", SessionDirectory.ConversationDeleteResult.DELETED,
            directory.deleteConversationByUser("live", 3 + LEASE));
        expect("a connected conversation can be renamed", "Mine", renamed(directory));
    }

    private static String renamed(SessionDirectory directory) {
        directory.connectionOpened("other", "OTHER", true, 0);
        return directory.renameByUser("other", "Mine");
    }

    private static void protocolCannotRenameOrDelete() {
        String service = source("src/local/pcphone/VoiceService.java");
        String client = source("client/pcphone.js");
        int start = service.indexOf("public int onStartCommand(");
        int handle = service.indexOf("private void handleCommand(");
        expect("the service renames in one place", 1, count(service, "sessions.renameByUser("));
        expect("the service deletes conversations in one place", 1, count(service, "sessions.deleteConversationByUser("));
        expect("rename is reached once, from the user-only intent", 2, count(service, "renameForUser("));
        expect("delete is reached once, from the user-only intent", 2, count(service, "deleteConversationForUser("));
        int renameCall = service.indexOf("renameForUser(intent.");
        int deleteCall = service.indexOf("deleteConversationForUser(intent.");
        expect("the rename call sits in onStartCommand behind its action", true, renameCall > start && start > 0
            && service.lastIndexOf("ACTION_RENAME_CONVERSATION.equals(action)", renameCall) > start && renameCall < handle);
        expect("the delete call sits in onStartCommand behind its action", true, deleteCall > start
            && service.lastIndexOf("ACTION_DELETE_CONVERSATION.equals(action)", deleteCall) > start && deleteCall < handle);
        expect("no socket command renames or deletes a conversation", 0,
            count(service, "\"rename") + count(service, "\"delete-session") + count(service, "\"session-delete"));
        Matcher commands = Pattern.compile("command === '([a-z-]+)'").matcher(client);
        int managing = 0;
        while (commands.find()) {
            if (commands.group(1).contains("rename") || commands.group(1).contains("delete")) {
                managing++;
            }
        }
        expect("the client has no rename or delete command", 0, managing);
        expect("the service is not exported", true, source("AndroidManifest.xml").matches("(?s).*android:name=\"\\.VoiceService\"\\s+android:exported=\"false\".*"));
    }

    private static SessionDirectory.Session session(SessionDirectory directory, String id, long now) {
        List<SessionDirectory.Session> sessions = directory.newestFirst(now);
        for (SessionDirectory.Session session : sessions) {
            if (session.id.equals(id)) {
                return session;
            }
        }
        throw new IllegalStateException("no session " + id);
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static String source(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            failures++;
            System.out.println("FAILED cannot read " + path + " (run from the repository root): " + e.getMessage());
            return "";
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
