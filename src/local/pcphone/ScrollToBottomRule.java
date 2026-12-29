package local.pcphone;

final class ScrollToBottomRule {

    static final int AT_BOTTOM_TOLERANCE_DP = 48;

    private ScrollToBottomRule() {
    }

    static boolean awayFromBottom(int scrollY, int viewportHeight, int contentHeight, int tolerancePx) {
        return contentHeight - viewportHeight - scrollY > tolerancePx;
    }

    // After the user's own submit the chat follows the bottom until their message is in it, whatever redraws come first.
    static final long SUBMIT_FOLLOW_MS = 10000;
    static final long NOT_SUBMITTED = -1;

    static boolean followingSubmit(long newestUserIdAtSubmit, long submittedAtMs, long now) {
        return newestUserIdAtSubmit != NOT_SUBMITTED && now - submittedAtMs < SUBMIT_FOLLOW_MS;
    }

    static boolean submitLanded(long newestUserIdAtSubmit, long newestUserIdNow) {
        return newestUserIdNow > newestUserIdAtSubmit;
    }

    static boolean unseenArrived(boolean readingHistory, int seenCount, int messageCount) {
        return readingHistory && messageCount > seenCount;
    }
}
