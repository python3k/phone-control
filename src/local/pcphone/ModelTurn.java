package local.pcphone;

// Which way a 3D figure is seen in the full-screen viewer: azimuth (degrees, MeshRaster's angle: dragging left turns
// it the way the ring of a view set turns), elevation (+ from above, between MIN_ELEVATION and MAX_ELEVATION) and
// zoom (1 to MOST_ZOOM times the fitted size). Also how large a frame is drawn: small while the finger moves, so the
// processor keeps up, and as large as shown (within FULL_MAX_PX) once it stops.
final class ModelTurn {

    static final double MIN_ELEVATION = -80;
    static final double MAX_ELEVATION = 90;
    static final float MOST_ZOOM = 4f;
    static final int MOVING_PX = 400;
    static final int FULL_MAX_PX = 900;

    double azimuth;
    double elevation;
    float zoom = 1f;

    // A drag of dx, dy pixels on a picture of width x height: one sweep across is a full turn, one from top to
    // bottom half a turn from below towards above.
    void drag(float dx, float dy, int width, int height) {
        if (width > 0) {
            azimuth = wrap(azimuth - 360.0 * dx / width);
        }
        if (height > 0) {
            elevation = clampElevation(elevation + 180.0 * dy / height);
        }
    }

    void pinch(float factor) {
        zoom = ViewSet.clampZoom(zoom * factor, MOST_ZOOM);
    }

    static double wrap(double degrees) {
        double wrapped = degrees % 360;
        return wrapped < 0 ? wrapped + 360 : wrapped;
    }

    static double clampElevation(double degrees) {
        return Math.max(MIN_ELEVATION, Math.min(MAX_ELEVATION, degrees));
    }

    // The height to draw a frame at for a picture shown height pixels high.
    static int frameHeight(int shownHeight, float zoom, boolean moving) {
        int wanted = Math.max(1, Math.round(shownHeight * Math.max(1f, zoom)));
        return Math.min(wanted, moving ? MOVING_PX : FULL_MAX_PX);
    }
}
