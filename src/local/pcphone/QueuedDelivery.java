package local.pcphone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Hands queued turns to their tab at least once: every take (a listen that starts reading) gets all of them again,
// while an offer to an already reading listen skips the ones it was given before. Acknowledged turns leave the queue.
final class QueuedDelivery {

    static final class Step {
        final SessionDirectory.Message queued;
        final List<Integer> unread;

        private Step(SessionDirectory.Message queued, List<Integer> unread) {
            this.queued = queued;
            this.unread = unread;
        }
    }

    private final Set<Long> offered = new HashSet<>();

    List<SessionDirectory.Message> offer(List<SessionDirectory.Message> queued, boolean freshReader) {
        List<SessionDirectory.Message> now = new ArrayList<>();
        for (SessionDirectory.Message message : queued) {
            if (offered.add(message.id) || freshReader) {
                now.add(message);
            }
        }
        return now;
    }

    void forget(List<Long> deliveredIds) {
        offered.removeAll(deliveredIds);
    }

    // One take in phrase id order, so the acknowledgement of each step (up to its id) never covers a later one:
    // each queued turn is a step of its own, neighbouring unread phrases (indexes into unreadIds) are joined.
    static List<Step> takeOrder(List<SessionDirectory.Message> queued, List<Long> unreadIds) {
        List<Step> steps = new ArrayList<>();
        int q = 0;
        int u = 0;
        while (q < queued.size() || u < unreadIds.size()) {
            boolean queuedNext = u >= unreadIds.size() || (q < queued.size() && queued.get(q).phraseId < unreadIds.get(u));
            if (queuedNext) {
                steps.add(new Step(queued.get(q++), null));
                continue;
            }
            List<Integer> run = new ArrayList<>();
            while (u < unreadIds.size() && (q >= queued.size() || unreadIds.get(u) < queued.get(q).phraseId)) {
                run.add(u++);
            }
            steps.add(new Step(null, run));
        }
        return steps;
    }
}
