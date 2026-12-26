package local.pcphone;

// One touch on the camera picture while a figure is being placed: a drag that starts on or near the figure moves it
// once the finger has gone past the touch slop. The figure keeps its offset to the finger, so it does not jump. A
// second finger ends the drag for the rest of the touch, so a pinch never turns into a drag.
final class FigureDrag {

    private boolean grabbed;
    private boolean dragging;
    private boolean pinchSeen;
    private float downX;
    private float downY;
    private double offsetAcross;
    private double offsetDown;

    // feet: the figure's feet in picture shares when the finger came down on or near it, else null.
    void down(float x, float y, double fingerAcross, double fingerDown, double[] feet) {
        grabbed = feet != null;
        dragging = false;
        pinchSeen = false;
        downX = x;
        downY = y;
        offsetAcross = grabbed ? feet[0] - fingerAcross : 0;
        offsetDown = grabbed ? feet[1] - fingerDown : 0;
    }

    // true when this one-finger move drags the figure
    boolean move(float x, float y, float slop) {
        if (!grabbed || pinchSeen) {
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
        grabbed = false;
        return was;
    }

    boolean dragging() {
        return dragging;
    }

    double[] feetFor(double fingerAcross, double fingerDown) {
        return new double[] {clampShare(fingerAcross + offsetAcross), clampShare(fingerDown + offsetDown)};
    }

    private static double clampShare(double share) {
        return Math.max(0, Math.min(1, share));
    }
}
