package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class OfflineQueueCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;
    private static long nextPhraseId;

    public static void main(String[] args) {
        persistsInOrder();
        deliversOnceInOrder();
        routesToItsOwnTab();
        offlineNotesAreNeverSent();
        waitingTurnsQueueAgain();
        queuedTurnsSurviveTheCap();
        pageAndServiceAllowInputWithoutAnAi();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static SessionDirectory offlineTab() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("tab-a", "alpha", false, 0);
        directory.connectionOpened("tab-b", "beta", false, 0);
        directory.select("tab-a");
        directory.connectionClosed("tab-a", 1);
        directory.connectionClosed("tab-b", 1);
        return directory;
    }

    private static void persistsInOrder() {
        SessionDirectory directory = offlineTab();
        long now = 10 + LEASE;
        expect("the closed tab is offline", false, directory.green("tab-a", now));
        long first = directory.addQueued("tab-a", "first typed", true, 5, SessionDirectory.MAIN_CHAT, now);
        long second = directory.addQueued("tab-a", "said while offline", false, 6, SessionDirectory.MAIN_CHAT, now + 1);
        long reply = directory.addQueued("tab-a", "in the thread", true, 7, first, now + 2);
        expect("a queued turn shows in the chat at once", 3, find(directory.newestFirst(now), "tab-a").messages.size());
        expect("three wait", 3, directory.queuedCount("tab-a"));

        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        nextPhraseId = 1;
        reloaded.renumberQueued(() -> nextPhraseId++);
        List<SessionDirectory.Message> waiting = reloaded.queued("tab-a");
        expect("all three survive a restart", 3, waiting.size());
        expect("in the order queued", Arrays.asList(first, second, reply), ids(waiting));
        expect("texts kept", "first typed|said while offline|in the thread",
            waiting.get(0).text + "|" + waiting.get(1).text + "|" + waiting.get(2).text);
        expect("typed and spoken kept apart", "true false", waiting.get(0).typed + " " + waiting.get(1).typed);
        expect("the thread reply keeps its thread", first, waiting.get(2).threadOf);
        expect("new phrase ids in the same order after a restart", Arrays.asList(1L, 2L, 3L), phraseIds(waiting));
        expect("shown as queued after a restart", true, find(reloaded.newestFirst(now), "tab-a").messages.get(0).queued);
        expect("the offline target is kept", "tab-a", reloaded.offlineTarget());
        SessionDirectory twice = SessionDirectory.decode(reloaded.encode(), LEASE);
        expect("a second round trip keeps them", 3, twice.queuedCount("tab-a"));

        SessionDirectory old = new SessionDirectory(LEASE);
        old.connectionOpened("tab-c", "gamma", false, 0);
        old.addMessage("tab-c", SessionDirectory.FROM_USER, "never acknowledged", false, 40, false, 1);
        SessionDirectory restarted = SessionDirectory.decode(old.encode(), LEASE);
        expect("an old phrase id is forgotten, so a new acknowledgement cannot mark it", true,
            restarted.markDelivered("tab-c", 100).isEmpty() && !find(restarted.newestFirst(2), "tab-c").messages.get(0).delivered);
    }

    private static void deliversOnceInOrder() {
        SessionDirectory directory = offlineTab();
        long now = 10 + LEASE;
        directory.addQueued("tab-a", "one", true, 1, SessionDirectory.MAIN_CHAT, now);
        directory.addQueued("tab-a", "two", false, 2, SessionDirectory.MAIN_CHAT, now);
        QueuedDelivery delivery = new QueuedDelivery();

        List<SessionDirectory.Message> take = delivery.offer(directory.queued("tab-a"), true);
        List<QueuedDelivery.Step> steps = QueuedDelivery.takeOrder(take, Arrays.asList(3L, 4L));
        expect("a take hands queued turns one by one, then the unread phrases joined", 3, steps.size());
        expect("oldest first", "one", steps.get(0).queued.text);
        expect("then the second", "two", steps.get(1).queued.text);
        expect("the newer unread phrases come after, joined", Arrays.asList(0, 1), steps.get(2).unread);
        List<QueuedDelivery.Step> mixed = QueuedDelivery.takeOrder(take, Arrays.asList(0L, 5L));
        expect("an older unread phrase goes before the queued turns", Arrays.asList(0), mixed.get(0).unread);
        expect("and a newer one after them", Arrays.asList(1), mixed.get(3).unread);

        expect("a reading listen is not offered the same turn twice", 0, delivery.offer(directory.queued("tab-a"), false).size());
        expect("a new take gets everything not acknowledged again", 2, delivery.offer(directory.queued("tab-a"), true).size());

        List<Long> left = directory.markDelivered("tab-a", 1);
        delivery.forget(left);
        expect("the acknowledgement of the first takes only the first", 1, left.size());
        expect("the second still waits", Arrays.asList("two"), texts(directory.queued("tab-a")));
        expect("the delivered one is no longer marked queued", false, find(directory.newestFirst(now), "tab-a").messages.get(0).queued);
        expect("and is delivered", true, find(directory.newestFirst(now), "tab-a").messages.get(0).delivered);
        directory.markDelivered("tab-a", 2);
        expect("nothing is handed over again once acknowledged", 0, delivery.offer(directory.queued("tab-a"), true).size());
        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        expect("delivered turns stay delivered after a restart", 0, reloaded.queuedCount("tab-a"));

        SessionDirectory deleting = offlineTab();
        long gone = deleting.addQueued("tab-a", "take it back", true, 9, SessionDirectory.MAIN_CHAT, now);
        deleting.deleteByUser("tab-a", gone, now + 1);
        expect("a queued turn the user deletes is not delivered", 0, deleting.queuedCount("tab-a"));
    }

    private static void routesToItsOwnTab() {
        SessionDirectory directory = offlineTab();
        long now = 10 + LEASE;
        directory.addQueued("tab-a", "for alpha", true, 1, SessionDirectory.MAIN_CHAT, now);
        directory.addQueued("tab-b", "for beta", true, 2, SessionDirectory.MAIN_CHAT, now);
        expect("each tab has only its own", Arrays.asList("for alpha"), texts(directory.queued("tab-a")));
        expect("the other tab its own", Arrays.asList("for beta"), texts(directory.queued("tab-b")));
        expect("an acknowledgement from another tab delivers nothing here", true, directory.markDelivered("tab-b", 1).isEmpty());
        expect("alpha still waits", 1, directory.queuedCount("tab-a"));
        expect("an unknown tab cannot queue", 0L, directory.addQueued("tab-z", "lost", true, 3, SessionDirectory.MAIN_CHAT, now));

        directory.refreshSelection(now);
        expect("the selected tab went offline: the selection is cleared", null, directory.selected());
        expect("spoken and typed turns then go to the tab selected last", "tab-a", directory.turnTarget(now));
        directory.pickOffline("tab-b");
        expect("opening another offline tab aims them there", "tab-b", directory.turnTarget(now));
        directory.connectionOpened("tab-a", "alpha", false, now + 1);
        directory.select("tab-a");
        expect("a selected connected tab takes them", "tab-a", directory.turnTarget(now + 1));
        expect("the offline notes cannot be selected", false, directory.select(SessionDirectory.OFFLINE_NOTES));

        SessionDirectory none = new SessionDirectory(LEASE);
        expect("with no conversation at all the turns go to the offline notes", SessionDirectory.OFFLINE_NOTES, none.turnTarget(0));
        SessionDirectory deleted = offlineTab();
        deleted.deleteConversationByUser("tab-a", now);
        expect("a deleted pick falls back to the offline notes", SessionDirectory.OFFLINE_NOTES, deleted.turnTarget(now));
    }

    private static void offlineNotesAreNeverSent() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        expect("the offline notes cannot queue", 0L,
            directory.addQueued(SessionDirectory.OFFLINE_NOTES, "lost", true, 1, SessionDirectory.MAIN_CHAT, 0));
        long noteId = directory.addOfflineNote("note one", true, SessionDirectory.MAIN_CHAT, 0);
        directory.addOfflineNote("note reply", true, noteId, 1);
        SessionDirectory.Session notes = find(directory.newestFirst(2), SessionDirectory.OFFLINE_NOTES);
        expect("the offline notes are a conversation of their own", SessionDirectory.OFFLINE_NOTES_NAME, notes.name);
        expect("a note shows in the chat", 2, notes.messages.size());
        expect("never connected, not even right after it was made", false, directory.green(SessionDirectory.OFFLINE_NOTES, 2));
        expect("nothing waits there", 0, directory.queuedCount(SessionDirectory.OFFLINE_NOTES));
        expect("no queued marker", false, notes.messages.get(0).queued);
        expect("not delivered", false, notes.messages.get(0).delivered);
        expect("no phrase id, so no acknowledgement can mark it", -1L, notes.messages.get(0).phraseId);

        directory.connectionOpened("tab-a", "alpha", false, 10);
        directory.select("tab-a");
        expect("selecting a tab hands it nothing", 0, directory.queuedCount("tab-a"));
        expect("the notes stay where they are", 2, find(directory.newestFirst(11), SessionDirectory.OFFLINE_NOTES).messages.size());
        String withFakeMark = directory.encode().replace("\tnote one\t0\n", "\tnote one\t0\nQ\t1\n");
        expect("a stored queued mark on a note", true, withFakeMark.contains("Q\t1"));
        SessionDirectory reloaded = SessionDirectory.decode(withFakeMark, LEASE);
        expect("is ignored on load", 0, reloaded.queuedCount(SessionDirectory.OFFLINE_NOTES));
        String service = read("src/local/pcphone/VoiceService.java");
        expect("no rule moves notes to another conversation", false, service.contains("moveOfflineNotesTo"));
    }

    private static void waitingTurnsQueueAgain() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("tab-a", "alpha", false, 0);
        directory.addMessage("tab-a", SessionDirectory.FROM_USER, "handed over", true, 8, false, 1);
        expect("a turn handed over but not acknowledged queues again", true, directory.requeue("tab-a", 8));
        expect("under its phrase id", Arrays.asList(8L), phraseIds(directory.queued("tab-a")));
        directory.markDelivered("tab-a", 8);
        expect("an acknowledged turn is not queued again", false, directory.requeue("tab-a", 8));
        expect("a phrase of another tab is not queued here", false, directory.requeue("tab-b", 8));
    }

    private static void queuedTurnsSurviveTheCap() {
        SessionDirectory directory = offlineTab();
        long now = 10 + LEASE;
        directory.addQueued("tab-a", "oldest but waiting", true, 1, SessionDirectory.MAIN_CHAT, now);
        for (int i = 0; i < SessionDirectory.MAX_MESSAGES + 5; i++) {
            directory.addMessage("tab-a", SessionDirectory.FROM_CLAUDE, "filler " + i, false, -1, false, now + i);
        }
        expect("the cap never drops a queued turn", 1, directory.queuedCount("tab-a"));
        expect("the cap still holds", SessionDirectory.MAX_MESSAGES, find(directory.newestFirst(now), "tab-a").messages.size());
    }

    private static void pageAndServiceAllowInputWithoutAnAi() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("the input is enabled for any shown conversation", true, page.contains("canSend = session != null;"));
        expect("the input row shows for offline tabs too", true, page.contains("inputRowView.setVisibility(View.VISIBLE);"));
        expect("offline tabs are no longer read only", false, page.contains("This tab is offline. Read only."));
        expect("a turn goes to the conversation shown", true, page.contains(".putExtra(VoiceService.EXTRA_SESSION_ID, shownSession.id)"));
        expect("the queued marker under the bubble", true, page.contains("note += \"  \\uD83D\\uDD52 queued\";"));
        String service = read("src/local/pcphone/VoiceService.java");
        expect("typed turns come only from the conversation page, never over the socket", false, service.contains("startsWith(\"chat-send "));
        expect("a take hands over the queued turns", true, service.contains("queuedDelivery.offer(sessions.queued(sessionId), true)"));
        expect("speech goes to the turn target", true, service.contains("String target = sessions.turnTarget(System.currentTimeMillis());"));
        expect("a queued turn is saved at once", true, service.substring(service.indexOf("private void queueTurn("),
            service.indexOf("private void offerQueued(")).contains("saveSessionsNow();"));
        expect("an acknowledged queued turn is saved at once", true, service.substring(service.indexOf("private void acknowledgePhrasesUpTo("),
            service.indexOf("private void sendUnreadPhrasesTo(")).contains("saveSessionsNow();"));
    }

    private static List<Long> ids(List<SessionDirectory.Message> messages) {
        List<Long> ids = new ArrayList<>();
        for (SessionDirectory.Message message : messages) {
            ids.add(message.id);
        }
        return ids;
    }

    private static List<Long> phraseIds(List<SessionDirectory.Message> messages) {
        List<Long> ids = new ArrayList<>();
        for (SessionDirectory.Message message : messages) {
            ids.add(message.phraseId);
        }
        return ids;
    }

    private static List<String> texts(List<SessionDirectory.Message> messages) {
        List<String> texts = new ArrayList<>();
        for (SessionDirectory.Message message : messages) {
            texts.add(message.text);
        }
        return texts;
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
