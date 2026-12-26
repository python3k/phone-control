package local.pcphone;

import android.graphics.Bitmap;

// One preview frame for the panes: its upright size and turn, and either its bitmap (Cpu) or, when AR draws with GL,
// the part of the picture GL showed (Gpu): the pane then shows its ArScreen and lays out its overlay and taps on that
// size as it would on a bitmap. Only Cpu has a bitmap, so a GL frame cannot be read as one: a caller reaches the bitmap
// only through "frame instanceof PreviewFrame.Cpu". The private constructor keeps these two the only kinds.
abstract class PreviewFrame {

    final int width;
    final int height;
    final int rotation;
    // From ARCore's fixed lens: the chat pane zooms it digitally, where Camera2 frames are zoomed by the camera.
    final boolean fromAr;

    private PreviewFrame(int width, int height, int rotation, boolean fromAr) {
        this.width = width;
        this.height = height;
        this.rotation = rotation;
        this.fromAr = fromAr;
    }

    // A frame with its bitmap: from Camera2, or from AR on the CPU path.
    static Cpu ofPicture(Bitmap picture, int rotation, boolean fromAr) {
        return new Cpu(picture, rotation, fromAr);
    }

    static Gpu drawnByGpu(int width, int height, int rotation, float[] window) {
        return drawnByGpu(width, height, rotation, window, null);
    }

    static Gpu drawnByGpu(int width, int height, int rotation, float[] window, float[] steady) {
        return new Gpu(width, height, rotation, window.clone(), steady == null ? null : steady.clone());
    }

    final boolean onGpu() {
        return this instanceof Gpu;
    }

    // Where this picture lies in a view of this size: whole with bars, or for GL its window covering the view, steadied
    // as GL drew it.
    abstract PictureFit fitIn(int viewWidth, int viewHeight, int border, float zoom);

    boolean sameShape(PreviewFrame other) {
        return other != null && other.getClass() == getClass() && other.fromAr == fromAr && other.width == width
            && other.height == height;
    }

    static final class Cpu extends PreviewFrame {

        final Bitmap picture;

        private Cpu(Bitmap picture, int rotation, boolean fromAr) {
            super(picture.getWidth(), picture.getHeight(), rotation, fromAr);
            this.picture = picture;
        }

        @Override
        PictureFit fitIn(int viewWidth, int viewHeight, int border, float zoom) {
            return PictureFit.shown(viewWidth, viewHeight, border, width, height, null, zoom, null);
        }
    }

    static final class Gpu extends PreviewFrame {

        // The part of the picture shown (left, top, right, bottom shares), which fills the pane.
        final float[] window;
        // With the steady picture: the shift and crop zoom GL drew with (ArSteady.steady); null otherwise.
        final float[] steady;

        private Gpu(int width, int height, int rotation, float[] window, float[] steady) {
            super(width, height, rotation, true);
            this.window = window;
            this.steady = steady;
        }

        @Override
        PictureFit fitIn(int viewWidth, int viewHeight, int border, float zoom) {
            return PictureFit.shown(viewWidth, viewHeight, border, width, height, window, zoom, steady);
        }

        @Override
        boolean sameShape(PreviewFrame other) {
            return super.sameShape(other) && java.util.Arrays.equals(((Gpu) other).window, window);
        }
    }
}
