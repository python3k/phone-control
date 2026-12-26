package local.pcphone;

// Whether the chat camera pane fills the whole screen. Only a shown pane can; the page leaves it on its own when the
// camera goes, the conversation changes, the keyboard shows or the page closes. Back leaves it before anything else.
final class PaneFullscreen {

    enum Leave { BUTTON, BACK, CAMERA_OFF, CONVERSATION_CHANGED, KEYBOARD, PAGE_CLOSED }

    static volatile boolean shown;

    private boolean on;

    boolean on() {
        return on;
    }

    // True when the state changed.
    boolean toggle(boolean paneShown) {
        return set(!on && paneShown);
    }

    boolean leave(Leave why) {
        return set(false);
    }

    // True when Back was used to leave full screen, so it must not also move the page away.
    boolean backTaken() {
        return leave(Leave.BACK);
    }

    // No conversation before and none after is no change.
    static boolean conversationChanged(String shownId, String nextId) {
        return shownId == null ? nextId != null : !shownId.equals(nextId);
    }

    static String reason(Leave why) {
        return why.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private boolean set(boolean next) {
        if (next == on) {
            return false;
        }
        on = next;
        shown = next;
        return true;
    }
}
