package local.pcphone;

final class PaneFoldRule {

    static final float KEYBOARD_SHARE = 0.15f;

    private PaneFoldRule() {
    }

    static int expandedHeight(int pageHeight) {
        return Math.max(0, pageHeight / 2);
    }

    // Half the page plus what the header gave up above the pane, so the pane's bottom stays at half the page.
    static int expandedHeight(int pageHeight, int headerFreed) {
        return pageHeight <= 0 ? 0 : Math.max(0, pageHeight / 2 + headerFreed);
    }

    static int shownHeight(int expandedHeight, float shown) {
        return Math.round(expandedHeight * Math.max(0f, Math.min(1f, shown)));
    }

    // Below API 30 the keyboard is seen only as a part of the window that is no longer visible.
    static boolean keyboardByVisibleFrame(int windowHeight, int visibleHeight) {
        return windowHeight > 0 && windowHeight - visibleHeight > windowHeight * KEYBOARD_SHARE;
    }

    // Shrinks the gaps, never the buttons, so the column fits in the pane.
    static int buttonGap(int paneHeight, int buttons, int buttonSize, int widestGap) {
        int room = paneHeight - buttons * buttonSize;
        return Math.max(0, Math.min(widestGap, room / (buttons + 1)));
    }

    // One column whenever it can: when the full-size buttons do not fit one above the other, they shrink, down to the
    // smallest size, before any button wraps into a second column; when even that does not fit, they stay full size.
    static int buttonSize(int paneHeight, int buttons, int largest, int smallest, int narrowestGap) {
        if (buttons <= 0 || rows(paneHeight, buttons, largest, narrowestGap) >= buttons) {
            return largest;
        }
        int shrunk = (paneHeight - (buttons + 1) * narrowestGap) / buttons;
        return shrunk >= smallest ? Math.min(largest, shrunk) : largest;
    }

    // How many buttons fit one above the other with at least the narrowest gap; at least one.
    static int rows(int paneHeight, int buttons, int buttonSize, int narrowestGap) {
        int fit = (paneHeight - narrowestGap) / (buttonSize + narrowestGap);
        return Math.max(1, Math.min(Math.max(1, buttons), fit));
    }

    static int columns(int buttons, int rows) {
        return Math.max(1, (buttons + rows - 1) / Math.max(1, rows));
    }
}
