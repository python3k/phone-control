package local.pcphone;

// Which way a 3D figure is seen in the full-screen viewer: azimuth (degrees, MeshRaster's angle: dragging left turns
// it the way the ring of a view set turns), elevation (+ from above, between -180 and 180: as the azimuth it goes round
// without a stop, past straight above the figure is seen from the far side upside down, user 2026-12-31; the views
// turn by the matrix of azimuth then elevation, so the picture's up turns on smoothly over the poles) and
// zoom (1 to MOST_ZOOM times the fitted size) and roll (degrees clockwise on the screen, about the axis pointing at the
// viewer, after azimuth and elevation: a two-finger twist banks it). Also how large a frame is drawn: small while the
// finger moves, so the processor keeps up, and as large as shown (within FULL_MAX_PX) once it stops.
// The pan (panX, panY, screen pixels) moves the drawn frame after the roll, so a pinch zooms about the point between the
// fingers and the fingers carry it along, as in the picture viewer (ImageViewer.ZoomView). The turn itself stays about
// the figure's own vertical axis: MeshRaster turns about the centre of its frame, and the frame keeps no depth to turn
// about a picked point.
final class ModelTurn {

    static final float MOST_ZOOM = 4f;
    static final int MOVING_PX = 400;
    static final int FULL_MAX_PX = 900;
    static final double TWIST_DEAD_ZONE = 3;
    static final float DOUBLE_TAP_ZOOM = 3f;

    double azimuth;
    double elevation;
    float zoom = 1f;
    double roll;
    float panX;
    float panY;
    private float panMidX;
    private float panMidY;
    private double lastTwist;
    private double heldTwist;
    private boolean twisting;

    // A finger comes down for a drag: sideways turns go about the figure's axis that stands upright on the screen now.
    void grip() {
        axis = -1;
    }

    // A drag of dx, dy pixels on a picture of width x height: one sweep across is a full turn, one from top to
    // bottom half a turn over the top; both go round on and on. Sideways the figure turns level as it is seen, the side
    // near the viewer with the finger (user, 2027-01-01): standing about its own vertical, seen from far above or below,
    // or banked onto its side, about the axis of the figure that stands upright on the screen. A bank eases out with it.
    void drag(float dx, float dy, int width, int height) {
        double across = width > 0 ? 360.0 * dx / width : 0;
        double down = height > 0 ? 180.0 * dy / height : 0;
        if (axis < 0) {
            axis = uprightAxis();
        }
        if (axis == 1 && roll == 0) {
            azimuth = wrap(azimuth + (Math.abs(elevation) > 90 ? across : -across));
            elevation = signed(elevation + down);
            return;
        }
        double[] m = seen(azimuth, elevation, roll);
        double[] up = {m[axis], m[3 + axis], m[6 + axis]};
        double way = up[1] >= 0 ? 1 : -1;
        m = times(about(axis, way * across), m, true);
        // The axis's lean from the screen's vertical, righted by as much as the finger goes across.
        double lean = Math.toDegrees(Math.atan2(way * up[0], way * up[1]));
        double righted = Math.max(-Math.abs(across), Math.min(Math.abs(across), lean));
        m = times(about(2, righted), m, false);
        m = times(about(0, down), m, false);
        set(m);
    }

    // The figure's axis (0 its left, 1 up, 2 front) a sideways drag turns it about: its own vertical unless that points
    // nearly at the viewer (within NEAR_POLE) or lies across the screen; then the one nearest the screen's vertical.
    private int uprightAxis() {
        double[] m = seen(azimuth, elevation, roll);
        double across = Math.hypot(m[1], m[4]);
        if (across > Math.sin(Math.toRadians(NEAR_POLE)) && Math.abs(m[4]) >= Math.abs(m[1])) {
            return 1;
        }
        int best = 1;
        for (int k = 0; k < 3; k++) {
            best = Math.abs(m[3 + k]) > Math.abs(m[3 + best]) ? k : best;
        }
        return best;
    }

    static final double NEAR_POLE = 30;
    private int axis = -1;

    // The figure's axes (columns: left, up, front) as seen: rows right, up, towards the viewer.
    static double[] seen(double azimuth, double elevation, double roll) {
        return times(about(2, -roll), times(about(0, elevation), about(1, -azimuth), false), false);
    }

    // A turn by degrees about one axis (right-handed), by rows.
    private static double[] about(int axis, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        return axis == 0 ? new double[] {1, 0, 0, 0, c, -s, 0, s, c}
            : axis == 1 ? new double[] {c, 0, s, 0, 1, 0, -s, 0, c} : new double[] {c, -s, 0, s, c, 0, 0, 0, 1};
    }

    // turn * m, or with own m * turn (a turn about one of the figure's own axes).
    private static double[] times(double[] turn, double[] m, boolean own) {
        double[] a = own ? m : turn;
        double[] b = own ? turn : m;
        double[] out = new double[9];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                out[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c];
            }
        }
        return out;
    }

    // The azimuth, elevation and roll that show this turn; of the two ways to say it, the one nearer the present.
    private void set(double[] m) {
        double e = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, m[7]))));
        double a = Math.toDegrees(Math.atan2(m[6], m[8]));
        double r = Math.toDegrees(Math.atan2(m[1], m[4]));
        if (Math.hypot(m[6], m[8]) < 1e-6) {
            // Straight above or below: azimuth and roll are one turn; the azimuth stays.
            a = azimuth;
            r = Math.toDegrees(Math.atan2(-m[3], m[0])) + (e > 0 ? -a : a);
        }
        boolean far = Math.abs(elevation) > 90;
        azimuth = wrap(far ? a + 180 : a);
        elevation = signed(far ? 180 - e : e);
        roll = wrap(far ? r + 180 : r);
        if (Math.abs(signed(roll)) < 1e-6) {
            roll = 0;
        }
    }

    void pinch(float factor) {
        zoom = ViewSet.clampZoom(zoom * factor, MOST_ZOOM);
    }

    // A pinch by factor about the focus (fx, fy) on a view centred at (cx, cy): the point under the focus stays where it
    // is. The frame is drawn at centre + pan + zoom * (its own point), so for an applied zoom change k the point stays
    // put when pan becomes k * pan + (1 - k) * (focus - centre).
    void zoomAt(float factor, float fx, float fy, float cx, float cy) {
        float before = zoom;
        pinch(factor);
        float applied = zoom / before;
        panX = applied * panX + (1 - applied) * (fx - cx);
        panY = applied * panY + (1 - applied) * (fy - cy);
    }

    // The fingers moved by dx, dy pixels: the figure goes with them.
    void pan(float dx, float dy) {
        panX += dx;
        panY += dy;
    }

    // Two fingers came down or one lifted (midX, midY: between the first two): the pan follows from here.
    void panFrom(float midX, float midY) {
        panMidX = midX;
        panMidY = midY;
    }

    // Two fingers moved, the point between them now at (midX, midY): the figure goes with them, whether or not the
    // fingers also pinch or twist (a parallel slide pans; the pinch detector alone never starts for it).
    void panTo(float midX, float midY) {
        pan(midX - panMidX, midY - panMidY);
        panMidX = midX;
        panMidY = midY;
    }

    // Back to the first view: upright, from the front, level, fitted size, centred (the NPC view's reset in Camera mode).
    void reset() {
        azimuth = 0;
        elevation = 0;
        roll = 0;
        axis = -1;
        resetZoom();
        twisting = false;
        heldTwist = 0;
    }

    // Back to the fitted size, centred (a double tap while zoomed in). The turn and the bank stay.
    void resetZoom() {
        zoom = 1f;
        panX = 0;
        panY = 0;
    }

    // The frame banked by degrees about the focus (fx, fy) instead of about its own centre, so the point between the
    // twisting fingers stays put: pan becomes focus - centre + R(degrees) * (centre + pan - focus).
    void bankAbout(double degrees, float fx, float fy, float cx, float cy) {
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double vx = cx + panX - fx;
        double vy = cy + panY - fy;
        panX = (float) (fx - cx + vx * cos - vy * sin);
        panY = (float) (fy - cy + vx * sin + vy * cos);
    }

    // Keeps the figure on the screen, measured along the frame's own (banked) sides: its centre may go up to the view's
    // edge (so two fingers can move a figure that fits, user 2026-12-31), and a side larger than the view may in
    // addition go as far as leaves no gap at either edge (as ImageViewer.ZoomView.keepInView). shownWidth and
    // shownHeight are the frame's size as drawn, zoom included.
    void keepInView(float shownWidth, float shownHeight, int width, int height) {
        double radians = Math.toRadians(roll);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double alongX = panX * cos + panY * sin;
        double alongY = -panX * sin + panY * cos;
        double limitX = Math.max(width / 2.0, (shownWidth - width) / 2.0);
        double limitY = Math.max(height / 2.0, (shownHeight - height) / 2.0);
        alongX = Math.max(-limitX, Math.min(limitX, alongX));
        alongY = Math.max(-limitY, Math.min(limitY, alongY));
        panX = (float) (alongX * cos - alongY * sin);
        panY = (float) (alongX * sin + alongY * cos);
    }

    // Two fingers are down, the line from the first to the second at pointerAngle (degrees, screen coordinates).
    void twistFrom(double pointerAngle) {
        lastTwist = pointerAngle;
        heldTwist = 0;
        twisting = false;
    }

    // The line between the fingers now at pointerAngle: the roll follows it once it has turned past the dead zone,
    // so a pinch alone does not wobble. True when the roll changed.
    boolean twistTo(double pointerAngle) {
        double step = signed(pointerAngle - lastTwist);
        lastTwist = pointerAngle;
        if (!twisting) {
            heldTwist += step;
            twisting = Math.abs(heldTwist) >= TWIST_DEAD_ZONE;
            return false;
        }
        if (step == 0) {
            return false;
        }
        roll = wrap(roll + step);
        return true;
    }

    // As twistTo, and the bank turns about the focus (fx, fy) of a view centred at (cx, cy).
    boolean twistTo(double pointerAngle, float fx, float fy, float cx, float cy) {
        double before = roll;
        if (!twistTo(pointerAngle)) {
            return false;
        }
        bankAbout(signed(roll - before), fx, fy, cx, cy);
        return true;
    }

    // The roll between -180 and 180, as said in the caption.
    double signedRoll() {
        return signed(roll);
    }

    static double pointerAngle(float x0, float y0, float x1, float y1) {
        return Math.toDegrees(Math.atan2(y1 - y0, x1 - x0));
    }

    static double signed(double degrees) {
        double wrapped = wrap(degrees);
        return wrapped > 180 ? wrapped - 360 : wrapped;
    }

    static double wrap(double degrees) {
        double wrapped = degrees % 360;
        return wrapped < 0 ? wrapped + 360 : wrapped;
    }

    // The height to draw a frame at for a picture shown height pixels high.
    static int frameHeight(int shownHeight, float zoom, boolean moving) {
        int wanted = Math.max(1, Math.round(shownHeight * Math.max(1f, zoom)));
        return Math.min(wanted, moving ? MOVING_PX : FULL_MAX_PX);
    }
}
