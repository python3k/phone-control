package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

final class SessionDirectory {

    static final String UNNAMED = "unnamed";
    static final int MAX_CONVERSATIONS = 30;
    static final int MAX_MESSAGES = 200;
    static final String FROM_USER = "user";
    static final String FROM_CLAUDE = "claude";

    static final int MAX_EARLIER_VERSIONS = 20;
    static final long MAIN_CHAT = 0;
    // Where typed and spoken turns land while no conversation is selected and none was picked before. It belongs to no
    // tab: what lands there is shown but never sent to any AI.
    static final String OFFLINE_NOTES = "offline-notes";
    static final String OFFLINE_NOTES_NAME = "Offline notes";
    // A conversation the user starts from the menu, tied to no tab until linked: nothing written there is ever sent.
    static final String DETACHED_PREFIX = "detached-";
    static final String SUGGESTED_NAME = "Conversation";

    enum LinkResult { LINKED, NO_SUCH_CONVERSATION, NOT_DETACHED, TAB_OFFLINE, TAB_ALREADY_LINKED }

    enum EditResult { EDITED, UNCHANGED, NO_CONVERSATION, NO_SUCH_MESSAGE, OTHER_CONVERSATION, NOT_CLAUDES, DELETED }

    enum DeleteResult { DELETED, ALREADY_DELETED, NO_SUCH_MESSAGE }

    enum ConversationDeleteResult { DELETED, CONNECTED, NO_SUCH_CONVERSATION }

    static final int MAX_NAME_LENGTH = 60;

    static final class Version {
        final long atMs;
        final String text;
        final boolean markdown;

        Version(long atMs, String text, boolean markdown) {
            this.atMs = atMs;
            this.text = text;
            this.markdown = markdown;
        }
    }

    static final class Message {
        final long id;
        final long atMs;
        final String from;
        final boolean typed;
        long phraseId;
        final long threadOf;
        String text;
        boolean markdown;
        boolean delivered;
        boolean spoken;
        // Kept on disk and handed to its own tab when that tab listens again, until the tab acknowledges it.
        boolean queued;
        boolean neverSent;
        long editedAtMs;
        long deletedAtMs;
        final List<Version> earlier = new ArrayList<>();

        Message(long id, long atMs, String from, String text, boolean typed, long phraseId, boolean delivered, boolean spoken,
                boolean markdown, long threadOf) {
            this.id = id;
            this.atMs = atMs;
            this.from = from;
            this.text = text;
            this.typed = typed;
            this.phraseId = phraseId;
            this.delivered = delivered;
            this.spoken = spoken;
            this.markdown = markdown;
            this.threadOf = threadOf;
        }

        Message withIdentity(long newId, long newThreadOf) {
            Message moved = new Message(newId, atMs, from, text, typed, phraseId, delivered, spoken, markdown, newThreadOf);
            moved.editedAtMs = editedAtMs;
            moved.deletedAtMs = deletedAtMs;
            moved.queued = queued;
            moved.neverSent = neverSent;
            moved.earlier.addAll(earlier);
            return moved;
        }

        Message copy() {
            return withIdentity(id, threadOf);
        }

        boolean edited() {
            return editedAtMs > 0;
        }

        // An edit makes a message the newest of its conversation, so it is placed by its last change.
        long lastChangedMs() {
            return edited() ? editedAtMs : atMs;
        }

        boolean deleted() {
            return deletedAtMs > 0;
        }

        boolean inThread() {
            return threadOf != MAIN_CHAT;
        }
    }

    static final class Session {
        final String id;
        String name;
        String automaticName;
        boolean userNamed;
        // A detached conversation still under the menu's suggested name ("Conversation N"), accepted unchanged: the user
        // never chose it, so a tab it is linked to keeps its own title.
        boolean suggestedName;
        long lastSeenMs;
        int openConnections;
        boolean green;
        boolean selected;
        boolean linked;
        long busySinceMs;
        boolean busy;
        // The thread (its first message's id) the request being worked on was typed in, or MAIN_CHAT: the dots go there.
        long busyThreadOf = MAIN_CHAT;
        final List<Message> messages = new ArrayList<>();

        Session(String id, String name, long lastSeenMs) {
            this.id = id;
            this.name = name;
            this.automaticName = name;
            this.lastSeenMs = lastSeenMs;
        }
    }

    static final long BUSY_LIMIT_MS = 5 * 60 * 1000;

    private final long leaseMs;
    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private String selectedId;
    private String offlinePick;
    private String greyReported;
    private boolean userMustPick;
    private long nextMessageId = 1;

    SessionDirectory(long leaseMs) {
        this.leaseMs = leaseMs;
    }

    static String defaultName(String folder, String id) {
        String shortId = id.length() > 4 ? id.substring(0, 4) : id;
        return (folder == null || folder.isEmpty() ? "session" : folder) + " " + shortId;
    }

    void connectionOpened(String id, String name, boolean explicitName, long now) {
        Session session = sessionFor(id, name, now);
        if (explicitName) {
            session.automaticName = name;
            if (!session.userNamed) {
                session.name = name;
            }
        }
        session.openConnections++;
        session.lastSeenMs = now;
        if (id.equals(greyReported)) {
            greyReported = null;
        }
    }

    void connectionClosed(String id, long now) {
        Session session = sessions.get(id);
        if (session == null) {
            return;
        }
        session.openConnections = Math.max(0, session.openConnections - 1);
        session.lastSeenMs = now;
    }

    void seen(String id, long now) {
        Session session = sessions.get(id);
        if (session != null) {
            session.lastSeenMs = now;
        }
    }

    boolean green(String id, long now) {
        Session session = sessions.get(id);
        return session != null && !detached(id) && (session.openConnections > 0 || now - session.lastSeenMs < leaseMs);
    }

    static boolean detached(String id) {
        return id != null && (OFFLINE_NOTES.equals(id) || id.startsWith(DETACHED_PREFIX));
    }

    // Only the menu's New conversation calls this (never the local protocol). The page picks the id so it can show the
    // conversation at once; a name already in use gets a number. Returns the name given, null when the id is refused.
    String startDetached(String id, String wanted, long now) {
        return startDetached(id, wanted, false, now);
    }

    // acceptedSuggestion: the page's prefilled suggestion was started unchanged. Such a name (or an empty one, which
    // takes the suggestion) is remembered as not given by the user.
    String startDetached(String id, String wanted, boolean acceptedSuggestion, long now) {
        if (id == null || !id.startsWith(DETACHED_PREFIX) || sessions.containsKey(id)) {
            return null;
        }
        String name = cleanName(wanted);
        boolean suggested = acceptedSuggestion || name.isEmpty();
        name = uniqueName(name.isEmpty() ? suggestedName(names()) : name, names());
        sessionFor(id, name, now).suggestedName = suggested;
        offlinePick = id;
        return name;
    }

    // Conversations saved before the suggestion was remembered: a linked tab under exactly "Conversation N" got that
    // name from an accepted suggestion.
    static boolean looksSuggested(String name) {
        return name != null && name.matches(SUGGESTED_NAME + " \\d+");
    }

    private List<String> names() {
        List<String> names = new ArrayList<>();
        for (Session session : sessions.values()) {
            names.add(session.name);
        }
        return names;
    }

    static String suggestedName(List<String> namesInUse) {
        int number = 1;
        while (containsIgnoringCase(namesInUse, SUGGESTED_NAME + " " + number)) {
            number++;
        }
        return SUGGESTED_NAME + " " + number;
    }

    static String uniqueName(String wanted, List<String> namesInUse) {
        if (!containsIgnoringCase(namesInUse, wanted)) {
            return wanted;
        }
        int number = 2;
        while (containsIgnoringCase(namesInUse, wanted + " " + number)) {
            number++;
        }
        return wanted + " " + number;
    }

    private static boolean containsIgnoringCase(List<String> names, String name) {
        for (String each : names) {
            if (each.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    // Only the menu's Link calls this (never the local protocol). The detached conversation's messages move into the
    // connected tab's conversation as history, marked never sent: no phrase id and no queue, so no acknowledgement can
    // deliver them. Only what is written after the link reaches the tab. A tab takes one link.
    LinkResult linkByUser(String detachedId, String tabId, long now) {
        Session from = detachedId == null ? null : sessions.get(detachedId);
        Session to = tabId == null ? null : sessions.get(tabId);
        if (from == null || to == null) {
            return LinkResult.NO_SUCH_CONVERSATION;
        }
        if (!detachedId.startsWith(DETACHED_PREFIX) || detached(tabId)) {
            return LinkResult.NOT_DETACHED;
        }
        if (!green(tabId, now)) {
            return LinkResult.TAB_OFFLINE;
        }
        if (to.linked) {
            return LinkResult.TAB_ALREADY_LINKED;
        }
        List<Message> merged = new ArrayList<>(from.messages);
        for (Message message : merged) {
            message.queued = false;
            message.phraseId = -1;
            message.neverSent = FROM_USER.equals(message.from) && !message.delivered;
        }
        merged.addAll(to.messages);
        Collections.sort(merged, (a, b) -> Long.compare(a.lastChangedMs(), b.lastChangedMs()));
        to.messages.clear();
        to.messages.addAll(merged);
        dropOverTheCap(to.messages);
        if (!to.userNamed && !from.suggestedName) {
            to.name = from.name;
            to.userNamed = !from.name.equals(to.automaticName);
        }
        to.linked = true;
        sessions.remove(detachedId);
        if (detachedId.equals(offlinePick)) {
            offlinePick = tabId;
        }
        return LinkResult.LINKED;
    }

    // Who gets what the user types under an animated figure: the session that last showed this 3D file (the hash) in its
    // chat, connected or not; for a file no chat shows, the selected session, else the only connected one; else null.
    String figurePromptTarget(String hash, long now) {
        String shower = null;
        long newest = -1;
        if (hash != null && !hash.isEmpty()) {
            for (Session session : sessions.values()) {
                if (detached(session.id)) {
                    continue;
                }
                for (Message message : session.messages) {
                    if (FROM_CLAUDE.equals(message.from) && !message.deleted() && message.id > newest
                        && message.text.contains(ChatModels.STORED + hash)) {
                        newest = message.id;
                        shower = session.id;
                    }
                }
            }
        }
        if (shower != null || selectedId != null) {
            return shower != null ? shower : selectedId;
        }
        String only = null;
        for (Session session : sessions.values()) {
            if (green(session.id, now)) {
                if (only != null) {
                    return null;
                }
                only = session.id;
            }
        }
        return only;
    }

    boolean anyGreen(long now) {
        for (Session session : sessions.values()) {
            if (green(session.id, now)) {
                return true;
            }
        }
        return false;
    }

    String selected() {
        return selectedId;
    }

    boolean select(String idOrName) {
        Session session = find(idOrName);
        if (session == null || detached(session.id)) {
            return false;
        }
        selectedId = session.id;
        offlinePick = session.id;
        greyReported = null;
        userMustPick = false;
        return true;
    }

    // The selection never moves to another tab by itself, so conversations cannot mix: the selected tab going grey
    // (closed, or its Claude ended) is reported once (the caller drops its waiting turns and turns the microphone
    // off) and the selection is cleared until the user picks a tab. Only before any tab was selected, or after the
    // user's own pick, does the newest green tab become the selection when nothing is selected.
    String refreshSelection(long now) {
        if (selectedId == null && userMustPick) {
            return null;
        }
        if (selectedId == null) {
            Session newest = newestGreen(now);
            selectedId = newest == null ? null : newest.id;
            if (selectedId != null) {
                offlinePick = selectedId;
            }
            greyReported = null;
            return null;
        }
        if (green(selectedId, now)) {
            greyReported = null;
            return null;
        }
        String dropped = selectedId;
        selectedId = null;
        greyReported = null;
        userMustPick = true;
        return dropped;
    }

    boolean selectedReachable(long now) {
        return selectedId == null || green(selectedId, now);
    }

    // The conversation an offline turn goes to while nothing is selected: the one picked last (selected, or opened
    // from the menu while offline), else the offline notes.
    String offlineTarget() {
        return offlinePick != null && sessions.containsKey(offlinePick) ? offlinePick : OFFLINE_NOTES;
    }

    void pickOffline(String id) {
        if (id != null && (sessions.containsKey(id) || OFFLINE_NOTES.equals(id))) {
            offlinePick = id;
        }
    }

    // Where the user's next turn goes: the selected connected tab, else the offline target.
    String turnTarget(long now) {
        return selectedId != null && green(selectedId, now) ? selectedId : offlineTarget();
    }

    void ensureOfflineNotes(long now) {
        sessionFor(OFFLINE_NOTES, OFFLINE_NOTES_NAME, now);
    }

    long addOfflineNote(String text, boolean typed, long threadOf, long now) {
        ensureOfflineNotes(now);
        return addNote(OFFLINE_NOTES, text, typed, threadOf, now);
    }

    // A turn in a detached conversation: shown, never queued and never sent.
    long addNote(String id, String text, boolean typed, long threadOf, long now) {
        if (!detached(id)) {
            return 0;
        }
        long messageId = addMessage(id, FROM_USER, text, typed, -1, false, false, threadOf, now);
        if (messageId > 0) {
            messageIn(sessions.get(id), messageId).neverSent = true;
        }
        return messageId;
    }

    // A turn for a tab without a connected AI: shown at once, delivered later in the order queued.
    long addQueued(String id, String text, boolean typed, long phraseId, long threadOf, long now) {
        if (detached(id)) {
            return 0;
        }
        long messageId = addMessage(id, FROM_USER, text, typed, phraseId, false, false, threadOf, now);
        if (messageId > 0) {
            messageIn(sessions.get(id), messageId).queued = true;
        }
        return messageId;
    }

    List<Message> queued(String id) {
        List<Message> waiting = new ArrayList<>();
        Session session = id == null ? null : sessions.get(id);
        if (session != null) {
            for (Message message : session.messages) {
                if (message.queued && !message.deleted()) {
                    waiting.add(message.copy());
                }
            }
        }
        return waiting;
    }

    int queuedCount(String id) {
        return queued(id).size();
    }

    // A turn handed over but not acknowledged when its tab went away waits again, under the same phrase id.
    boolean requeue(String id, long phraseId) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null || phraseId < 0) {
            return false;
        }
        for (Message message : session.messages) {
            if (FROM_USER.equals(message.from) && message.phraseId == phraseId && !message.delivered && !message.deleted()) {
                message.queued = true;
                return true;
            }
        }
        return false;
    }

    // Phrase ids start again at every app start, so waiting turns get new ones in their order before any other turn.
    void renumberQueued(LongSupplier nextPhraseId) {
        for (Session session : sessions.values()) {
            for (Message message : session.messages) {
                if (message.queued) {
                    message.phraseId = nextPhraseId.getAsLong();
                }
            }
        }
    }

    boolean maySpeak(String id) {
        return selectedId == null || selectedId.equals(id);
    }

    // A scheduled job names its session; the newest connected tab with that name receives it.
    String greenIdNamed(String name, long now) {
        Session newest = null;
        for (Session session : sessions.values()) {
            boolean named = session.name.equalsIgnoreCase(name) || session.automaticName.equalsIgnoreCase(name);
            if (named && green(session.id, now) && (newest == null || session.lastSeenMs > newest.lastSeenMs)) {
                newest = session;
            }
        }
        return newest == null ? null : newest.id;
    }

    boolean known(String id) {
        return id != null && sessions.containsKey(id);
    }

    String nameOf(String id) {
        Session session = id == null ? null : sessions.get(id);
        return session == null ? null : session.name;
    }

    // pcphone notify --session NAME: the newest connected tab with that name, else the newest offline one.
    String idNamed(String name, long now) {
        String green = greenIdNamed(name, now);
        if (green != null) {
            return green;
        }
        Session newest = null;
        for (Session session : sessions.values()) {
            boolean named = session.name.equalsIgnoreCase(name) || session.automaticName.equalsIgnoreCase(name);
            if (named && (newest == null || session.lastSeenMs > newest.lastSeenMs)) {
                newest = session;
            }
        }
        return newest == null ? null : newest.id;
    }

    // An alert the AI sent (pcphone notify), kept in its chat; unlike a reply it leaves the typing dots running.
    long addAlert(String id, String text, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return 0;
        }
        long busySince = session.busySinceMs;
        long messageId = addMessage(id, FROM_CLAUDE, text, false, -1, false, true, MAIN_CHAT, now);
        session.busySinceMs = busySince;
        return messageId;
    }

    // Only sessions that listen exist; a message for any other id has no conversation to go to.
    long addMessage(String id, String from, String text, boolean typed, long phraseId, boolean spoken, long now) {
        return addMessage(id, from, text, typed, phraseId, spoken, false, now);
    }

    long addMessage(String id, String from, String text, boolean typed, long phraseId, boolean spoken, boolean markdown, long now) {
        return addMessage(id, from, text, typed, phraseId, spoken, markdown, MAIN_CHAT, now);
    }

    // Returns the new message's id, or 0 when it has no conversation or no valid thread to go to.
    long addMessage(String id, String from, String text, boolean typed, long phraseId, boolean spoken, boolean markdown,
                    long threadOf, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null || (threadOf != MAIN_CHAT && threadProblem(id, threadOf) != null)) {
            return 0;
        }
        boolean delivered = !FROM_USER.equals(from);
        if (FROM_CLAUDE.equals(from)) {
            session.busySinceMs = 0;
        }
        long messageId = nextMessageId++;
        session.messages.add(new Message(messageId, now, from, text, typed, phraseId, delivered, spoken, markdown, threadOf));
        dropOverTheCap(session.messages);
        return messageId;
    }

    // Null when the conversation's message threadOf can take a thread reply; else why not. One level only.
    String threadProblem(String id, long threadOf) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return "no conversation: run this inside a Claude session that listens";
        }
        Message parent = messageIn(session, threadOf);
        if (parent == null) {
            return "no message " + threadOf + " in this conversation";
        }
        if (parent.inThread()) {
            return "message " + threadOf + " is itself in a thread; answer in thread " + parent.threadOf;
        }
        return null;
    }

    // Only the conversation that wrote a message of Claude's may change it; it keeps its id, thread and earlier texts and
    // moves to the end, so the edited text is read as the newest message.
    EditResult edit(String id, long messageId, String text, boolean markdown, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return EditResult.NO_CONVERSATION;
        }
        Message message = messageIn(session, messageId);
        if (message == null) {
            for (Session other : sessions.values()) {
                if (messageIn(other, messageId) != null) {
                    return EditResult.OTHER_CONVERSATION;
                }
            }
            return EditResult.NO_SUCH_MESSAGE;
        }
        if (message.deleted()) {
            return EditResult.DELETED;
        }
        if (!FROM_CLAUDE.equals(message.from)) {
            return EditResult.NOT_CLAUDES;
        }
        if (message.text.equals(text) && message.markdown == markdown) {
            return EditResult.UNCHANGED;
        }
        message.earlier.add(new Version(message.edited() ? message.editedAtMs : message.atMs, message.text, message.markdown));
        while (message.earlier.size() > MAX_EARLIER_VERSIONS) {
            message.earlier.remove(0);
        }
        message.text = text;
        message.markdown = markdown;
        message.editedAtMs = now;
        session.messages.remove(message);
        session.messages.add(message);
        return EditResult.EDITED;
    }

    // Only the conversation page calls this (never the local protocol); text and earlier versions are wiped, also on disk.
    DeleteResult deleteByUser(String id, long messageId, long now) {
        Session session = id == null ? null : sessions.get(id);
        Message message = session == null ? null : messageIn(session, messageId);
        if (message == null) {
            return DeleteResult.NO_SUCH_MESSAGE;
        }
        if (message.deleted()) {
            return DeleteResult.ALREADY_DELETED;
        }
        message.text = "";
        message.markdown = false;
        message.earlier.clear();
        message.editedAtMs = 0;
        message.deletedAtMs = now;
        message.queued = false;
        return DeleteResult.DELETED;
    }

    // Only the menu's Rename calls this (never the local protocol). The user's name wins over every later hello name;
    // an empty name gives the conversation back its automatic name. Returns the name now shown, null when unknown.
    String renameByUser(String id, String wanted) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return null;
        }
        String name = cleanName(wanted);
        session.userNamed = !name.isEmpty();
        session.suggestedName = false;
        session.name = name.isEmpty() ? session.automaticName : name;
        return session.name;
    }

    static String cleanName(String wanted) {
        String name = wanted == null ? "" : wanted.replaceAll("\\s+", " ").trim();
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH).trim() : name;
    }

    // Only the menu's Delete calls this (never the local protocol). A connected tab is refused: it is still talking to
    // this conversation and would come straight back. Messages, versions and threads go with the entry, for good.
    ConversationDeleteResult deleteConversationByUser(String id, long now) {
        if (id == null || !sessions.containsKey(id)) {
            return ConversationDeleteResult.NO_SUCH_CONVERSATION;
        }
        if (green(id, now)) {
            return ConversationDeleteResult.CONNECTED;
        }
        sessions.remove(id).messages.clear();
        if (id.equals(selectedId)) {
            selectedId = null;
        }
        if (id.equals(offlinePick)) {
            offlinePick = null;
        }
        if (id.equals(greyReported)) {
            greyReported = null;
        }
        return ConversationDeleteResult.DELETED;
    }

    // The phrase of a user's message the AI has not received yet, -1 when there is none.
    long undeliveredPhrase(String id, long messageId) {
        Session session = id == null ? null : sessions.get(id);
        Message message = session == null ? null : messageIn(session, messageId);
        return message == null || message.delivered || !FROM_USER.equals(message.from) ? -1 : message.phraseId;
    }

    private static Message messageIn(Session session, long messageId) {
        for (Message message : session.messages) {
            if (message.id == messageId) {
                return message;
            }
        }
        return null;
    }

    // The oldest message without thread replies goes first, so a parent stays as long as any of its replies does and
    // no reply is ever left without its parent.
    private static void dropOverTheCap(List<Message> messages) {
        while (messages.size() > MAX_MESSAGES) {
            Set<Long> parents = new HashSet<>();
            for (Message message : messages) {
                if (message.inThread()) {
                    parents.add(message.threadOf);
                }
            }
            int oldestLeaf = 0;
            while (oldestLeaf < messages.size() && (parents.contains(messages.get(oldestLeaf).id) || messages.get(oldestLeaf).queued)) {
                oldestLeaf++;
            }
            if (oldestLeaf == messages.size()) {
                return;
            }
            messages.remove(oldestLeaf);
        }
    }

    // The AI's acknowledgement of a request: busy from then until its next reply, at most BUSY_LIMIT_MS.
    void markBusy(String id, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session != null) {
            session.busySinceMs = now;
            session.busyThreadOf = lastUserThread(session);
        }
    }

    // The AI acknowledges the user's newest turn, so the dots go where that turn was sent.
    private static long lastUserThread(Session session) {
        for (int i = session.messages.size() - 1; i >= 0; i--) {
            Message message = session.messages.get(i);
            if (FROM_USER.equals(message.from)) {
                return message.threadOf;
            }
        }
        return MAIN_CHAT;
    }

    // Busy, and the dots belong in this place: MAIN_CHAT or a thread's first message id.
    boolean busyIn(String id, long threadOf, long now) {
        Session session = sessions.get(id);
        return busy(id, now) && session.busyThreadOf == threadOf;
    }

    // The AI is done without a reply in the chat (for example a snapshot with no question): the dots stop now.
    void clearBusy(String id) {
        Session session = id == null ? null : sessions.get(id);
        if (session != null) {
            session.busySinceMs = 0;
        }
    }

    boolean busy(String id, long now) {
        Session session = sessions.get(id);
        return session != null && session.busySinceMs > 0 && now - session.busySinceMs < BUSY_LIMIT_MS && green(id, now);
    }

    // Returns the ids of the queued turns among them, which leave the queue (the caller saves at once).
    List<Long> markDelivered(String id, long upToPhraseId) {
        List<Long> leftTheQueue = new ArrayList<>();
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return leftTheQueue;
        }
        for (Message message : session.messages) {
            if (FROM_USER.equals(message.from) && message.phraseId >= 0 && message.phraseId <= upToPhraseId) {
                message.delivered = true;
                if (message.queued) {
                    leftTheQueue.add(message.id);
                }
                message.queued = false;
            }
        }
        return leftTheQueue;
    }

    void clearHistory(long now) {
        sessions.values().removeIf(session -> !green(session.id, now));
        for (Session session : sessions.values()) {
            session.messages.clear();
        }
        if (selectedId != null && !sessions.containsKey(selectedId)) {
            selectedId = null;
        }
    }

    // Every stored image a message or one of its earlier versions shows; the image folder keeps only these.
    Set<String> storedImages() {
        Set<String> hashes = new HashSet<>();
        for (Session session : sessions.values()) {
            for (Message message : session.messages) {
                hashes.addAll(ChatImages.storedHashes(message.text));
                for (Version version : message.earlier) {
                    hashes.addAll(ChatImages.storedHashes(version.text));
                }
            }
        }
        return hashes;
    }

    List<Session> newestFirst(long now) {
        List<Session> copies = new ArrayList<>();
        for (Session session : sessions.values()) {
            Session copy = new Session(session.id, session.name, session.lastSeenMs);
            copy.automaticName = session.automaticName;
            copy.userNamed = session.userNamed;
            copy.suggestedName = session.suggestedName;
            copy.openConnections = session.openConnections;
            copy.green = green(session.id, now);
            copy.selected = session.id.equals(selectedId);
            copy.linked = session.linked;
            copy.busySinceMs = session.busySinceMs;
            copy.busy = busy(session.id, now);
            copy.busyThreadOf = session.busyThreadOf;
            for (Message message : session.messages) {
                copy.messages.add(message.copy());
            }
            copies.add(copy);
        }
        Collections.sort(copies, (a, b) -> Long.compare(b.lastSeenMs, a.lastSeenMs));
        return copies;
    }

    String encode() {
        StringBuilder text = new StringBuilder();
        if (selectedId != null) {
            text.append("SEL\t").append(escape(selectedId)).append('\n');
        }
        if (offlinePick != null && sessions.containsKey(offlinePick)) {
            text.append("OFF\t").append(escape(offlinePick)).append('\n');
        }
        for (Session session : sessions.values()) {
            text.append("S\t").append(escape(session.id)).append('\t').append(escape(session.name)).append('\t')
                .append(session.lastSeenMs).append('\n');
            if (session.userNamed) {
                text.append("R\t").append(escape(session.automaticName)).append('\n');
            }
            if (session.linked) {
                text.append("L\t1\n");
            }
            if (session.suggestedName) {
                text.append("G\t1\n");
            }
            for (Message message : session.messages) {
                text.append("M\t").append(message.atMs).append('\t').append(escape(message.from)).append('\t')
                    .append(message.typed ? 1 : 0).append('\t').append(message.delivered ? 1 : 0).append('\t')
                    .append(message.spoken ? 1 : 0).append('\t').append(message.phraseId).append('\t')
                    .append(escape(message.text)).append('\t').append(message.markdown ? 1 : 0).append('\n');
                text.append("X\t").append(message.id).append('\t').append(message.threadOf).append('\t')
                    .append(message.editedAtMs).append('\n');
                for (Version version : message.earlier) {
                    text.append("V\t").append(version.atMs).append('\t').append(version.markdown ? 1 : 0).append('\t')
                        .append(escape(version.text)).append('\n');
                }
                if (message.deleted()) {
                    text.append("D\t").append(message.deletedAtMs).append('\n');
                }
                if (message.queued) {
                    text.append("Q\t1\n");
                }
                if (message.neverSent) {
                    text.append("N\t1\n");
                }
            }
        }
        return text.toString();
    }

    static SessionDirectory decode(String text, long leaseMs) {
        SessionDirectory directory = new SessionDirectory(leaseMs);
        Session current = null;
        boolean messageOpen = false;
        for (String line : text.split("\n")) {
            String[] fields = line.split("\t", -1);
            if (!fields[0].equals("X") && !fields[0].equals("V") && !fields[0].equals("D") && !fields[0].equals("Q")
                && !fields[0].equals("N")) {
                messageOpen = false;
            }
            try {
                if (fields[0].equals("SEL") && fields.length == 2) {
                    directory.selectedId = unescape(fields[1]);
                } else if (fields[0].equals("OFF") && fields.length == 2) {
                    directory.offlinePick = unescape(fields[1]);
                } else if (fields[0].equals("S") && fields.length == 4) {
                    current = new Session(unescape(fields[1]), unescape(fields[2]), Long.parseLong(fields[3]));
                    directory.sessions.put(current.id, current);
                } else if (fields[0].equals("R") && fields.length == 2 && current != null) {
                    current.automaticName = unescape(fields[1]);
                    current.userNamed = true;
                } else if (fields[0].equals("L") && fields.length == 2 && current != null) {
                    current.linked = true;
                } else if (fields[0].equals("G") && fields.length == 2 && current != null) {
                    current.suggestedName = true;
                } else if (fields[0].equals("M") && (fields.length == 8 || fields.length == 9) && current != null) {
                    current.messages.add(new Message(0, Long.parseLong(fields[1]), unescape(fields[2]), unescape(fields[7]),
                        fields[3].equals("1"), Long.parseLong(fields[6]), fields[4].equals("1"), fields[5].equals("1"),
                        fields.length == 9 && fields[8].equals("1"), MAIN_CHAT));
                    messageOpen = true;
                } else if (fields[0].equals("X") && fields.length == 4 && messageOpen) {
                    int last = current.messages.size() - 1;
                    Message identified = current.messages.get(last).withIdentity(Long.parseLong(fields[1]), Long.parseLong(fields[2]));
                    identified.editedAtMs = Long.parseLong(fields[3]);
                    current.messages.set(last, identified);
                } else if (fields[0].equals("V") && fields.length == 4 && messageOpen) {
                    current.messages.get(current.messages.size() - 1).earlier
                        .add(new Version(Long.parseLong(fields[1]), unescape(fields[3]), fields[2].equals("1")));
                } else if (fields[0].equals("D") && fields.length == 2 && messageOpen) {
                    Message deleted = current.messages.get(current.messages.size() - 1);
                    deleted.deletedAtMs = Long.parseLong(fields[1]);
                    deleted.text = "";
                    deleted.earlier.clear();
                    deleted.editedAtMs = 0;
                } else if (fields[0].equals("Q") && fields.length == 2 && messageOpen) {
                    Message waiting = current.messages.get(current.messages.size() - 1);
                    waiting.queued = !waiting.deleted() && FROM_USER.equals(waiting.from) && !detached(current.id);
                } else if (fields[0].equals("N") && fields.length == 2 && messageOpen) {
                    current.messages.get(current.messages.size() - 1).neverSent = true;
                }
            } catch (NumberFormatException e) {
                continue;
            }
        }
        if (directory.selectedId != null && !directory.sessions.containsKey(directory.selectedId)) {
            directory.selectedId = null;
        }
        directory.numberUnnumberedMessages();
        directory.forgetOldPhraseIds();
        directory.dropSuggestedNamesOfLinkedTabs();
        return directory;
    }

    // A linked tab never keeps a suggested name: it shows its own title (older builds stored the suggestion as the user's).
    private void dropSuggestedNamesOfLinkedTabs() {
        for (Session session : sessions.values()) {
            if (session.linked && !detached(session.id) && session.userNamed && looksSuggested(session.name)) {
                session.name = session.automaticName;
                session.userNamed = false;
            }
            if (!detached(session.id)) {
                session.suggestedName = false;
            }
        }
    }

    // A phrase id from an earlier run means nothing now: a later acknowledgement must not mark that message delivered.
    private void forgetOldPhraseIds() {
        for (Session session : sessions.values()) {
            for (Message message : session.messages) {
                if (!message.delivered) {
                    message.phraseId = -1;
                }
            }
        }
    }

    // Conversations saved by builds without message ids get ids after the highest one in use.
    private void numberUnnumberedMessages() {
        for (Session session : sessions.values()) {
            for (Message message : session.messages) {
                nextMessageId = Math.max(nextMessageId, message.id + 1);
            }
        }
        for (Session session : sessions.values()) {
            for (int i = 0; i < session.messages.size(); i++) {
                if (session.messages.get(i).id <= 0) {
                    session.messages.set(i, session.messages.get(i).withIdentity(nextMessageId++, MAIN_CHAT));
                }
            }
        }
    }

    private Session sessionFor(String id, String name, long now) {
        Session session = sessions.get(id);
        if (session == null) {
            session = new Session(id, name, now);
            sessions.put(id, session);
            dropOldestOverTheCap(now);
        }
        return session;
    }

    private void dropOldestOverTheCap(long now) {
        while (sessions.size() > MAX_CONVERSATIONS) {
            Session oldest = null;
            for (Session session : sessions.values()) {
                boolean keep = green(session.id, now) || session.id.equals(selectedId) || !queued(session.id).isEmpty();
                if (keep || session.id.startsWith(DETACHED_PREFIX)) {
                    continue;
                }
                if (oldest == null || session.lastSeenMs < oldest.lastSeenMs) {
                    oldest = session;
                }
            }
            if (oldest == null) {
                return;
            }
            sessions.remove(oldest.id);
        }
    }

    private Session newestGreen(long now) {
        Session newest = null;
        for (Session session : sessions.values()) {
            if (green(session.id, now) && (newest == null || session.lastSeenMs > newest.lastSeenMs)) {
                newest = session;
            }
        }
        return newest;
    }

    private Session find(String idOrName) {
        Session byId = sessions.get(idOrName);
        if (byId != null) {
            return byId;
        }
        for (Session session : sessions.values()) {
            if (session.name.equals(idOrName) || session.id.startsWith(idOrName)) {
                return session;
            }
        }
        return null;
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
    }

    private static String unescape(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                out.append(next == 't' ? '\t' : next == 'n' ? '\n' : next);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
