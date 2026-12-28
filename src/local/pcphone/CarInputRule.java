package local.pcphone;

import java.util.ArrayDeque;
import java.util.Deque;

// What to do when the car microphone delivers only zeros while the car route is held. A recorder restart on the same
// link never cured it in the car (2026-12-28); releasing and retaking the link did. So: one restart, then renegotiate
// the link, at most once a minute and three times in ten minutes; after that fall back to the phone's microphone and
// loudspeaker. Real car input resets it all.
final class CarInputRule {

    static final long RENEGOTIATE_GAP_MS = 60 * 1000;
    static final long WINDOW_MS = 10 * 60 * 1000;
    static final int RENEGOTIATIONS_IN_WINDOW = 3;

    enum Action { RESTART_RECORDER, RENEGOTIATE, FALL_BACK_TO_PHONE }

    private boolean restartedSinceLive;
    private final Deque<Long> renegotiations = new ArrayDeque<>();

    Action onDeadInput(long now) {
        if (!restartedSinceLive) {
            restartedSinceLive = true;
            return Action.RESTART_RECORDER;
        }
        while (!renegotiations.isEmpty() && now - renegotiations.peekFirst() >= WINDOW_MS) {
            renegotiations.removeFirst();
        }
        if (renegotiations.size() >= RENEGOTIATIONS_IN_WINDOW) {
            return Action.FALL_BACK_TO_PHONE;
        }
        if (!renegotiations.isEmpty() && now - renegotiations.peekLast() < RENEGOTIATE_GAP_MS) {
            return Action.RESTART_RECORDER;
        }
        renegotiations.addLast(now);
        return Action.RENEGOTIATE;
    }

    int renegotiationsInWindow() {
        return renegotiations.size();
    }

    void inputLive() {
        restartedSinceLive = false;
        renegotiations.clear();
    }
}
