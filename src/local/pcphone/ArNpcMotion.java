package local.pcphone;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

// Steps each placed animated NPC once per AR frame, on the AR thread (the thread that draws it, as NpcView's GL thread
// is for the full-screen view): the animator's view (figure frame to glTF, the direction to the phone's camera for
// look-at camera, ArNpcMath) and the time since its own last step, at most MAX_STEP_SECONDS (after a pause the motion
// goes on, it does not jump). Its commands, the controls' drags and the AI's lines run at the start of the step
// (NpcAnimator.submit). Plain Java.
final class ArNpcMotion {

    static final double MAX_STEP_SECONDS = 0.1;

    private final Map<NpcActor, Long> last = new HashMap<>();

    // nowNanos: a monotonic clock.
    void step(NpcActor actor, float[] place, float[] cameraPose, long nowNanos) {
        Long before = last.put(actor, nowNanos);
        double seconds = before == null ? 0 : Math.max(0, Math.min(MAX_STEP_SECONDS, (nowNanos - before) / 1e9));
        actor.animator.view(actor.figureToGlb, ArNpcMath.cameraGlb(place, actor.fit.matrix, cameraPose));
        actor.animator.step(seconds);
    }

    // Forgets the actors no longer placed or shown.
    void keepOnly(Set<NpcActor> kept) {
        Iterator<NpcActor> each = last.keySet().iterator();
        while (each.hasNext()) {
            if (!kept.contains(each.next())) {
                each.remove();
            }
        }
    }

    int stepping() {
        return last.size();
    }
}
