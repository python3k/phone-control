package local.pcphone;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

// Keeps an AI that loops from flooding the user: a few alerts per session, a high one at most once a minute, and an
// alert that is still shown with the same content is left alone instead of ringing again.
final class AlertLimiter {

    static final int PER_SESSION = 5;
    static final long WINDOW_MS = 10 * 60 * 1000;
    static final long HIGH_GAP_MS = 60 * 1000;

    enum Kind { POST, UNCHANGED, REFUSED }

    static final class Decision {
        final Kind kind;
        final String problem;

        private Decision(Kind kind, String problem) {
            this.kind = kind;
            this.problem = problem;
        }
    }

    private final Map<String, Deque<Long>> sentBySession = new HashMap<>();
    private final Map<String, Long> lastHighBySession = new HashMap<>();
    private final Map<String, String> contentByKey = new HashMap<>();

    Decision decide(String session, String key, String content, boolean high, boolean stillShown, long now) {
        String fullKey = session + "\n" + key;
        if (stillShown && content.equals(contentByKey.get(fullKey))) {
            return new Decision(Kind.UNCHANGED, null);
        }
        Deque<Long> sent = sentBySession.computeIfAbsent(session, any -> new ArrayDeque<>());
        while (!sent.isEmpty() && now - sent.peekFirst() >= WINDOW_MS) {
            sent.removeFirst();
        }
        if (sent.size() >= PER_SESSION) {
            long wait = WINDOW_MS - (now - sent.peekFirst());
            return new Decision(Kind.REFUSED, "too many alerts: at most " + PER_SESSION + " per session in 10 minutes; the next one is possible in "
                + seconds(wait) + " s (replace a shown one with the same --tag and the same text to change nothing)");
        }
        Long lastHigh = lastHighBySession.get(session);
        if (high && lastHigh != null && now - lastHigh < HIGH_GAP_MS) {
            return new Decision(Kind.REFUSED, "at most one high priority alert per minute; the next one is possible in "
                + seconds(HIGH_GAP_MS - (now - lastHigh)) + " s, or send it without --priority high");
        }
        sent.addLast(now);
        if (high) {
            lastHighBySession.put(session, now);
        }
        contentByKey.put(fullKey, content);
        return new Decision(Kind.POST, null);
    }

    void forget(String session, String key) {
        contentByKey.remove(session + "\n" + key);
    }

    private static long seconds(long ms) {
        return Math.max(1, (ms + 999) / 1000);
    }
}
