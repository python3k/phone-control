package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// The chat's selection mode: which messages the trash would delete. Deleted messages are never selectable. A first
// message carries its thread replies along when tapped; a reply on its own toggles only itself.
final class ChatSelection {

    private final Set<Long> selected = new LinkedHashSet<>();
    private boolean on;

    boolean on() {
        return on;
    }

    void selectAll(List<SessionDirectory.Message> messages) {
        on = true;
        selected.clear();
        for (SessionDirectory.Message message : messages) {
            if (!message.deleted()) {
                selected.add(message.id);
            }
        }
    }

    void clear() {
        selected.clear();
    }

    void leave() {
        on = false;
        selected.clear();
    }

    boolean selected(long id) {
        return selected.contains(id);
    }

    void toggle(SessionDirectory.Message tapped, List<SessionDirectory.Message> messages) {
        if (!on || tapped.deleted()) {
            return;
        }
        boolean select = !selected.contains(tapped.id);
        for (SessionDirectory.Message message : messages) {
            boolean affected = message.id == tapped.id || !tapped.inThread() && message.inThread() && message.threadOf == tapped.id;
            if (affected && !message.deleted()) {
                if (select) {
                    selected.add(message.id);
                } else {
                    selected.remove(message.id);
                }
            }
        }
    }

    // After a redraw: a message deleted or gone meanwhile drops out; one that arrived after select-all stays unselected.
    void keepOnly(List<SessionDirectory.Message> messages) {
        Set<Long> selectable = new LinkedHashSet<>();
        for (SessionDirectory.Message message : messages) {
            if (!message.deleted()) {
                selectable.add(message.id);
            }
        }
        selected.retainAll(selectable);
    }

    int count() {
        return selected.size();
    }

    boolean allOf(List<SessionDirectory.Message> messages) {
        for (SessionDirectory.Message message : messages) {
            if (!message.deleted() && !selected.contains(message.id)) {
                return false;
            }
        }
        return !selected.isEmpty();
    }

    long[] ids() {
        List<Long> list = new ArrayList<>(selected);
        Collections.sort(list);
        long[] ids = new long[list.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = list.get(i);
        }
        return ids;
    }

    static String countLabel(int count) {
        return count + " selected";
    }

    static String question(int count) {
        return "Delete " + count + (count == 1 ? " message?" : " messages?");
    }
}
