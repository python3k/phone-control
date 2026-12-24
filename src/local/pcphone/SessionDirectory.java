package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SessionDirectory {

    static final String UNNAMED = "unnamed";
    static final int MAX_CONVERSATIONS = 30;
    static final int MAX_MESSAGES = 200;
    static final String FROM_USER = "user";
    static final String FROM_CLAUDE = "claude";

    static final class Message {
        final long atMs;
        final String from;
        final String text;
        final boolean typed;
        final long phraseId;
        final boolean markdown;
        boolean delivered;
        boolean spoken;

        Message(long atMs, String from, String text, boolean typed, long phraseId, boolean delivered, boolean spoken) {
            this(atMs, from, text, typed, phraseId, delivered, spoken, false);
        }

        Message(long atMs, String from, String text, boolean typed, long phraseId, boolean delivered, boolean spoken, boolean markdown) {
            this.atMs = atMs;
            this.from = from;
            this.text = text;
            this.typed = typed;
            this.phraseId = phraseId;
            this.delivered = delivered;
            this.spoken = spoken;
            this.markdown = markdown;
        }

        Message copy() {
            return new Message(atMs, from, text, typed, phraseId, delivered, spoken, markdown);
        }
    }

    static final class Session {
        final String id;
        String name;
        long lastSeenMs;
        int openConnections;
        boolean green;
        boolean selected;
        long busySinceMs;
        boolean busy;
        final List<Message> messages = new ArrayList<>();

        Session(String id, String name, long lastSeenMs) {
            this.id = id;
            this.name = name;
            this.lastSeenMs = lastSeenMs;
        }
    }

    static final long BUSY_LIMIT_MS = 5 * 60 * 1000;

    private final long leaseMs;
    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private String selectedId;
    private String greyReported;
    private boolean userMustPick;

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
            session.name = name;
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
            if (session.name.equalsIgnoreCase(name) && green(session.id, now) && (newest == null || session.lastSeenMs > newest.lastSeenMs)) {
                newest = session;
            }
        }
        return newest == null ? null : newest.id;
    }

    boolean known(String id) {
        return id != null && sessions.containsKey(id);
    }

    // Only sessions that listen exist; a message for any other id has no conversation to go to.
    void addMessage(String id, String from, String text, boolean typed, long phraseId, boolean spoken, long now) {
        addMessage(id, from, text, typed, phraseId, spoken, false, now);
    }

    void addMessage(String id, String from, String text, boolean typed, long phraseId, boolean spoken, boolean markdown, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            return;
        }
        boolean delivered = !FROM_USER.equals(from);
        if (FROM_CLAUDE.equals(from)) {
            session.busySinceMs = 0;
        }
        session.messages.add(new Message(now, from, text, typed, phraseId, delivered, spoken, markdown));
        while (session.messages.size() > MAX_MESSAGES) {
            session.messages.remove(0);
        }
    }

    // The AI's acknowledgement of a request: busy from then until its next reply, at most BUSY_LIMIT_MS.
    void markBusy(String id, long now) {
        Session session = id == null ? null : sessions.get(id);
        if (session != null) {
            session.busySinceMs = now;
        }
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
            copy.openConnections = session.openConnections;
            copy.green = green(session.id, now);
            copy.selected = session.id.equals(selectedId);
            copy.busySinceMs = session.busySinceMs;
            copy.busy = busy(session.id, now);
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
            for (Message message : session.messages) {
                text.append("M\t").append(message.atMs).append('\t').append(escape(message.from)).append('\t')
                    .append(message.typed ? 1 : 0).append('\t').append(message.delivered ? 1 : 0).append('\t')
                    .append(message.spoken ? 1 : 0).append('\t').append(message.phraseId).append('\t')
                    .append(escape(message.text)).append('\t').append(message.markdown ? 1 : 0).append('\n');
            }
        }
        return text.toString();
    }

    static SessionDirectory decode(String text, long leaseMs) {
        SessionDirectory directory = new SessionDirectory(leaseMs);
        Session current = null;
        for (String line : text.split("\n")) {
            String[] fields = line.split("\t", -1);
            try {
                if (fields[0].equals("SEL") && fields.length == 2) {
                    directory.selectedId = unescape(fields[1]);
                } else if (fields[0].equals("S") && fields.length == 4) {
                    current = new Session(unescape(fields[1]), unescape(fields[2]), Long.parseLong(fields[3]));
                    directory.sessions.put(current.id, current);
                } else if (fields[0].equals("M") && (fields.length == 8 || fields.length == 9) && current != null) {
                    current.messages.add(new Message(Long.parseLong(fields[1]), unescape(fields[2]), unescape(fields[7]),
                        fields[3].equals("1"), Long.parseLong(fields[6]), fields[4].equals("1"), fields[5].equals("1"),
                        fields.length == 9 && fields[8].equals("1")));
                }
            } catch (NumberFormatException e) {
                continue;
            }
        }
        if (directory.selectedId != null && !directory.sessions.containsKey(directory.selectedId)) {
            directory.selectedId = null;
        }
        return directory;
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
