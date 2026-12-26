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
    // With GL: the part of the picture shown (left, top, right, bottom shares), which fills the pane; null otherwise.
    final float[] window;
    // With GL and the steady picture: the shift and crop zoom GL drew with (ArSteady.steady); null otherwise.
    final float[] steady;

    PreviewFrame(Bitmap picture, int rotation, boolean fromAr) {
        this(picture, picture.getWidth(), picture.getHeight(), rotation, fromAr, false, null, null);
    }

    private PreviewFrame(Bitmap picture, int width, int height, int rotation, boolean fromAr, boolean onGpu, float[] window, float[] steady) {
        this.picture = picture;
        this.width = width;
        this.height = height;
        this.rotation = rotation;
        this.fromAr = fromAr;
        this.onGpu = onGpu;
        this.window = window;
        this.steady = steady;
    }

    static PreviewFrame drawnByGpu(int width, int height, int rotation, float[] window) {
        return drawnByGpu(width, height, rotation, window, null);
    }

    static PreviewFrame drawnByGpu(int width, int height, int rotation, float[] window, float[] steady) {
        return new PreviewFrame(null, width, height, rotation, true, true, window.clone(), steady == null ? null : steady.clone());
    }

    // Where this picture lies in a view of this size: whole with bars, or for GL its window covering the view, steadied
    // as GL drew it.
    PictureFit fitIn(int viewWidth, int viewHeight, int border, float zoom) {
        return PictureFit.shown(viewWidth, viewHeight, border, width, height, window, zoom, steady);
    }

    boolean sameShape(PreviewFrame other) {
        return other != null && other.fromAr == fromAr && other.onGpu == onGpu && other.width == width && other.height == height
            && java.util.Arrays.equals(other.window, window);
    }
}
