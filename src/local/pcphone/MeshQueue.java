package local.pcphone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The figures' 3D builds: a tap on a thumbnail's 360 circle queues that figure, one build runs at a time in the order
// they were tapped, a finished one stays ready, a failed one waits for a tap to retry. Main thread only.
final class MeshQueue {

    enum State { QUEUED, WAITING_MEMORY, BUILDING, READY, FAILED }

    static final class Entry {
        final long id;
        State state = State.QUEUED;
        int percent;
        MeshProgress.Stage stage = MeshProgress.Stage.LOAD;
        String why = "";

        Entry(long id) {
            this.id = id;
        }
    }

    private final Map<Long, Entry> entries = new LinkedHashMap<>();

    // A tap on the 360 circle: a new or failed figure joins the end of the queue; true when it did.
    boolean request(long id) {
        Entry known = entries.get(id);
        if (known != null && known.state != State.FAILED) {
            return false;
        }
        entries.remove(id);
        entries.put(id, new Entry(id));
        return true;
    }

    Entry get(long id) {
        return entries.get(id);
    }

    State stateOf(long id) {
        Entry entry = entries.get(id);
        return entry == null ? null : entry.state;
    }

    // The one being built, else null.
    Entry building() {
        for (Entry entry : entries.values()) {
            if (entry.state == State.BUILDING) {
                return entry;
            }
        }
        return null;
    }

    // The figure to build next when nothing is being built: the first one waiting, else null.
    Entry next() {
        if (building() != null) {
            return null;
        }
        for (Entry entry : entries.values()) {
            if (entry.state == State.QUEUED || entry.state == State.WAITING_MEMORY) {
                return entry;
            }
        }
        return null;
    }

    void waitForMemory(long id) {
        set(id, State.WAITING_MEMORY, "");
    }

    void start(long id) {
        Entry entry = set(id, State.BUILDING, "");
        if (entry != null) {
            entry.percent = 0;
            entry.stage = MeshProgress.Stage.LOAD;
        }
    }

    // True when the stage changed (logged once per stage).
    boolean progress(long id, int percent, MeshProgress.Stage stage) {
        Entry entry = entries.get(id);
        if (entry == null || entry.state != State.BUILDING) {
            return false;
        }
        boolean newStage = entry.stage != stage;
        entry.percent = Math.max(entry.percent, percent);
        entry.stage = stage;
        return newStage;
    }

    void ready(long id) {
        Entry entry = set(id, State.READY, "");
        if (entry != null) {
            entry.percent = 100;
        }
    }

    void failed(long id, String why) {
        set(id, State.FAILED, why);
    }

    // The figure went (its X, the eraser, the camera closing): true when its build was running and must be stopped.
    boolean remove(long id) {
        Entry gone = entries.remove(id);
        return gone != null && gone.state == State.BUILDING;
    }

    // Only these figures still exist; the others go. Returns the id whose running build must be stopped, else null.
    Long keepOnly(Collection<Long> ids) {
        Long stopped = null;
        for (Long id : new ArrayList<>(entries.keySet())) {
            if (!ids.contains(id) && remove(id)) {
                stopped = id;
            }
        }
        return stopped;
    }

    int readyCount() {
        return count(State.READY);
    }

    int waitingCount() {
        return count(State.QUEUED) + count(State.WAITING_MEMORY);
    }

    List<Long> ids() {
        return new ArrayList<>(entries.keySet());
    }

    private int count(State state) {
        int found = 0;
        for (Entry entry : entries.values()) {
            if (entry.state == state) {
                found++;
            }
        }
        return found;
    }

    private Entry set(long id, State state, String why) {
        Entry entry = entries.get(id);
        if (entry != null) {
            entry.state = state;
            entry.why = why;
        }
        return entry;
    }
}
