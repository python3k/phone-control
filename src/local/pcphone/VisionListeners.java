package local.pcphone;

import java.util.LinkedHashMap;
import java.util.Map;

// The listen connections that take vision items, by session; the newest one of the selected session is the receiver.
// A change of receiver (closed, reconnected, another session selected) means the item it held goes back to the queue.
final class VisionListeners<S> {

    private final Map<Object, Listener<S>> listening = new LinkedHashMap<>();
    private Object receiver;

    boolean opened(Object connection, String sessionId, S send, String selected) {
        listening.remove(connection);
        listening.put(connection, new Listener<>(sessionId, send));
        return choose(selected);
    }

    boolean closed(Object connection, String selected) {
        listening.remove(connection);
        return choose(selected);
    }

    // true when the receiver changed
    boolean choose(String selected) {
        Object newest = null;
        for (Map.Entry<Object, Listener<S>> entry : listening.entrySet()) {
            if (entry.getValue().sessionId.equals(selected)) {
                newest = entry.getKey();
            }
        }
        boolean changed = newest != receiver;
        receiver = newest;
        return changed;
    }

    boolean present() {
        return receiver != null;
    }

    S send() {
        return receiver == null ? null : listening.get(receiver).send;
    }

    private static final class Listener<S> {
        final String sessionId;
        final S send;

        Listener(String sessionId, S send) {
            this.sessionId = sessionId;
            this.send = send;
        }
    }
}
