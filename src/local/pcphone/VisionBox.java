package local.pcphone;

// A box in a camera picture: x, y, w, h as shares 0..1 of the upright picture's width and height.
final class VisionBox {

    final double x;
    final double y;
    final double w;
    final double h;

    VisionBox(double x, double y, double w, double h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    double centreX() {
        return x + w / 2;
    }

    double centreY() {
        return y + h / 2;
    }

    // The part inside the picture, or null when nothing of it is inside.
    VisionBox clipped() {
        double left = Math.max(0, x);
        double top = Math.max(0, y);
        double right = Math.min(1, x + w);
        double bottom = Math.min(1, y + h);
        if (right <= left || bottom <= top) {
            return null;
        }
        return new VisionBox(left, top, right - left, bottom - top);
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "[%.3f %.3f %.3f %.3f]", x, y, w, h);
    }
}
