package local.pcphone;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.DisplayMetrics;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.Toast;
import java.io.File;

// A chat image full screen on black: pinch to zoom (up to MAX_ZOOM times the fitted size), drag to move, double tap to
// zoom in or back out, Back closes. Decoded again at up to twice the screen's longest side, so zooming stays sharp.
final class ImageViewer {

    private static final float MAX_ZOOM = 8f;
    private static final float DOUBLE_TAP_ZOOM = 3f;
    private static final long MAX_PIXELS = 16_000_000L;

    private ImageViewer() {
    }

    static void show(Context context, String hash, String description) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int longest = Math.max(metrics.widthPixels, metrics.heightPixels);
        Bitmap bitmap = ChatImageFiles.decode(new File(ChatImageFiles.folder(context), hash), longest * 2, MAX_PIXELS);
        if (bitmap == null) {
            Toast.makeText(context, "image could not be shown", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ZoomView view = new ZoomView(context, bitmap);
        view.setContentDescription(description);
        dialog.setContentView(view);
        dialog.show();
    }

    private static final class ZoomView extends View {

        private final Bitmap bitmap;
        private final Matrix matrix = new Matrix();
        private final RectF bounds = new RectF();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector pinch;
        private final GestureDetector drag;
        private float fitScale = 1f;

        ZoomView(Context context, Bitmap bitmap) {
            super(context);
            this.bitmap = bitmap;
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    zoomBy(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
            drag = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent event) {
                    return true;
                }

                @Override
                public boolean onScroll(MotionEvent first, MotionEvent now, float dx, float dy) {
                    matrix.postTranslate(-dx, -dy);
                    keepInView();
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent event) {
                    float target = zoom() > 1.01f ? 1f : DOUBLE_TAP_ZOOM;
                    zoomBy(target / zoom(), event.getX(), event.getY());
                    return true;
                }
            });
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            fitScale = Math.min(width / (float) bitmap.getWidth(), height / (float) bitmap.getHeight());
            matrix.setScale(fitScale, fitScale);
            keepInView();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            if (!pinch.isInProgress()) {
                drag.onTouchEvent(event);
            }
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawBitmap(bitmap, matrix, paint);
        }

        private float zoom() {
            float[] values = new float[9];
            matrix.getValues(values);
            return values[Matrix.MSCALE_X] / fitScale;
        }

        private void zoomBy(float factor, float x, float y) {
            float wanted = Math.max(1f, Math.min(MAX_ZOOM, zoom() * factor));
            float applied = wanted / zoom();
            matrix.postScale(applied, applied, x, y);
            keepInView();
        }

        // A side smaller than the screen is centred; a larger one may not leave a gap at either edge.
        private void keepInView() {
            bounds.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
            matrix.mapRect(bounds);
            float dx = bounds.width() <= getWidth() ? (getWidth() - bounds.width()) / 2f - bounds.left
                : bounds.left > 0 ? -bounds.left : bounds.right < getWidth() ? getWidth() - bounds.right : 0;
            float dy = bounds.height() <= getHeight() ? (getHeight() - bounds.height()) / 2f - bounds.top
                : bounds.top > 0 ? -bounds.top : bounds.bottom < getHeight() ? getHeight() - bounds.bottom : 0;
            matrix.postTranslate(dx, dy);
            invalidate();
        }
    }
}
