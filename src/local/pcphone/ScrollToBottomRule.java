package local.pcphone;

final class ScrollToBottomRule {

    static final int AT_BOTTOM_TOLERANCE_DP = 48;

    private ScrollToBottomRule() {
    }

    static boolean awayFromBottom(int scrollY, int viewportHeight, int contentHeight, int tolerancePx) {
        return contentHeight - viewportHeight - scrollY > tolerancePx;
    }

    static boolean unseenArrived(boolean readingHistory, int seenCount, int messageCount) {
        return readingHistory && messageCount > seenCount;
    }
}
