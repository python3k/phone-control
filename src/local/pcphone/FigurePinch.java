package local.pcphone;

// A pinch while a figure is being placed sets that figure's height instead of zooming the camera: the height follows
// the ratio of the finger distance to the distance when the second finger came down, between MIN_M and MAX_M.
final class FigurePinch {

    static final double MIN_M = 0.2;
    static final double MAX_M = 5;

    private double startHeight;
    private float startSpan;
    private boolean active;

    void start(double height, float span) {
        startHeight = height;
        startSpan = span;
        active = span > 0;
    }

    boolean active() {
        return active;
    }

    double heightFor(float span) {
        return span > 0 ? clamp(startHeight * span / startSpan) : clamp(startHeight);
    }

    // true when a pinch of the figure ended
    boolean end() {
        boolean was = active;
        active = false;
        return was;
    }

    static double clamp(double metres) {
        return Double.isNaN(metres) ? NpcStage.DEFAULT_HEIGHT_M : Math.max(MIN_M, Math.min(MAX_M, metres));
    }

    static String label(double metres) {
        return String.format(java.util.Locale.ROOT, "%.1f m", metres);
    }
}
