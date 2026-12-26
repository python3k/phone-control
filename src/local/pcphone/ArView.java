package local.pcphone;

import java.util.Collections;
import java.util.Map;

// One AR frame as the overlay needs it: the camera pose and model of the picture shown, its upright turn, whether
// ARCore tracks, and where every anchored object is now (centre, right edge, bottom edge: 9 floats, world space)
// and where each placed NPC's feet are (3 floats, world space). With GL drawing, turn follows the display rotation.
final class ArView {

    final float[] pose;
    final ArCameraModel model;
    final int turn;
    final int deviceTurn;
    final boolean tracking;
    final Map<Long, float[]> anchors;
    final Map<Long, float[]> npcs;
    // The picture and the figures are drawn by GL (ArGlRenderer); the Canvas overlay then leaves the figures out.
    final boolean gpu;

    ArView(float[] pose, ArCameraModel model, int turn, int deviceTurn, boolean tracking, Map<Long, float[]> anchors, Map<Long, float[]> npcs, boolean gpu) {
        this.pose = pose;
        this.model = model;
        this.turn = turn;
        this.deviceTurn = deviceTurn;
        this.tracking = tracking;
        this.anchors = Collections.unmodifiableMap(anchors);
        this.npcs = Collections.unmodifiableMap(npcs);
        this.gpu = gpu;
    }
}
