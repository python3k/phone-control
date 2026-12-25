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
