package local.pcphone;

// One frame for all views of a 3D figure, without Android types: each cut-out is scaled so the figure is equally tall,
// its feet (the lowest opaque row) land on the frame's bottom row and the horizontal centre of its opaque area on the
// frame's middle column. All views then share one size, so a cross-fade between two of them lines up.
final class ViewFrame {

    static final int SOLID_ALPHA = 128;
    static final int MAX_HEIGHT_PX = 1024;

    // The opaque area of one cut-out: left, top, right, bottom (right and bottom exclusive) and the alpha-weighted
    // centre column.
    static final class Extent {
        final int left;
        final int top;
        final int right;
        final int bottom;
        final double centreX;

        Extent(int left, int top, int right, int bottom, double centreX) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.centreX = centreX;
        }

        int height() {
            return bottom - top;
        }
    }

    // Where one cut-out goes in the shared frame: x' = x * scale + dx, y' = y * scale + dy.
    static final class Placement {
        final double scale;
        final double dx;
        final double dy;

        Placement(double scale, double dx, double dy) {
            this.scale = scale;
            this.dx = dx;
            this.dy = dy;
        }
    }

    final int width;
    final int height;
    final Placement[] placements;

    private ViewFrame(int width, int height, Placement[] placements) {
        this.width = width;
        this.height = height;
        this.placements = placements;
    }

    // The pixels at least SOLID_ALPHA opaque; null when none.
    static Extent measure(int[] alpha, int width, int height) {
        int left = width;
        int top = height;
        int right = -1;
        int bottom = -1;
        double weighted = 0;
        double total = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int a = alpha[y * width + x];
                if (a >= SOLID_ALPHA) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    weighted += (x + 0.5) * a;
                    total += a;
                }
            }
        }
        return right < 0 ? null : new Extent(left, top, right + 1, bottom + 1, weighted / total);
    }

    // The shared frame: as tall as the tallest figure (at most maxHeight), as wide as the widest half of any scaled
    // figure on either side of its centre, twice.
    static ViewFrame fit(Extent[] extents, int maxHeight) {
        int tallest = 0;
        for (Extent extent : extents) {
            tallest = Math.max(tallest, extent.height());
        }
        int height = Math.max(1, Math.min(maxHeight, tallest));
        double half = 0.5;
        double[] scales = new double[extents.length];
        for (int i = 0; i < extents.length; i++) {
            Extent extent = extents[i];
            scales[i] = (double) height / extent.height();
            half = Math.max(half, Math.max(extent.centreX - extent.left, extent.right - extent.centreX) * scales[i]);
        }
        int width = (int) Math.ceil(half * 2);
        Placement[] placements = new Placement[extents.length];
        for (int i = 0; i < extents.length; i++) {
            Extent extent = extents[i];
            placements[i] = new Placement(scales[i], width / 2.0 - extent.centreX * scales[i], height - extent.bottom * scales[i]);
        }
        return new ViewFrame(width, height, placements);
    }

    // True when a picture already has a cut-out: at least a hundredth of its pixels clearly see-through.
    static boolean hasTransparency(int[] alpha) {
        int clear = 0;
        for (int a : alpha) {
            if (a < SOLID_ALPHA) {
                clear++;
            }
        }
        return alpha.length > 0 && clear * 100L >= alpha.length;
    }
}
