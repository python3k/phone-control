package local.pcphone;

// One object known in this session: what it is, and where it was seen. Kept in memory only, never on disk.
// seenFrom, distanceM and worldPosition stay null in P1 (stationary, 3DoF); a GPS or ARCore placement fills them
// (a capture position per sighting, a distance estimate, a position triangulated from two sightings).
final class VisionObject {

    final long id;
    String label;
    final boolean text;
    String original;
    String translation;
    String detail;
    Sighting sighting;
    int sightings;
    long lastSeenMs;
    GeoFix seenFrom;
    Double distanceM;
    double[] worldPosition;

    VisionObject(long id, String label, boolean text, Sighting sighting, long seenMs) {
        this.id = id;
        this.label = label;
        this.text = text;
        this.sighting = sighting;
        this.sightings = 1;
        this.lastSeenMs = seenMs;
    }

    // What the overlay writes: the label, or for text the original words.
    String shownName() {
        return text && original != null ? original : label;
    }

    boolean needsTranslation() {
        return text && original != null && translation == null;
    }
}
