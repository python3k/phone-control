package local.pcphone;

// One touch on the camera picture while a figure is being placed: once the finger has gone past the touch slop, it
// drags the placing dot, and the figure's feet stand on the point under the finger, wherever the touch started. A
// second finger ends the drag for the rest of the touch, so a pinch never turns into a drag.
final class FigureDrag {

    private boolean armed;
    private boolean dragging;
    private boolean pinchSeen;
    private float downX;
    private float downY;

    // placing: a figure is being placed, so this touch may drag it
    void down(float x, float y, boolean placing) {
        armed = placing;
        dragging = false;
        pinchSeen = false;
        downX = x;
        downY = y;
    }

    // true when this one-finger move drags the figure
    boolean move(float x, float y, float slop) {
        if (!armed || pinchSeen) {
            return false;
        }
        if (!dragging && Math.hypot(x - downX, y - downY) > slop) {
            dragging = true;
        }
        return dragging;
    }

    // true when a drag was running and ends here
    boolean secondFinger() {
        pinchSeen = true;
        return end();
    }

    // true when a drag ended: the lift is then neither a tap nor a long press
    boolean end() {
        boolean was = dragging;
        dragging = false;
        armed = false;
        return was;
    }

    boolean dragging() {
        return dragging;
    }

    // The feet go exactly under the finger, kept inside the picture.
    static double[] feetFor(double fingerAcross, double fingerDown) {
        return new double[] {clampShare(fingerAcross), clampShare(fingerDown)};
    }

    private static double clampShare(double share) {
        return Math.max(0, Math.min(1, share));
    }
}
