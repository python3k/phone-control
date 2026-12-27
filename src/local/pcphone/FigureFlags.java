package local.pcphone;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// A set of placed figures with one flag on (NpcStage keeps one for hidden figures, the eye on a thumbnail, and one for
// mirrored 2D figures, the mirror handle). A hidden figure keeps its place, height, lean and turn, and its background
// work goes on, but it is not drawn, not grabbed by a gesture, not outlined or made adjustable, and not counted for
// occlusion. Kept only while the figures are, so never on disk. The main thread changes it; any thread reads hasNow().
final class FigureFlags {

    private final Set<Long> flagged = new HashSet<>();
    private volatile Set<Long> published = Collections.emptySet();

    // Main thread.
    boolean has(long id) {
        return flagged.contains(id);
    }

    // Any thread (the AR and drawing threads): the state as last published.
    boolean hasNow(long id) {
        return published.contains(id);
    }

    // True when the state changed.
    boolean set(long id, boolean on) {
        boolean changed = on ? flagged.add(id) : flagged.remove(id);
        if (changed) {
            publish();
        }
        return changed;
    }

    // Figures that are gone lose their flag, so a figure always starts with it off.
    void keepOnly(Collection<Long> ids) {
        if (flagged.retainAll(new HashSet<>(ids))) {
            publish();
        }
    }

    // The flagged ones among ids, in their order, comma separated ("2,5"); empty when none.
    String text(List<Long> ids) {
        StringBuilder text = new StringBuilder();
        for (Long id : ids) {
            if (flagged.contains(id)) {
                text.append(text.length() == 0 ? "" : ",").append(id);
            }
        }
        return text.toString();
    }

    private void publish() {
        published = Collections.unmodifiableSet(new HashSet<>(flagged));
    }
}
