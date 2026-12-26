package local.pcphone;

import android.graphics.Bitmap;

// One preview picture for the panes, or, when AR draws with GL, only its upright size and turn: the pane then shows
// its ArScreen and lays out its overlay and taps on that size as it would on a bitmap.
final class PreviewFrame {

    final Bitmap picture;
    final int width;
    final int height;
    final int rotation;
    // From ARCore's fixed lens: the chat pane zooms it digitally, where Camera2 frames are zoomed by the camera.
    final boolean fromAr;
    final boolean onGpu;

    PreviewFrame(Bitmap picture, int rotation, boolean fromAr) {
        this(picture, picture.getWidth(), picture.getHeight(), rotation, fromAr, false);
    }

    private PreviewFrame(Bitmap picture, int width, int height, int rotation, boolean fromAr, boolean onGpu) {
        this.picture = picture;
        this.width = width;
        this.height = height;
        this.rotation = rotation;
        this.fromAr = fromAr;
        this.onGpu = onGpu;
    }

    static PreviewFrame drawnByGpu(int width, int height, int rotation) {
        return new PreviewFrame(null, width, height, rotation, true, true);
    }

    boolean sameShape(PreviewFrame other) {
        return other != null && other.fromAr == fromAr && other.onGpu == onGpu && other.width == width && other.height == height;
    }
}
