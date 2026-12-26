package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// What the AR anchors must do to go from one scene to another, by figure id and feet point: removed ids lose their
// anchor; anchored ids are new or stand at another point (a different feet array) and get a new anchor there.
final class AnchorDiff {

    final List<Long> removed = new ArrayList<>();
    final List<Long> anchored = new ArrayList<>();

    static AnchorDiff between(Map<Long, float[]> before, Map<Long, float[]> after) {
        AnchorDiff diff = new AnchorDiff();
        for (Long id : before.keySet()) {
            if (!after.containsKey(id)) {
                diff.removed.add(id);
            }
        }
        for (Map.Entry<Long, float[]> entry : after.entrySet()) {
            if (before.get(entry.getKey()) != entry.getValue()) {
                diff.anchored.add(entry.getKey());
            }
        }
        return diff;
    }
}
