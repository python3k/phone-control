package local.pcphone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

// One first-in-first-out queue for every picture taken while vision is on, worked through by the AI host one item at a
// time. Over the cap the oldest waiting interval picture goes first; a snapshot or translate item is never dropped
// (it may go over the cap). An item handed out and not answered within the timeout is offered once more, at the front,
// then dropped. Nothing here depends on whether continuous mode is still on: the queue keeps draining.
final class VisionQueue {

    static final int CAP = 20;
    static final long ANSWER_TIMEOUT_MS = 120_000;
    static final int MAX_OFFERS = 2;

    enum Expiry { NONE, OFFERED_AGAIN, DROPPED }

    private final ArrayDeque<VisionItem> waiting = new ArrayDeque<>();
    private final int cap;
    private final long timeoutMs;
    private VisionItem inFlight;
    private int dropped;

    VisionQueue() {
        this(CAP, ANSWER_TIMEOUT_MS);
    }

    VisionQueue(int cap, long timeoutMs) {
        this.cap = cap;
        this.timeoutMs = timeoutMs;
    }

    // Adds the item at the back; returns what was dropped to keep the cap (possibly the new item itself).
    List<VisionItem> offer(VisionItem item) {
        waiting.addLast(item);
        if (waiting.size() <= cap) {
            return Collections.emptyList();
        }
        List<VisionItem> gone = new ArrayList<>();
        Iterator<VisionItem> oldestFirst = waiting.iterator();
        while (waiting.size() > cap && oldestFirst.hasNext()) {
            VisionItem candidate = oldestFirst.next();
            if (candidate.kind.droppable) {
                oldestFirst.remove();
                gone.add(candidate);
            }
        }
        dropped += gone.size();
        return gone;
    }

    // The next item to hand out, now in flight; null while one is in flight or nothing waits.
    VisionItem handOut(long nowMs) {
        if (inFlight != null || waiting.isEmpty()) {
            return null;
        }
        inFlight = waiting.pollFirst();
        inFlight.offers++;
        inFlight.deadlineMs = nowMs + timeoutMs;
        return inFlight;
    }

    VisionItem inFlight() {
        return inFlight;
    }

    // An answer (result or skip) for the item in flight; false for any other id.
    boolean finish(long id) {
        if (inFlight == null || inFlight.id != id) {
            return false;
        }
        inFlight = null;
        return true;
    }

    Expiry expire(long nowMs) {
        if (inFlight == null || nowMs < inFlight.deadlineMs) {
            return Expiry.NONE;
        }
        return giveBack();
    }

    // The AI host that held the item went away: offer it again (once) or drop it.
    Expiry giveBack() {
        if (inFlight == null) {
            return Expiry.NONE;
        }
        VisionItem item = inFlight;
        inFlight = null;
        if (item.offers < MAX_OFFERS) {
            waiting.addFirst(item);
            return Expiry.OFFERED_AGAIN;
        }
        dropped++;
        return Expiry.DROPPED;
    }

    int waitingCount() {
        return waiting.size();
    }

    int waitingOf(VisionKind kind) {
        int count = 0;
        for (VisionItem item : waiting) {
            if (item.kind == kind) {
                count++;
            }
        }
        return count;
    }

    int droppedCount() {
        return dropped;
    }

    boolean busy() {
        return inFlight != null;
    }

    List<Long> waitingIds() {
        List<Long> ids = new ArrayList<>();
        for (VisionItem item : waiting) {
            ids.add(item.id);
        }
        return ids;
    }

    // The orientation reference restarted: poses taken before it no longer match; returns how many were forgotten.
    int forgetPoses() {
        int forgotten = 0;
        for (VisionItem item : waiting) {
            forgotten += forget(item);
        }
        return forgotten + forget(inFlight);
    }

    private static int forget(VisionItem item) {
        if (item == null || item.pose == null) {
            return 0;
        }
        item.pose = null;
        return 1;
    }

    // Everything, as at the end of a session; returns the ids that were held.
    List<Long> clear() {
        List<Long> ids = waitingIds();
        if (inFlight != null) {
            ids.add(inFlight.id);
        }
        waiting.clear();
        inFlight = null;
        return ids;
    }
}
