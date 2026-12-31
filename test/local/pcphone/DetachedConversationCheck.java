package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

public final class DetachedConversationCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        startsWithASuggestedUniqueName();
        persistsAcrossARestart();
        neverQueuesOrDelivers();
        linkingTiesOnlyLaterMessages();
        linkIsRefusedWhenItCannotApply();
        renameAndDeleteWork();
        anAcceptedSuggestionGivesWayToTheTabTitle();
        menuHasTheButtonAtTheTop();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void startsWithASuggestedUniqueName() {
        expect("first suggestion", "Conversation 1", SessionDirectory.suggestedName(Arrays.asList("alpha")));
        expect("next free number", "Conversation 3",
            SessionDirectory.suggestedName(Arrays.asList("Conversation 1", "conversation 2")));
        expect("a free name stays", "Kitchen", SessionDirectory.uniqueName("Kitchen", Arrays.asList("alpha")));
        expect("a used name gets a number", "Kitchen 3",
            SessionDirectory.uniqueName("Kitchen", Arrays.asList("kitchen", "Kitchen 2")));
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("tab-a", "alpha", false, 0);
        expect("empty name takes the suggestion", "Conversation 1", directory.startDetached("detached-1", "  ", 1));
        expect("same name twice is numbered", "Conversation 1 2", directory.startDetached("detached-2", "Conversation 1", 2));
        expect("a tab's name is taken into account", "alpha 2", directory.startDetached("detached-3", "alpha", 3));
        expect("an id already in use is refused", null, directory.startDetached("detached-1", "again", 4));
        expect("an id without the prefix is refused", null, directory.startDetached("tab-x", "x", 4));
        expect("never green", false, directory.green("detached-1", 5));
        expect("cannot be selected as a tab", false, directory.select("detached-1"));
        expect("turns aim at the newest one", "detached-3", directory.offlineTarget());
        expect("listed even without messages", true, find(directory.newestFirst(5), "detached-2").messages.isEmpty());
    }

    private static void persistsAcrossARestart() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.startDetached("detached-p", "Kitchen ideas", 1);
        directory.addNote("detached-p", "buy basil", true, SessionDirectory.MAIN_CHAT, 2);
        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        SessionDirectory.Session session = find(reloaded.newestFirst(3), "detached-p");
        expect("name kept", "Kitchen ideas", session.name);
        expect("message kept", "buy basil", session.messages.get(0).text);
        expect("still marked never sent", true, session.messages.get(0).neverSent);
        expect("still detached", true, SessionDirectory.detached("detached-p"));
        expect("still the offline target", "detached-p", reloaded.offlineTarget());
    }

    private static void neverQueuesOrDelivers() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.startDetached("detached-q", "Notes", 1);
        expect("a note is added", true, directory.addNote("detached-q", "hello", false, SessionDirectory.MAIN_CHAT, 2) > 0);
        expect("the queue refuses it", 0L, directory.addQueued("detached-q", "x", true, 7, SessionDirectory.MAIN_CHAT, 3));
        expect("nothing waits", 0, directory.queuedCount("detached-q"));
        expect("no acknowledgement delivers it", true, directory.markDelivered("detached-q", Long.MAX_VALUE).isEmpty()
            && !find(directory.newestFirst(4), "detached-q").messages.get(0).delivered);
        expect("no phrase id", -1L, find(directory.newestFirst(4), "detached-q").messages.get(0).phraseId);
        expect("a note goes only to a detached conversation", 0L,
            new SessionDirectory(LEASE).addNote("tab-a", "x", true, SessionDirectory.MAIN_CHAT, 1));
        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        expect("nothing waits after a restart", 0, reloaded.queuedCount("detached-q"));
        String service = read("src/local/pcphone/VoiceService.java");
        String queueTurn = service.substring(service.indexOf("private void queueTurn("), service.indexOf("private void offerQueued("));
        expect("the service keeps a detached turn as a note", true,
            queueTurn.indexOf("SessionDirectory.detached(target)") < queueTurn.indexOf("addQueued("));
    }

    private static void linkingTiesOnlyLaterMessages() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.startDetached("detached-l", "Kitchen ideas", 1);
        directory.addNote("detached-l", "written before", true, SessionDirectory.MAIN_CHAT, 2);
        directory.connectionOpened("tab-a", "alpha", false, 3);
        directory.addMessage("tab-a", SessionDirectory.FROM_CLAUDE, "tab's own", false, -1, false, 4);
        expect("linked", SessionDirectory.LinkResult.LINKED, directory.linkByUser("detached-l", "tab-a", 5));
        expect("the detached entry is gone", false, directory.known("detached-l"));
        SessionDirectory.Session tab = find(directory.newestFirst(6), "tab-a");
        expect("history kept in time order", Arrays.asList("written before", "tab's own"),
            Arrays.asList(tab.messages.get(0).text, tab.messages.get(1).text));
        expect("earlier message shown as never sent", true, tab.messages.get(0).neverSent);
        expect("earlier message not queued", 0, directory.queuedCount("tab-a"));
        expect("an acknowledgement does not deliver it", true, directory.markDelivered("tab-a", Long.MAX_VALUE).isEmpty()
            && !find(directory.newestFirst(6), "tab-a").messages.get(0).delivered);
        expect("the tab takes the conversation's name", "Kitchen ideas", tab.name);
        expect("the tab is marked linked", true, tab.linked);
        expect("the offline target follows", "tab-a", directory.offlineTarget());
        directory.addMessage("tab-a", SessionDirectory.FROM_USER, "after the link", true, 9, false, 7);
        directory.markDelivered("tab-a", 9);
        expect("a later turn is delivered normally", true, find(directory.newestFirst(8), "tab-a").messages.get(2).delivered);
        expect("a later turn is not marked never sent", false, find(directory.newestFirst(8), "tab-a").messages.get(2).neverSent);
        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        SessionDirectory.Session again = find(reloaded.newestFirst(9), "tab-a");
        expect("linked survives a restart", true, again.linked);
        expect("never sent survives a restart", true, again.messages.get(0).neverSent);
        expect("the user's name survives a restart", "Kitchen ideas", again.name);

        SessionDirectory edits = new SessionDirectory(LEASE);
        edits.connectionOpened("tab-e", "edits", false, 1);
        long answer = edits.addMessage("tab-e", SessionDirectory.FROM_CLAUDE, "answer", false, -1, false, 2);
        edits.edit("tab-e", answer, "answer, edited", false, 6);
        edits.startDetached("detached-e", "notes", 3);
        edits.addNote("detached-e", "note at 4", true, SessionDirectory.MAIN_CHAT, 4);
        edits.linkByUser("detached-e", "tab-e", 7);
        SessionDirectory.Session merged = find(edits.newestFirst(8), "tab-e");
        expect("an edited message stays after the notes when linked", Arrays.asList("note at 4", "answer, edited"),
            Arrays.asList(merged.messages.get(0).text, merged.messages.get(1).text));
    }

    private static void linkIsRefusedWhenItCannotApply() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.startDetached("detached-r", "one", 1);
        directory.startDetached("detached-s", "two", 1);
        directory.connectionOpened("tab-a", "alpha", false, 0);
        directory.connectionOpened("tab-b", "beta", false, 0);
        directory.connectionClosed("tab-b", 1);
        expect("an offline tab is refused", SessionDirectory.LinkResult.TAB_OFFLINE, directory.linkByUser("detached-r", "tab-b", 2 + LEASE));
        expect("a tab cannot be linked as the source", SessionDirectory.LinkResult.NOT_DETACHED, directory.linkByUser("tab-a", "tab-b", 2));
        expect("two detached cannot link", SessionDirectory.LinkResult.NOT_DETACHED, directory.linkByUser("detached-r", "detached-s", 2));
        expect("unknown", SessionDirectory.LinkResult.NO_SUCH_CONVERSATION, directory.linkByUser("detached-x", "tab-a", 2));
        expect("first link", SessionDirectory.LinkResult.LINKED, directory.linkByUser("detached-r", "tab-a", 2));
        expect("a tab takes one link", SessionDirectory.LinkResult.TAB_ALREADY_LINKED, directory.linkByUser("detached-s", "tab-a", 3));
        expect("the refused one stays", true, directory.known("detached-s"));
        directory.connectionOpened("tab-c", "gamma", false, 3);
        directory.addOfflineNote("note", true, SessionDirectory.MAIN_CHAT, 3);
        expect("the offline notes cannot be linked", SessionDirectory.LinkResult.NOT_DETACHED,
            directory.linkByUser(SessionDirectory.OFFLINE_NOTES, "tab-c", 4));
    }

    private static void renameAndDeleteWork() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.startDetached("detached-d", "First", 1);
        expect("renamed", "Second", directory.renameByUser("detached-d", "Second"));
        expect("empty name gives back the first name", "First", directory.renameByUser("detached-d", ""));
        expect("deleted", SessionDirectory.ConversationDeleteResult.DELETED, directory.deleteConversationByUser("detached-d", 2));
        expect("gone", false, directory.known("detached-d"));
        expect("offline target falls back to the notes", SessionDirectory.OFFLINE_NOTES, directory.offlineTarget());
    }

    private static void anAcceptedSuggestionGivesWayToTheTabTitle() {
        SessionDirectory accepted = new SessionDirectory(LEASE);
        accepted.connectionOpened("tab-p", "PCPHONE", true, 1);
        expect("the suggestion is shown while detached", "Conversation 1",
            accepted.startDetached("detached-a", "Conversation 1", true, 2));
        expect("marked as a suggestion", true, find(accepted.newestFirst(3), "detached-a").suggestedName);
        SessionDirectory reloadedDetached = SessionDirectory.decode(accepted.encode(), LEASE);
        SessionDirectory.Session stillDetached = find(reloadedDetached.newestFirst(3), "detached-a");
        expect("a detached unlinked one still shows the suggestion after a restart", "Conversation 1", stillDetached.name);
        expect("the mark survives a restart", true, stillDetached.suggestedName);
        expect("linked", SessionDirectory.LinkResult.LINKED, reloadedDetached.linkByUser("detached-a", "tab-p", 4));
        SessionDirectory.Session tab = find(reloadedDetached.newestFirst(5), "tab-p");
        expect("an accepted suggestion gives way to the tab title", "PCPHONE", tab.name);
        expect("not counted as the user's name", false, tab.userNamed);
        expect("notifications use the tab title", "PCPHONE", reloadedDetached.nameOf("tab-p"));
        reloadedDetached.connectionOpened("tab-p", "PCPHONE 2", true, 6);
        expect("a later tab title still follows", "PCPHONE 2", reloadedDetached.nameOf("tab-p"));

        SessionDirectory emptied = new SessionDirectory(LEASE);
        emptied.connectionOpened("tab-q", "PCPHONE", true, 1);
        emptied.startDetached("detached-e", "", 2);
        emptied.linkByUser("detached-e", "tab-q", 3);
        expect("an empty name is a suggestion too", "PCPHONE", emptied.nameOf("tab-q"));

        SessionDirectory typed = new SessionDirectory(LEASE);
        typed.connectionOpened("tab-t", "PCPHONE", true, 1);
        typed.startDetached("detached-t", "Kitchen ideas", false, 2);
        typed.linkByUser("detached-t", "tab-t", 3);
        expect("a typed name is kept", "Kitchen ideas", typed.nameOf("tab-t"));
        typed.connectionOpened("tab-t", "PCPHONE 2", true, 4);
        expect("a typed name beats a later tab title", "Kitchen ideas", typed.nameOf("tab-t"));

        SessionDirectory renamed = new SessionDirectory(LEASE);
        renamed.connectionOpened("tab-r", "PCPHONE", true, 1);
        renamed.startDetached("detached-r", "Conversation 1", true, 2);
        expect("renamed", "Groceries", renamed.renameByUser("detached-r", "Groceries"));
        expect("renaming clears the mark", false, find(renamed.newestFirst(3), "detached-r").suggestedName);
        renamed.linkByUser("detached-r", "tab-r", 3);
        expect("a renamed one keeps its name after the link", "Groceries", renamed.nameOf("tab-r"));
        SessionDirectory renamedToSuggestion = new SessionDirectory(LEASE);
        renamedToSuggestion.connectionOpened("tab-s", "PCPHONE", true, 1);
        renamedToSuggestion.startDetached("detached-s", "Conversation 1", true, 2);
        renamedToSuggestion.renameByUser("detached-s", "Conversation 7");
        renamedToSuggestion.linkByUser("detached-s", "tab-s", 3);
        expect("a name the user renamed to is kept, whatever it looks like", "Conversation 7",
            renamedToSuggestion.nameOf("tab-s"));
        SessionDirectory linkedThenRenamed = SessionDirectory.decode(reloadedDetached.encode(), LEASE);
        linkedThenRenamed.renameByUser("tab-p", "Conversation 1");
        expect("a tab renamed by the user later keeps that name", "Conversation 1", linkedThenRenamed.nameOf("tab-p"));

        String oldFile = "S\ttab-o\tConversation 1\t5\nR\tPCPHONE\nL\t1\n"
            + "S\ttab-k\tKitchen ideas\t5\nR\tPCPHONE\nL\t1\n"
            + "S\ttab-u\tConversation 2\t5\nR\tbeta\n"
            + "S\tdetached-x\tConversation 3\t5\n";
        SessionDirectory old = SessionDirectory.decode(oldFile, LEASE);
        expect("an old file's linked Conversation 1 shows the tab title", "PCPHONE", old.nameOf("tab-o"));
        expect("and is no longer the user's name", false, find(old.newestFirst(6), "tab-o").userNamed);
        expect("an old file's typed name is kept", "Kitchen ideas", old.nameOf("tab-k"));
        expect("an old file's unlinked tab keeps its name", "Conversation 2", old.nameOf("tab-u"));
        expect("an old file's detached one keeps its name", "Conversation 3", old.nameOf("detached-x"));
        expect("the saved file stays readable by the same rule", "PCPHONE",
            SessionDirectory.decode(old.encode(), LEASE).nameOf("tab-o"));

        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the page reports an unchanged suggestion", true,
            page.contains(".putExtra(VoiceService.EXTRA_SUGGESTED, cleaned.isEmpty() || cleaned.equals(suggestion))"));
        expect("the service passes it on", true, read("src/local/pcphone/VoiceService.java")
            .contains("sessions.startDetached(sessionId, wanted, acceptedSuggestion, System.currentTimeMillis())"));
    }

    private static void menuHasTheButtonAtTheTop() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String menu = page.substring(page.indexOf("private View menu() {"), page.indexOf("private View newConversationButton() {"));
        expect("the button comes before the list", true,
            menu.indexOf("menu.addView(newConversationButton());") >= 0
                && menu.indexOf("menu.addView(newConversationButton());") < menu.indexOf("menu.addView(sessionsScroll"));
        String button = page.substring(page.indexOf("private View newConversationButton() {"), page.indexOf("private String suggestedConversationName() {"));
        expect("red pill", true, button.contains("pill.setColor(BUTTON_RED);"));
        expect("touch target at least 48dp", true, button.contains("ViewGroup.LayoutParams.MATCH_PARENT, dp(48)"));
        expect("labelled", true, button.contains("\"+  New conversation\""));
        expect("own Not linked section", true, page.contains("addMenuSection(\"Not linked\", notLinked);"));
        expect("No Claude status", true, page.contains("\"No Claude\""));
        expect("link entry in the long press menu", true, page.contains("\"Link to \" + tabs.get(i).name"));
        String service = read("src/local/pcphone/VoiceService.java");
        expect("pcphone sessions marks detached", true, service.contains(".put(\"detached\", SessionDirectory.detached(session.id))")
            && read("client/pcphone.js").contains("session.detached ? '  detached' : ''"));
    }

    private static SessionDirectory.Session find(List<SessionDirectory.Session> sessions, String id) {
        for (SessionDirectory.Session session : sessions) {
            if (session.id.equals(id)) {
                return session;
            }
        }
        throw new IllegalStateException("no session " + id);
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
