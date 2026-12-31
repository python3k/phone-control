package local.pcphone;

import java.util.ArrayDeque;
import java.util.Deque;

// One linear undo/redo history (of one figure's poses, FigureEdits): undo steps back, redo steps forward again, and
// a new step after an undo drops every redo step from that point on. At most MAX_STEPS undo steps are kept; the oldest
// goes first.
final class FigureHistory<T> {

    static final int MAX_STEPS = 100;

    private final Deque<T> undo = new ArrayDeque<>();
    private final Deque<T> redo = new ArrayDeque<>();

    // The state as it was before a new action.
    void record(T before) {
        undo.push(before);
        redo.clear();
        while (undo.size() > MAX_STEPS) {
            undo.removeLast();
        }
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    int undoSteps() {
        return undo.size();
    }

    int redoSteps() {
        return redo.size();
    }

    // The state one step back, or null when there is none; now becomes the first redo step.
    T undo(T now) {
        if (undo.isEmpty()) {
            return null;
        }
        redo.push(now);
        return undo.pop();
    }

    // The state one step forward, or null when there is none; now becomes the first undo step again.
    T redo(T now) {
        if (redo.isEmpty()) {
            return null;
        }
        undo.push(now);
        return redo.pop();
    }

    void clear() {
        undo.clear();
        redo.clear();
    }
}
