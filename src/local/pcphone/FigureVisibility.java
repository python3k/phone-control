package local.pcphone;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Which placed figures are hidden (the eye on a thumbnail, or npc hide|show N). A hidden figure keeps its place, height,
// lean and turn, and its background work goes on, but it is not drawn, not grabbed by a gesture, not outlined or made
// adjustable, and not counted for occlusion. Kept only while the figures are, so never on disk. The main thread
// changes it; any thread reads hiddenNow().
final class FigureVisibility {

    private final Set<Long> hidden = new HashSet<>();
    private volatile Set<Long> published = Collections.emptySet();

    // Main thread.
    boolean hidden(long id) {
        return hidden.contains(id);
    }

    // Any thread (the AR and drawing threads): the state as last published.
    boolean hiddenNow(long id) {
        return published.contains(id);
    }

    // True when the state changed.
    boolean set(long id, boolean hide) {
        boolean changed = hide ? hidden.add(id) : hidden.remove(id);
        if (changed) {
            publish();
        }
        return changed;
    }

    // Figures that are gone lose their state, so an id is never hidden before it is shown.
    void keepOnly(Collection<Long> ids) {
        if (hidden.retainAll(new HashSet<>(ids))) {
            publish();
        }
    }

    // The hidden ones among ids, in their order, comma separated ("2,5"); empty when none.
    String text(List<Long> ids) {
        StringBuilder text = new StringBuilder();
        for (Long id : ids) {
            if (hidden.contains(id)) {
                text.append(text.length() == 0 ? "" : ",").append(id);
            }
        }
        return text.toString();
    }

    private void publish() {
        published = Collections.unmodifiableSet(new HashSet<>(hidden));
    }
}
