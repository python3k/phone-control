package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SessionDirectory {

    static final String UNNAMED = "unnamed";
    static final int MAX_CONVERSATIONS = 30;
    static final int MAX_MESSAGES = 200;
    static final String FROM_USER = "user";
    static final String FROM_CLAUDE = "claude";

    static final int MAX_EARLIER_VERSIONS = 20;
    static final long MAIN_CHAT = 0;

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
        final long phraseId;
        final long threadOf;
        String text;
        boolean markdown;
        boolean delivered;
        boolean spoken;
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
            moved.earlier.addAll(earlier);
            return moved;
        }

        Message copy() {
            return withIdentity(id, threadOf);
        }

        boolean edited() {
            return editedAtMs > 0;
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
        long lastSeenMs;
        int openConnections;
        boolean green;
        boolean selected;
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
        return session != null && (session.openConnections > 0 || now - session.lastSeenMs < leaseMs);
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
        if (session == null) {
            return false;
        }
        selectedId = session.id;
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

    // Only the conversation that wrote a message of Claude's may change it; it keeps its place and its earlier texts.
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
            while (oldestLeaf < messages.size() - 1 && parents.contains(messages.get(oldestLeaf).id)) {
                oldestLeaf++;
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

    void markDelivered(String id, long upToPhraseId) {
        Session session = sessions.get(id);
        if (session == null) {
            return;
        }
        for (Message message : session.messages) {
            if (FROM_USER.equals(message.from) && message.phraseId >= 0 && message.phraseId <= upToPhraseId) {
                message.delivered = true;
            }
        }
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

    List<Session> newestFirst(long now) {
        List<Session> copies = new ArrayList<>();
        for (Session session : sessions.values()) {
            Session copy = new Session(session.id, session.name, session.lastSeenMs);
            copy.automaticName = session.automaticName;
            copy.userNamed = session.userNamed;
            copy.openConnections = session.openConnections;
            copy.green = green(session.id, now);
            copy.selected = session.id.equals(selectedId);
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
        for (Session session : sessions.values()) {
            text.append("S\t").append(escape(session.id)).append('\t').append(escape(session.name)).append('\t')
                .append(session.lastSeenMs).append('\n');
            if (session.userNamed) {
                text.append("R\t").append(escape(session.automaticName)).append('\n');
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
            if (!fields[0].equals("X") && !fields[0].equals("V") && !fields[0].equals("D")) {
                messageOpen = false;
            }
            try {
                if (fields[0].equals("SEL") && fields.length == 2) {
                    directory.selectedId = unescape(fields[1]);
                } else if (fields[0].equals("S") && fields.length == 4) {
                    current = new Session(unescape(fields[1]), unescape(fields[2]), Long.parseLong(fields[3]));
                    directory.sessions.put(current.id, current);
                } else if (fields[0].equals("R") && fields.length == 2 && current != null) {
                    current.automaticName = unescape(fields[1]);
                    current.userNamed = true;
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
                }
            } catch (NumberFormatException e) {
                continue;
            }
        }
        if (directory.selectedId != null && !directory.sessions.containsKey(directory.selectedId)) {
            directory.selectedId = null;
        }
        directory.numberUnnumberedMessages();
        return directory;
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
                if (green(session.id, now) || session.id.equals(selectedId)) {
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
