package local.pcphone;

// Pinch zoom for the chat camera pane: two fingers set the zoom between MIN and MAX; a touch that ever had two fingers
// is a pinch, never a tap or a long press. Outside AR the zoom goes to the camera (Camera2 zoom); in AR, where ARCore
// owns a fixed lens, the picture and everything drawn on it are scaled around the pane's centre.
final class PaneZoom {

    static final float MIN = 1f;
    static final float MAX = 4f;

    private float zoom = MIN;
    private float startSpan;
    private float startZoom = MIN;
    private boolean pinching;
    private boolean pinched;

    float zoom() {
        return zoom;
    }

    // The first finger of a new touch.
    void fingerDown() {
        pinched = false;
        pinching = false;
    }

    // A second finger, with the distance between the two.
    void pinchStart(float span) {
        pinched = true;
        pinching = span > 0;
        startSpan = span;
        startZoom = zoom;
    }

    // A second finger whose pinch goes elsewhere (a figure being placed): still never a tap, but no zoom.
    void pinchElsewhere() {
        pinched = true;
        pinching = false;
    }

    // true when the zoom changed
    boolean pinchMove(float span) {
        if (!pinching || span <= 0) {
            return false;
        }
        float next = clamp(startZoom * span / startSpan);
        boolean changed = next != zoom;
        zoom = next;
        return changed;
    }

    void pinchEnd() {
        pinching = false;
    }

    // True when the current touch had two fingers at some point: its lift is then neither a tap nor a long press.
    boolean pinched() {
        return pinched;
    }

    // true when it was zoomed
    boolean reset() {
        boolean was = zoom != MIN;
        zoom = MIN;
        pinching = false;
        return was;
    }

    static float clamp(float wanted) {
        return Float.isNaN(wanted) ? MIN : Math.max(MIN, Math.min(MAX, wanted));
    }

    static String label(float zoom) {
        return String.format(java.util.Locale.ROOT, "%.1fx", zoom);
    }

    // The Camera2 zoom ratio: the lens's own zoom (tele) times the pinch, within what the camera allows.
    static float cameraRatio(float lensZoom, float pinch, float cameraMax) {
        float wanted = lensZoom * clamp(pinch);
        return Math.max(1f, Math.min(Math.max(lensZoom, cameraMax), wanted));
    }

    // Before API 30: the centred crop of the active array (left, top, width, height) that zooms by the ratio.
    static int[] cropRegion(int arrayWidth, int arrayHeight, float ratio) {
        float safe = Math.max(1f, ratio);
        int width = Math.round(arrayWidth / safe);
        int height = Math.round(arrayHeight / safe);
        return new int[] {(arrayWidth - width) / 2, (arrayHeight - height) / 2, width, height};
    }
}
