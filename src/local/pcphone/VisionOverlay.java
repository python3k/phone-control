package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// What the overlay shows for the objects in view and the queue's state. Translation on: a text object with an English
// translation is covered by it (T1). Otherwise text and objects get an outline with their name.
final class VisionOverlay {

    static final int MAX_MARKS = 40;

    private VisionOverlay() {
    }

    static List<VisionMark> marks(List<VisionStore.Placed> placed, boolean translationOn, String chip) {
        return marks(placed, translationOn, chip, 0, false);
    }

    static List<VisionMark> marks(List<VisionStore.Placed> placed, boolean translationOn, String chip, int chipDot, boolean dashed) {
        List<VisionMark> marks = new ArrayList<>();
        for (VisionStore.Placed each : placed) {
            if (marks.size() >= MAX_MARKS) {
                break;
            }
            VisionBox box = each.box.clipped();
            if (box == null) {
                continue;
            }
            VisionObject object = each.object;
            if (translationOn && object.text && object.translation != null) {
                marks.add(new VisionMark(VisionMark.Kind.COVER, box, object.translation, 0, dashed));
            } else {
                marks.add(new VisionMark(VisionMark.Kind.OUTLINE, box, object.shownName(), 0, dashed));
            }
        }
        if (chip != null) {
            marks.add(new VisionMark(VisionMark.Kind.CHIP, null, chip, chipDot, false));
        }
        return marks;
    }

    // "🔍 transcribing · 3 waiting (1 photo) · 5 known", "🔍 finishing queue · 1 waiting · 6 known",
    // "⏸ no AI watching · 2 waiting · 6 known", "✓ up to date · 6 known".
    static String chip(boolean busy, int waiting, int photosWaiting, int known, boolean continuous, boolean aiWatching) {
        String knownPart = known + " known";
        if (!busy && waiting == 0) {
            return "\u2713 up to date \u00b7 " + knownPart;
        }
        String waitingPart = waiting == 0 ? "" : " \u00b7 " + waiting + " waiting" + (photosWaiting == 0 ? "" : String.format(Locale.ROOT, " (%d photo%s)", photosWaiting, photosWaiting == 1 ? "" : "s"));
        if (!busy && !aiWatching) {
            return "\u23f8 no AI watching" + waitingPart + " \u00b7 " + knownPart;
        }
        String verb = continuous || waiting == 0 ? "transcribing" : "finishing queue";
        return "\ud83d\udd0d " + verb + waitingPart + " \u00b7 " + knownPart;
    }
}
