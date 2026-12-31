package local.pcphone;

// Which animated NPC the npc commands act on: the one in the full-screen viewer (while it is open) or the selected
// animated figure in AR (while there is one). The one the user or the AI used last wins (opening the viewer, touching or
// prompting the AR figure, or npc target ar|viewer); when that one is gone, the other one, when there is one.
// Main thread. Plain Java.
final class NpcTargets {

    static final NpcTargets shared = new NpcTargets();

    private NpcTarget viewer;
    private NpcTarget ar;
    private String preferred = NpcTarget.VIEWER;

    void viewerOpened(NpcTarget target) {
        viewer = target;
        preferred = NpcTarget.VIEWER;
    }

    // True when it was the viewer known.
    boolean viewerClosed(NpcTarget target) {
        if (viewer != target) {
            return false;
        }
        viewer = null;
        return true;
    }

    // The selected animated AR figure, or null when none.
    void ar(NpcTarget target) {
        ar = target;
    }

    // From now on the commands prefer this view (VIEWER or AR); false for another word.
    boolean prefer(String view) {
        if (!NpcTarget.VIEWER.equals(view) && !NpcTarget.AR.equals(view)) {
            return false;
        }
        preferred = view;
        return true;
    }

    String preferred() {
        return preferred;
    }

    NpcTarget of(String view) {
        return NpcTarget.AR.equals(view) ? ar : NpcTarget.VIEWER.equals(view) ? viewer : null;
    }

    // The target the commands act on, or null when no NPC is animated anywhere.
    NpcTarget active() {
        NpcTarget wanted = of(preferred);
        if (wanted != null) {
            return wanted;
        }
        return viewer != null ? viewer : ar;
    }

    // Undo, Redo and Reset go to this target's animator: it has one and its pose owns them now.
    static boolean posesOwnEdits(NpcTarget target) {
        return target != null && target.animator() != null && target.posesOwnEdits();
    }

    // The views that have an NPC now, as "viewer,ar", "viewer", "ar" or "".
    String available() {
        return (viewer != null ? NpcTarget.VIEWER : "") + (viewer != null && ar != null ? "," : "") + (ar != null ? NpcTarget.AR : "");
    }
}
