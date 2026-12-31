package local.pcphone;

import java.util.HashMap;
import java.util.Map;

// The undo, redo and reset of the AR figures' adjustments, one history per placed figure (FigureHistory of
// FigurePose): every move (tap or whole drag), pinch and twist together, turn and mirror flip is one step, kept as the
// pose the figure had before it. Reset goes back to the pose the figure had when it was first placed (its origin), as
// a step of its own, so it can be undone too. A figure's history and origin go with the figure. Pure logic, main
// thread only; nothing is written to disk.
final class FigureEdits {

    static final long NONE = 0;

    private final Map<Long, FigureHistory<FigurePose>> histories = new HashMap<>();
    private final Map<Long, FigurePose> origins = new HashMap<>();
    private long openId = NONE;
    private FigurePose openBefore;

    // A figure was placed: this pose is what reset goes back to; it starts with nothing to undo or redo.
    void added(long id, FigurePose origin) {
        origins.put(id, origin);
        histories.put(id, new FigureHistory<FigurePose>());
        if (openId == id) {
            drop();
        }
    }

    void forget(long id) {
        origins.remove(id);
        histories.remove(id);
        if (openId == id) {
            drop();
        }
    }

    void clear() {
        origins.clear();
        histories.clear();
        drop();
    }

    boolean known(long id) {
        return origins.containsKey(id);
    }

    // The figure an adjustment is under way for (begin without end), or NONE.
    long openId() {
        return openId;
    }

    // An adjustment of figure id begins; now is its pose before it. A second begin for the same figure before end keeps
    // the first pose, so a gesture of many small changes is one step. The caller ends an open step of another figure
    // first.
    void begin(long id, FigurePose now) {
        if (!known(id) || (openBefore != null && openId == id)) {
            return;
        }
        openId = id;
        openBefore = now;
    }

    // The adjustment is over; now is the figure's pose after it (null when it is gone). True when it changed the
    // figure: one undo step, and the redo steps are dropped.
    boolean end(FigurePose now) {
        FigurePose before = openBefore;
        long id = openId;
        drop();
        if (before == null || now == null || !known(id) || before.sameAs(now)) {
            return false;
        }
        histories.get(id).record(before);
        return true;
    }

    boolean canUndo(long id) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history != null && history.canUndo();
    }

    boolean canRedo(long id) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history != null && history.canRedo();
    }

    // True when the figure stands otherwise than when it was placed.
    boolean canReset(long id, FigurePose now) {
        FigurePose origin = origins.get(id);
        return origin != null && !origin.sameAs(now);
    }

    int undoSteps(long id) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history == null ? 0 : history.undoSteps();
    }

    int redoSteps(long id) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history == null ? 0 : history.redoSteps();
    }

    // The pose one step back, or null when there is none; now becomes the first redo step.
    FigurePose undo(long id, FigurePose now) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history == null ? null : history.undo(now);
    }

    // The pose one step forward, or null when there is none; now becomes an undo step again.
    FigurePose redo(long id, FigurePose now) {
        FigureHistory<FigurePose> history = histories.get(id);
        return history == null ? null : history.redo(now);
    }

    // The pose the figure was placed with, recorded as a step (now is the undo step), or null when it already
    // stands so or is not known.
    FigurePose reset(long id, FigurePose now) {
        if (!canReset(id, now)) {
            return null;
        }
        histories.get(id).record(now);
        return origins.get(id);
    }

    private void drop() {
        openId = NONE;
        openBefore = null;
    }
}
