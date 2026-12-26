package local.pcphone;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.DisplayMetrics;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.List;

// A chat image full screen on black: pinch to zoom (up to MAX_ZOOM times the fitted size), drag to move, double tap to
// zoom in or back out, Back closes. Decoded again at up to twice the screen's longest side, so zooming stays sharp. A set
// of views turns with a sideways swipe while not zoomed in.
final class ImageViewer {

    private static final float MAX_ZOOM = 8f;
    private static final float DOUBLE_TAP_ZOOM = 3f;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final float SWIPE_SHARE = 0.15f;

    private ImageViewer() {
    }

    interface Shown {
        void shown(int index);
    }

    static void show(Context context, String hash, String description) {
        Bitmap bitmap = decode(context, hash);
        if (bitmap == null) {
            Toast.makeText(context, "image could not be shown", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ZoomView view = new ZoomView(context, null);
        view.setBitmap(bitmap);
        view.setContentDescription(description);
        dialog.setContentView(view);
        dialog.show();
    }

    // A set of views, starting at start: a sideways swipe while not zoomed in turns to the next or previous view, with
    // its label and place in the set at the bottom; shown hears each view turned to. Only the shown view is decoded.
    static void showSet(Context context, List<String> hashes, List<String> labels, int start, Shown shown) {
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout frame = new FrameLayout(context);
        TextView caption = new TextView(context);
        caption.setTextColor(Color.WHITE);
        caption.setTextSize(14f);
        caption.setGravity(Gravity.CENTER);
        caption.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        caption.setPadding(padding, padding, padding, padding);
        int[] index = {start};
        ZoomView[] view = new ZoomView[1];
        Runnable showCurrent = () -> {
            String hash = hashes.get(index[0]);
            Bitmap bitmap = hash == null ? null : decode(context, hash);
            view[0].setBitmap(bitmap);
            String label = labels.get(index[0]);
            String words = (label.isEmpty() ? "" : label + "   ") + ViewSet.position(index[0], hashes.size());
            caption.setText(bitmap == null ? words + "   (could not be shown)" : words);
            view[0].setContentDescription(label.isEmpty() ? ViewSet.position(index[0], hashes.size()) : label);
            shown.shown(index[0]);
        };
        view[0] = new ZoomView(context, by -> {
            index[0] = ViewSet.step(index[0], by, hashes.size());
            showCurrent.run();
        });
        frame.addView(view[0], new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(caption, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        showCurrent.run();
        dialog.setContentView(frame);
        dialog.show();
    }

    private static Bitmap decode(Context context, String hash) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int longest = Math.max(metrics.widthPixels, metrics.heightPixels);
        return ChatImageFiles.decode(new File(ChatImageFiles.folder(context), hash), longest * 2, MAX_PIXELS);
    }

    private interface Turn {
        void turn(int by);
    }

    private static final class ZoomView extends View {

        private final Turn turn;
        private Bitmap bitmap;
        private final Matrix matrix = new Matrix();
        private final RectF bounds = new RectF();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector pinch;
        private final GestureDetector drag;
        private float fitScale = 1f;

        ZoomView(Context context, Turn turn) {
            super(context);
            this.turn = turn;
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
                    if (bitmap == null) {
                        return true;
                    }
                    matrix.postTranslate(-dx, -dy);
                    keepInView();
                    return true;
                }

                @Override
                public boolean onFling(MotionEvent first, MotionEvent now, float velocityX, float velocityY) {
                    if (turn == null || first == null || zoom() > 1.01f) {
                        return false;
                    }
                    int step = ViewSet.swipeStep(now.getX() - first.getX(), now.getY() - first.getY(), getWidth() * SWIPE_SHARE);
                    if (step != 0) {
                        turn.turn(step);
                    }
                    return step != 0;
                }

                @Override
                public boolean onDoubleTap(MotionEvent event) {
                    if (bitmap == null) {
                        return true;
                    }
                    float target = zoom() > 1.01f ? 1f : DOUBLE_TAP_ZOOM;
                    zoomBy(target / zoom(), event.getX(), event.getY());
                    return true;
                }
            });
        }

        void setBitmap(Bitmap next) {
            bitmap = next;
            fit();
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            fit();
        }

        private void fit() {
            matrix.reset();
            if (bitmap == null || getWidth() == 0 || getHeight() == 0) {
                invalidate();
                return;
            }
            fitScale = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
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
            if (bitmap != null) {
                canvas.drawBitmap(bitmap, matrix, paint);
            }
        }

        private float zoom() {
            float[] values = new float[9];
            matrix.getValues(values);
            return values[Matrix.MSCALE_X] / fitScale;
        }

        private void zoomBy(float factor, float x, float y) {
            if (bitmap == null) {
                return;
            }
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
