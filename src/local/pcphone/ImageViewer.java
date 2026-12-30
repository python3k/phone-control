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

// A chat image full screen on black: two fingers pinch to zoom (up to MAX_ZOOM times the fitted size) and move the
// picture with them at the same time (it follows the pinch's focus), double tap zooms in or back out, Back closes. A
// single picture also moves with one finger when zoomed in.
// Decoded again at up to twice the screen's longest side, so zooming stays sharp. A set of views turns with one finger at
// any zoom: dragging sideways turns around the ring as the finger moves, dragging up or down goes to the views from above
// or below and back. A turn keeps the zoom and place when the next view has the same pixel size, else it fits again.
final class ImageViewer {

    private static final float MAX_ZOOM = 8f;
    private static final float DOUBLE_TAP_ZOOM = 3f;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final float MIN_STEP_DP = 12f;
    private static final float LEVEL_SHARE = 0.2f;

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

    // A set of views, starting at start, its stored images in hashes (set order), with the view's label and place in
    // the set at the bottom; shown hears each view turned to. Only the shown view is decoded.
    static void showSet(Context context, ViewSet set, List<String> hashes, int start, Shown shown) {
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
            String label = set.views.get(index[0]).label;
            String words = (label.isEmpty() ? "" : label + "   ") + ViewSet.position(index[0], hashes.size());
            caption.setText(bitmap == null ? words + "   (could not be shown)" : words);
            view[0].setContentDescription(label.isEmpty() ? ViewSet.position(index[0], hashes.size()) : label);
            shown.shown(index[0]);
        };
        view[0] = new ZoomView(context, new Walk() {
            @Override
            public void sideways(int by) {
                index[0] = set.sideways(index[0], by);
                showCurrent.run();
            }

            @Override
            public void vertical(int by) {
                index[0] = set.vertical(index[0], by);
                showCurrent.run();
            }

            @Override
            public int across() {
                return set.row(ViewSet.level(set.views.get(index[0]))).size();
            }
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

    private interface Walk {
        void sideways(int by);

        void vertical(int by);

        // How many views the current one's row holds.
        int across();
    }

    private static final class ZoomView extends View {

        private final Walk walk;
        private final float density;
        private Bitmap bitmap;
        private boolean walking;
        private float downX;
        private float downY;
        private int turned;
        private int tilted;
        private final Matrix matrix = new Matrix();
        private final RectF bounds = new RectF();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector pinch;
        private final GestureDetector drag;
        private float fitScale = 1f;
        private float focusX;
        private float focusY;

        ZoomView(Context context, Walk walk) {
            super(context);
            this.walk = walk;
            this.density = context.getResources().getDisplayMetrics().density;
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScaleBegin(ScaleGestureDetector detector) {
                    focusX = detector.getFocusX();
                    focusY = detector.getFocusY();
                    return true;
                }

                // Zoom about the focus, then pan by how far the focus moved since the last step: pinch and pan in one.
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    if (bitmap == null) {
                        return true;
                    }
                    float x = detector.getFocusX();
                    float y = detector.getFocusY();
                    zoomBy(detector.getScaleFactor(), x, y);
                    matrix.postTranslate(x - focusX, y - focusY);
                    focusX = x;
                    focusY = y;
                    keepInView();
                    return true;
                }
            });
            drag = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent event) {
                    return true;
                }

                // A single picture (no set to turn through) moves with one finger; keepInView holds it at the fitted size.
                @Override
                public boolean onScroll(MotionEvent first, MotionEvent now, float dx, float dy) {
                    if (bitmap == null || walk != null || now.getPointerCount() > 1) {
                        return true;
                    }
                    matrix.postTranslate(-dx, -dy);
                    keepInView();
                    return true;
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

        // A view of the same pixel size keeps the zoom and place (turning while zoomed in); any other is fitted again.
        void setBitmap(Bitmap next) {
            Bitmap previous = bitmap;
            bitmap = next;
            if (previous != null && next != null && previous.getWidth() == next.getWidth()
                && previous.getHeight() == next.getHeight() && getWidth() > 0 && getHeight() > 0) {
                keepInView();
                return;
            }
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
            walk(event);
            return true;
        }

        // Turning through a set while one finger is down, at any zoom: one sweep across the screen is one turn around
        // the ring, LEVEL_SHARE of its height one level up or down. A second finger ends it until all fingers lift.
        private void walk(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    walking = walk != null;
                    downX = event.getX();
                    downY = event.getY();
                    turned = 0;
                    tilted = 0;
                    return;
                case MotionEvent.ACTION_POINTER_DOWN:
                    walking = false;
                    return;
                case MotionEvent.ACTION_MOVE:
                    if (!walking || event.getPointerCount() > 1) {
                        return;
                    }
                    int levels = ViewSet.levelSteps(event.getY() - downY, getHeight() * LEVEL_SHARE);
                    if (levels != tilted) {
                        walk.vertical(levels - tilted);
                        tilted = levels;
                    }
                    int steps = ViewSet.scrubSteps(event.getX() - downX, ViewSet.stepWidth(getWidth(), walk.across(), MIN_STEP_DP * density));
                    if (steps != turned) {
                        walk.sideways(steps - turned);
                        turned = steps;
                    }
                    return;
                default:
                    return;
            }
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
