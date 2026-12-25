package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// The session's known objects. A result merges in: same_as refines that object; otherwise an object with the same
// label and kind seen in nearly the same direction is the same object, refined; anything else is new. Refining keeps
// the richest (longest) text, translation and detail; the latest sighting replaces the direction and box. In memory
// only: cleared on "vision clear", when the conversation changes and when the app quits.
final class VisionStore {

    static final int MAX_OBJECTS = 200;
    static final double MIN_SAME_DEGREES = 4;
    static final double MAX_SAME_DEGREES = 20;

    static final class Merge {
        int added;
        int updated;
        int ignored;
        // per result object, in order: the known object it became or refined, or 0 when ignored
        final List<Long> objectIds = new ArrayList<>();
    }

    static final class Placed {
        final VisionObject object;
        final VisionBox box;

        Placed(VisionObject object, VisionBox box) {
            this.object = object;
            this.box = box;
        }
    }

    private final Map<Long, VisionObject> objects = new LinkedHashMap<>();
    private long nextId = 1;

    Merge merge(List<VisionResult.Found> found, CapturePose pose, ObjectPlacement placement, long nowMs) {
        Merge merge = new Merge();
        for (VisionResult.Found each : found) {
            Sighting sighting = each.box == null || pose == null ? null : placement.sight(each.box, pose);
            VisionObject known = each.sameAs != VisionResult.NO_SAME_AS ? objects.get(each.sameAs) : null;
            if (known == null && each.sameAs != VisionResult.NO_SAME_AS && sighting == null) {
                merge.ignored++;
                merge.objectIds.add(0L);
                continue;
            }
            if (known == null && sighting != null && each.label != null) {
                known = nearestSame(each, sighting);
            }
            if (known != null) {
                refine(known, each, sighting, pose, each.sameAs == known.id, nowMs);
                merge.updated++;
                merge.objectIds.add(known.id);
            } else if (sighting != null && each.label != null) {
                merge.objectIds.add(add(each, sighting, pose, nowMs).id);
                merge.added++;
            } else {
                merge.ignored++;
                merge.objectIds.add(0L);
            }
        }
        return merge;
    }

    List<Placed> placedIn(CapturePose view, ObjectPlacement placement) {
        List<Placed> placed = new ArrayList<>();
        for (VisionObject object : objects.values()) {
            VisionBox box = placement.place(object.sighting, view);
            if (box != null) {
                placed.add(new Placed(object, box));
            }
        }
        return placed;
    }

    List<VisionObject> needingTranslation() {
        List<VisionObject> texts = new ArrayList<>();
        for (VisionObject object : objects.values()) {
            if (object.needsTranslation()) {
                texts.add(object);
            }
        }
        return texts;
    }

    VisionObject get(long id) {
        return objects.get(id);
    }

    List<VisionObject> all() {
        return Collections.unmodifiableList(new ArrayList<>(objects.values()));
    }

    int size() {
        return objects.size();
    }

    // the oldest known object, or null
    VisionObject first() {
        return objects.isEmpty() ? null : objects.values().iterator().next();
    }

    void clear() {
        objects.clear();
    }

    java.util.Set<Long> ids() {
        return new java.util.HashSet<>(objects.keySet());
    }

    static double sameDegrees(Sighting a, Sighting b) {
        return Math.min(MAX_SAME_DEGREES, Math.max(MIN_SAME_DEGREES, 0.5 * Math.max(a.sizeDegrees(), b.sizeDegrees())));
    }

    private VisionObject nearestSame(VisionResult.Found found, Sighting sighting) {
        VisionObject best = null;
        double bestDegrees = Double.MAX_VALUE;
        String label = plain(found.label);
        for (VisionObject object : objects.values()) {
            if (object.text != found.text || !plain(object.label).equals(label)) {
                continue;
            }
            double degrees = Vectors.angleDegrees(object.sighting.centre, sighting.centre);
            if (degrees <= sameDegrees(object.sighting, sighting) && degrees < bestDegrees) {
                best = object;
                bestDegrees = degrees;
            }
        }
        return best;
    }

    private void refine(VisionObject object, VisionResult.Found found, Sighting sighting, CapturePose pose, boolean named, long nowMs) {
        if (named && found.label != null) {
            object.label = found.label;
        }
        object.original = richer(object.original, found.original);
        object.translation = richer(object.translation, found.translation);
        object.detail = richer(object.detail, found.detail);
        if (sighting != null) {
            object.sighting = sighting;
            object.sightings++;
            object.lastSeenMs = nowMs;
            if (pose != null && pose.position != null) {
                object.seenFrom = pose.position;
            }
        }
    }

    private VisionObject add(VisionResult.Found found, Sighting sighting, CapturePose pose, long nowMs) {
        if (objects.size() >= MAX_OBJECTS) {
            dropLeastRecentlySeen();
        }
        VisionObject object = new VisionObject(nextId++, found.label, found.text, sighting, nowMs);
        object.original = found.original;
        object.translation = found.translation;
        object.detail = found.detail;
        object.seenFrom = pose == null ? null : pose.position;
        objects.put(object.id, object);
        return object;
    }

    private void dropLeastRecentlySeen() {
        VisionObject oldest = null;
        for (VisionObject object : objects.values()) {
            if (oldest == null || object.lastSeenMs < oldest.lastSeenMs) {
                oldest = object;
            }
        }
        if (oldest != null) {
            objects.remove(oldest.id);
        }
    }

    private static String richer(String kept, String offered) {
        if (offered == null) {
            return kept;
        }
        return kept == null || offered.length() > kept.length() ? offered : kept;
    }

    private static String plain(String label) {
        return label == null ? "" : label.trim().toLowerCase(Locale.ROOT);
    }
}
