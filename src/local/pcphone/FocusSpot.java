package local.pcphone;

final class FocusSpot {

    // provisional: the size of the focus area is a guess until judged on the phone
    private static final float SIDE_SHARE_OF_SHORT_EDGE = 0.10f;

    final float acrossImage;
    final float downImage;
    private final int imageWidth;
    private final int imageHeight;

    private FocusSpot(float acrossImage, float downImage, int imageWidth, int imageHeight) {
        this.acrossImage = acrossImage;
        this.downImage = downImage;
        this.imageWidth = imageWidth;
        this.imageHeight = imageHeight;
    }

    static FocusSpot underTouch(float touchX, float touchY, int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, int rotation) {
        return underTouch(touchX, touchY, viewWidth, viewHeight, border, pictureWidth, pictureHeight, rotation, false);
    }

    // cropped: the picture fills the view and its overflow is cut off (centre crop) instead of fitting inside it.
    static FocusSpot underTouch(float touchX, float touchY, int viewWidth, int viewHeight, int border, int pictureWidth, int pictureHeight, int rotation, boolean cropped) {
        float roomWidth = viewWidth - 2f * border;
        float roomHeight = viewHeight - 2f * border;
        if (roomWidth <= 0 || roomHeight <= 0 || pictureWidth <= 0 || pictureHeight <= 0) {
            return null;
        }
        float scale = cropped ? Math.max(roomWidth / pictureWidth, roomHeight / pictureHeight)
            : Math.min(roomWidth / pictureWidth, roomHeight / pictureHeight);
        float shownWidth = pictureWidth * scale;
        float shownHeight = pictureHeight * scale;
        float across = (touchX - border - (roomWidth - shownWidth) / 2) / shownWidth;
        float down = (touchY - border - (roomHeight - shownHeight) / 2) / shownHeight;
        if (across < 0 || across > 1 || down < 0 || down > 1) {
            return null;
        }
        switch (rotation) {
            case 90:
                return new FocusSpot(down, 1 - across, pictureHeight, pictureWidth);
            case 180:
                return new FocusSpot(1 - across, 1 - down, pictureWidth, pictureHeight);
            case 270:
                return new FocusSpot(1 - down, across, pictureHeight, pictureWidth);
            default:
                return new FocusSpot(across, down, pictureWidth, pictureHeight);
        }
    }

    SensorSquare onSensor(int cropLeft, int cropTop, int cropWidth, int cropHeight) {
        int visibleWidth = cropWidth;
        int visibleHeight = cropHeight;
        if ((long) cropWidth * imageHeight > (long) cropHeight * imageWidth) {
            visibleWidth = (int) ((long) cropHeight * imageWidth / imageHeight);
        } else {
            visibleHeight = (int) ((long) cropWidth * imageHeight / imageWidth);
        }
        int visibleLeft = cropLeft + (cropWidth - visibleWidth) / 2;
        int visibleTop = cropTop + (cropHeight - visibleHeight) / 2;
        int side = Math.max(1, Math.round(Math.min(visibleWidth, visibleHeight) * SIDE_SHARE_OF_SHORT_EDGE));
        int left = Math.round(visibleLeft + acrossImage * visibleWidth - side / 2f);
        int top = Math.round(visibleTop + downImage * visibleHeight - side / 2f);
        return new SensorSquare(
            Math.max(visibleLeft, Math.min(visibleLeft + visibleWidth - side, left)),
            Math.max(visibleTop, Math.min(visibleTop + visibleHeight - side, top)),
            side);
    }

    static final class SensorSquare {
        final int left;
        final int top;
        final int side;

        SensorSquare(int left, int top, int side) {
            this.left = left;
            this.top = top;
            this.side = side;
        }
    }
}
