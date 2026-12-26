package local.pcphone;

// One cut-out picture of a visual hull build (HullCarver), without Android types: its pixels (ARGB), the direction it
// was taken from and where the figure's frame lands in it. Views are orthographic, in the frame MeshRaster draws
// (+y up, facing -z, the turning axis at x = z = 0, the feet at y = 0, height about 1): a point projects to u (right in
// the picture) and v (up), then to the pixel (offsetX + u * scale, offsetY - v * scale). Angle 0 is the front, a
// positive azimuth the camera moved counterclockwise seen from above, a positive elevation the camera above.
final class HullView {

    static final int SOLID_ALPHA = ViewFrame.SOLID_ALPHA;
    static final double LEVEL_DEGREES = 0.5;

    final double azimuthDegrees;
    final double elevationDegrees;
    final int width;
    final int height;
    final int[] argb;
    double scale;
    double offsetX;
    double offsetY;
    double reach;
    private final double cosTurn;
    private final double sinTurn;
    private final double cosTilt;
    private final double sinTilt;
    private boolean[] inside;

    HullView(int[] argb, int width, int height, double azimuthDegrees, double elevationDegrees) {
        this.argb = argb;
        this.width = width;
        this.height = height;
        this.azimuthDegrees = azimuthDegrees;
        this.elevationDegrees = elevationDegrees;
        double turn = Math.toRadians(-azimuthDegrees);
        cosTurn = Math.cos(turn);
        sinTurn = Math.sin(turn);
        double tilt = Math.toRadians(elevationDegrees);
        cosTilt = Math.cos(tilt);
        sinTilt = Math.sin(tilt);
    }

    boolean level() {
        return Math.abs(elevationDegrees) < LEVEL_DEGREES;
    }

    double u(double x, double z) {
        return -x * cosTurn - z * sinTurn;
    }

    // How far toward the camera a point is, seen level from this azimuth.
    double toward(double x, double z) {
        return x * sinTurn - z * cosTurn;
    }

    double v(double y, double toward) {
        return y * cosTilt - toward * sinTilt;
    }

    // Larger is nearer the camera.
    double depth(double y, double toward) {
        return toward * cosTilt + y * sinTilt;
    }

    // The unit direction from the figure toward this view's camera.
    double[] towardCamera() {
        return new double[] {sinTurn * cosTilt, sinTilt, -cosTurn * cosTilt};
    }

    double pixelX(double u) {
        return offsetX + u * scale;
    }

    double pixelY(double v) {
        return offsetY - v * scale;
    }

    int alphaAt(int x, int y) {
        return x < 0 || y < 0 || x >= width || y >= height ? 0 : argb[y * width + x] >>> 24;
    }

    // Level views: height 1 is the figure's opaque height, the feet row is v = 0 and the alpha-weighted centre column
    // the turning axis (as ViewFrame lines up the views); reach is the widest half of the figure across it. False when
    // the picture has nothing opaque.
    boolean placeByFrame() {
        ViewFrame.Extent extent = ViewFrame.measure(alphas(), width, height);
        if (extent == null) {
            return false;
        }
        scale = extent.height();
        offsetX = extent.centreX;
        offsetY = extent.bottom;
        reach = Math.max(extent.centreX - extent.left, extent.right - extent.centreX) / scale;
        return true;
    }

    // Other views: the opaque box is fitted onto the given box {uMin, uMax, vMin, vMax} of the hull carved so far.
    boolean placeByBox(double[] box) {
        ViewFrame.Extent extent = ViewFrame.measure(alphas(), width, height);
        if (extent == null || box == null || !(box[1] > box[0]) || !(box[3] > box[2])) {
            return false;
        }
        double across = (extent.right - extent.left) / (box[1] - box[0]);
        double up = (extent.bottom - extent.top) / (box[3] - box[2]);
        scale = Math.sqrt(across * up);
        offsetX = (extent.left + extent.right) / 2.0 - (box[0] + box[1]) / 2 * scale;
        offsetY = (extent.top + extent.bottom) / 2.0 + (box[2] + box[3]) / 2 * scale;
        return true;
    }

    // The silhouette grown by marginPx pixels (square), so a point a little outside still counts as inside: AI views
    // drift by a pixel or two.
    void grow(int marginPx) {
        boolean[] solid = new boolean[width * height];
        for (int i = 0; i < solid.length; i++) {
            solid[i] = argb[i] >>> 24 >= SOLID_ALPHA;
        }
        inside = HullMath.dilate(solid, width, height, Math.max(0, marginPx));
    }

    boolean insideAt(double px, double py) {
        int x = (int) Math.floor(px);
        int y = (int) Math.floor(py);
        return x >= 0 && y >= 0 && x < width && y < height && inside[y * width + x];
    }

    boolean solidAt(int x, int y) {
        return alphaAt(x, y) >= SOLID_ALPHA;
    }

    int[] alphas() {
        int[] alpha = new int[argb.length];
        for (int i = 0; i < alpha.length; i++) {
            alpha[i] = argb[i] >>> 24;
        }
        return alpha;
    }

    // The same picture turned a quarter clockwise quarters times; the placement is not kept.
    HullView turned(int quarters) {
        int[] pixels = argb;
        int w = width;
        int h = height;
        for (int q = 0; q < ((quarters % 4) + 4) % 4; q++) {
            int[] next = new int[pixels.length];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    next[x * h + (h - 1 - y)] = pixels[y * w + x];
                }
            }
            pixels = next;
            int swap = w;
            w = h;
            h = swap;
        }
        return new HullView(pixels, w, h, azimuthDegrees, elevationDegrees);
    }
}
