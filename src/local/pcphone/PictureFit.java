package local.pcphone;

// The rectangle a picture takes when it is fitted whole inside a view (dark bars fill the rest), or, for the GL picture,
// when its shown window covers the view; and the mapping of a point 0..1 across and down that picture to view pixels. The same rectangle serves drawing and tap to focus.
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

    // The rectangle of the whole picture when only its window (left, top, right, bottom in shares) is shown and
    // that window fills the room, cut at the room's edges, at one scale both ways (no stretching).
    static PictureFit covering(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, float[] window) {
        float roomWidth = viewWidth - 2f * border;
        float roomHeight = viewHeight - 2f * border;
        float windowWidth = (window[2] - window[0]) * pictureWidth;
        float windowHeight = (window[3] - window[1]) * pictureHeight;
        if (roomWidth <= 0 || roomHeight <= 0 || windowWidth <= 0 || windowHeight <= 0) {
            return null;
        }
        float scale = Math.max(roomWidth / windowWidth, roomHeight / windowHeight);
        float width = pictureWidth * scale;
        float height = pictureHeight * scale;
        float left = border + roomWidth / 2 - (window[0] + window[2]) / 2 * width;
        float top = border + roomHeight / 2 - (window[1] + window[3]) / 2 * height;
        return new PictureFit(left, top, width, height);
    }

    // Where a picture lies in a view, digital zoom included: the pane's image, its overlay, its taps and the GL drawing
    // of AR all use this one rectangle. With a window (the GL picture shows only that part) the window fills the view;
    // without one the whole picture fits inside it.
    static PictureFit shown(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, float[] window, float zoom) {
        PictureFit fit = window == null
            ? inside(viewWidth, viewHeight, border, pictureWidth, pictureHeight)
            : covering(viewWidth, viewHeight, border, pictureWidth, pictureHeight, window);
        return fit == null ? null : fit.zoomed(zoom, viewWidth, viewHeight);
    }

    // As above, then steadied (ArSteady): steady is the shift (across, down shares) and the crop zoom, or null.
    static PictureFit shown(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, float[] window, float zoom, float[] steady) {
        PictureFit fit = shown(viewWidth, viewHeight, border, pictureWidth, pictureHeight, window, zoom);
        return fit == null ? null : fit.steadied(steady, viewWidth, viewHeight);
    }

    static PictureFit shown(int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, float zoom) {
        return shown(viewWidth, viewHeight, border, pictureWidth, pictureHeight, null, zoom);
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

    // The fit zoomed by the steady crop around the view's centre, then shifted by the steady shift in picture shares; the
    // same fit when steady is null.
    PictureFit steadied(float[] steady, int viewWidth, int viewHeight) {
        if (steady == null) {
            return this;
        }
        PictureFit cropped = zoomed(steady[2], viewWidth, viewHeight);
        return new PictureFit(cropped.left + steady[0] * cropped.width, cropped.top + steady[1] * cropped.height, cropped.width, cropped.height);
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
