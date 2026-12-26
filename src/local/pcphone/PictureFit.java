package local.pcphone;

// The rectangle a picture takes when it is fitted whole inside a view (dark bars fill the rest), and the mapping of a
// point 0..1 across and down that picture to view pixels. The same rectangle serves drawing and tap to focus.
final class PictureFit {

    final float left;
    final float top;
    final float width;
    final float height;

    private PictureFit(float left, float top, float width, float height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
    }

    static PictureFit whole(int viewWidth, int viewHeight) {
        return viewWidth <= 0 || viewHeight <= 0 ? null : new PictureFit(0, 0, viewWidth, viewHeight);
    }

    static PictureFit inside(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight) {
        float roomWidth = viewWidth - 2f * border;
        float roomHeight = viewHeight - 2f * border;
        if (roomWidth <= 0 || roomHeight <= 0 || pictureWidth <= 0 || pictureHeight <= 0) {
            return null;
        }
        float scale = Math.min(roomWidth / pictureWidth, roomHeight / pictureHeight);
        float shownWidth = pictureWidth * scale;
        float shownHeight = pictureHeight * scale;
        return new PictureFit(border + (roomWidth - shownWidth) / 2, border + (roomHeight - shownHeight) / 2, shownWidth, shownHeight);
    }

    // Where a picture lies in a view, digital zoom included: the pane's image, its overlay, its taps and the GL drawing
    // of AR all use this one rectangle.
    static PictureFit shown(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, float zoom) {
        PictureFit fit = inside(viewWidth, viewHeight, border, pictureWidth, pictureHeight);
        return fit == null ? null : fit.zoomed(zoom, viewWidth, viewHeight);
    }

    // The same fit scaled by zoom around the view's centre (digital zoom); its across() and down() undo the zoom.
    PictureFit zoomed(float zoom, int viewWidth, int viewHeight) {
        if (zoom == 1f) {
            return this;
        }
        float centreX = viewWidth / 2f;
        float centreY = viewHeight / 2f;
        return new PictureFit(centreX + (left - centreX) * zoom, centreY + (top - centreY) * zoom, width * zoom, height * zoom);
    }

    // The part of the fit inside the view: a zoomed picture is cut at the view's edges.
    PictureFit visibleIn(int viewWidth, int viewHeight) {
        float visibleLeft = Math.max(0, left);
        float visibleTop = Math.max(0, top);
        float visibleRight = Math.min(viewWidth, left + width);
        float visibleBottom = Math.min(viewHeight, top + height);
        if (visibleLeft == left && visibleTop == top && visibleRight == left + width && visibleBottom == top + height) {
            return this;
        }
        return new PictureFit(visibleLeft, visibleTop, Math.max(0, visibleRight - visibleLeft), Math.max(0, visibleBottom - visibleTop));
    }

    float x(float across) {
        return left + across * width;
    }

    float y(float down) {
        return top + down * height;
    }

    float across(float viewX) {
        return (viewX - left) / width;
    }

    float down(float viewY) {
        return (viewY - top) / height;
    }

    float shortSide() {
        return Math.min(width, height);
    }
}
