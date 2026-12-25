package local.pcphone;

// What an AR frame knew when its picture was queued: the camera pose, the camera model of the CPU image, the upright
// turn of the picture and a copy of the 16-bit depth image (millimetres, null when ARCore had none yet). Kept with the
// queue item and dropped when the item is done.
final class ArCapture {

    final float[] pose;
    final ArCameraModel model;
    final int turn;
    final short[] depth;
    final int depthWidth;
    final int depthHeight;

    ArCapture(float[] pose, ArCameraModel model, int turn, short[] depth, int depthWidth, int depthHeight) {
        this.pose = pose;
        this.model = model;
        this.turn = turn;
        this.depth = depth;
        this.depthWidth = depthWidth;
        this.depthHeight = depthHeight;
    }

    ArCapture withTurn(int otherTurn) {
        return new ArCapture(pose, model, otherTurn, depth, depthWidth, depthHeight);
    }
}
