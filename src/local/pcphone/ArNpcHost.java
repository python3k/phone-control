package local.pcphone;

import java.util.function.BooleanSupplier;

// The selected animated figure in the AR camera pane as the npc commands and the user's controls see it (NpcTarget,
// NpcControls.Host): its animator (NpcActor, stepped and drawn skinned by ArVision on the AR thread), the frame the pane
// drew it in last (ArScreen.npcFrame, for picking body parts on the camera picture), Reset in Camera mode as the pane's
// placement reset (NpcStage.reset), and Undo, Redo and Reset belonging to the pose only while the controls are in Pose
// mode. AR draws every camera frame, so wake has nothing to do. Main thread.
final class ArNpcHost implements NpcControls.Host {

    final long id;
    private final NpcActor actor;
    private final ArScreen screen;
    private final BooleanSupplier posing;
    private final Runnable placementReset;

    ArNpcHost(long id, NpcActor actor, ArScreen screen, BooleanSupplier posing, Runnable placementReset) {
        this.id = id;
        this.actor = actor;
        this.screen = screen;
        this.posing = posing;
        this.placementReset = placementReset;
    }

    // Which placed figure the AR controls act on: the first of the candidates (the adjustable one, the one chosen before,
    // the one placed last) that is animated, placed and shown; 0 when none.
    static long choose(java.util.function.LongPredicate animatedAndShown, long... candidates) {
        for (long candidate : candidates) {
            if (candidate != 0 && animatedAndShown.test(candidate)) {
                return candidate;
            }
        }
        return 0;
    }

    NpcActor actor() {
        return actor;
    }

    @Override
    public String view() {
        return AR;
    }

    @Override
    public NpcAnimator animator() {
        return actor.animator;
    }

    @Override
    public void wake() {
    }

    @Override
    public String model() {
        return actor.key;
    }

    @Override
    public String label() {
        return "AR figure " + id;
    }

    @Override
    public boolean posesOwnEdits() {
        return posing.getAsBoolean();
    }

    @Override
    public NpcScreen screen() {
        return screen.npcFrame(id);
    }

    @Override
    public void resetView() {
        placementReset.run();
    }
}
