package local.pcphone;

// The eraser's Undo: what was removed last, offered for WINDOW_MS; taking it ends the offer.
final class FigureUndo<T> {

    static final long WINDOW_MS = 5000;

    private T removed;
    private long removedAtMs;

    void offer(T what, long nowMs) {
        removed = what;
        removedAtMs = nowMs;
    }

    boolean available(long nowMs) {
        return removed != null && nowMs - removedAtMs < WINDOW_MS;
    }

    // The removed thing while the window is open, else null; either way the offer ends.
    T take(long nowMs) {
        T what = available(nowMs) ? removed : null;
        clear();
        return what;
    }

    void clear() {
        removed = null;
    }
}
