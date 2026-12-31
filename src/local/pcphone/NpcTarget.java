package local.pcphone;

// An animated NPC that the npc commands and the user's controls steer, whatever view draws it: the full-screen viewer
// (NpcView) or the selected figure in the AR camera view (ArNpcHost). The animator owns the state; a target only says
// which view draws it, wakes that drawing so work handed to the animator runs, names its model (the key of its saved
// poses) and says whether Undo, Redo and Reset belong to the pose (the viewer always; AR only in Pose mode, in Camera
// mode they move the figure's placement, NpcStage). Plain Java.
interface NpcTarget {

    String VIEWER = "viewer";
    String AR = "ar";

    // VIEWER or AR.
    String view();

    // The NPC's animator, null while it loads.
    NpcAnimator animator();

    // Draw again soon, so work handed to the animator (NpcAnimator.submit) runs.
    void wake();

    // The model's key: the GLB's SHA-256 (a chat 3D file's name, or the AR file's own), for state and saved poses.
    String model();

    String label();

    // Undo, Redo and Reset act on the pose now (else on something of the view itself).
    boolean posesOwnEdits();
}
