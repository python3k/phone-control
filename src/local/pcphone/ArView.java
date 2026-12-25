package local.pcphone;

import java.util.Collections;
import java.util.Map;

// One AR frame as the overlay needs it: the camera pose and model of the picture shown, its upright turn, whether
// ARCore tracks, and where every anchored object is now (centre, right edge, bottom edge: 9 floats, world space).
final class ArView {

    final float[] pose;
    final ArCameraModel model;
    final int turn;
    final int deviceTurn;
    final boolean tracking;
    final Map<Long, float[]> anchors;

    ArView(float[] pose, ArCameraModel model, int turn, int deviceTurn, boolean tracking, Map<Long, float[]> anchors) {
        this.pose = pose;
        this.model = model;
        this.turn = turn;
        this.deviceTurn = deviceTurn;
        this.tracking = tracking;
        this.anchors = Collections.unmodifiableMap(anchors);
    }
}
