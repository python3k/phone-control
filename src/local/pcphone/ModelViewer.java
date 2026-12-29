package local.pcphone;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

// A chat 3D file full screen on black, drawn from the model on the processor: drag sideways to turn around it, up or
// down to see it from above or below (ModelTurn), pinch to zoom, twist two fingers to bank it, Back closes. The bank
// turns the drawn frame about its centre, which for these straight-on (orthographic) frames is the turn about the axis
// pointing at the viewer. Frames are drawn on a worker thread, the newest wish only: small while the finger moves, as
// large as shown once it stops.
final class ModelViewer {

    private ModelViewer() {
    }

    static void show(Context context, String hash, String label) {
        if (hash == null) {
            return;
        }
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout frame = new FrameLayout(context);
        TextView caption = new TextView(context);
        caption.setTextColor(Color.WHITE);
        caption.setTextSize(14f);
        caption.setGravity(Gravity.CENTER);
        caption.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        caption.setPadding(padding, padding, padding, padding);
        TurnView view = new TurnView(context, hash, label, caption);
        view.setContentDescription(label.isEmpty() ? "3D view" : label);
        frame.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(caption, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        dialog.setContentView(frame);
        dialog.setOnDismissListener(closed -> view.close());
        dialog.show();
    }

    private static final class TurnView extends View {

        private final String label;
        private final TextView caption;
        private final ModelTurn turn = new ModelTurn();
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final Handler main = new Handler(Looper.getMainLooper());
        private final AtomicReference<double[]> pending = new AtomicReference<>();
        private final AtomicBoolean busy = new AtomicBoolean();
        private final ScaleGestureDetector pinch;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final int slop;
        private volatile ChatModel model;
        private String status = "Loading the 3D file\u2026";
        private Bitmap frame;
        private float lastX;
        private float lastY;
        private boolean moved;
        private boolean pinched;
        private boolean anchorTwist;

        TurnView(Context context, String hash, String label, TextView caption) {
            super(context);
            this.label = label;
            this.caption = caption;
            this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
            words.setColor(Color.WHITE);
            words.setTextSize(15f * context.getResources().getDisplayMetrics().scaledDensity);
            words.setTextAlign(Paint.Align.CENTER);
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    turn.pinch(detector.getScaleFactor());
                    invalidate();
                    return true;
                }
            });
            Context app = context.getApplicationContext();
            worker.execute(() -> {
                try {
                    model = ChatModel.shared(app, hash);
                    main.post(() -> request(false));
                } catch (Exception | OutOfMemoryError e) {
                    AppLog.info("chat 3D viewer: file not read: " + e.getMessage());
                    main.post(() -> {
                        status = "The 3D file could not be shown";
                        invalidate();
                    });
                }
            });
            describe();
        }

        void close() {
            worker.shutdownNow();
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            request(false);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = event.getX();
                    lastY = event.getY();
                    moved = false;
                    pinched = false;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    pinched = true;
                    anchorTwist = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (event.getPointerCount() > 1) {
                        twist(event);
                        return true;
                    }
                    if (pinched) {
                        return true;
                    }
                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;
                    if (!moved && Math.hypot(dx, dy) < slop) {
                        return true;
                    }
                    moved = true;
                    turn.drag(dx, dy, getWidth(), getHeight());
                    lastX = event.getX();
                    lastY = event.getY();
                    describe();
                    request(true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (moved || pinched) {
                        request(false);
                    }
                    moved = false;
                    return true;
                default:
                    return true;
            }
        }

        private void twist(MotionEvent event) {
            double angle = ModelTurn.pointerAngle(event.getX(0), event.getY(0), event.getX(1), event.getY(1));
            if (anchorTwist) {
                anchorTwist = false;
                turn.twistFrom(angle);
            } else if (turn.twistTo(angle)) {
                describe();
                invalidate();
            }
        }

        private void describe() {
            String where = String.format(Locale.ROOT, "%.0f\u00b0, %+.0f\u00b0 up", turn.azimuth, turn.elevation);
            long bank = Math.round(turn.signedRoll());
            if (bank != 0) {
                where += String.format(Locale.ROOT, ", %+d\u00b0 bank", bank);
            }
            caption.setText(label.isEmpty() ? where : label + "   " + where);
        }

        private void request(boolean moving) {
            if (getHeight() == 0 || model == null) {
                return;
            }
            pending.set(new double[] {turn.azimuth, turn.elevation, ModelTurn.frameHeight(getHeight(), turn.zoom, moving), getWidth() * 2});
            if (busy.compareAndSet(false, true)) {
                submit(this::drawPending);
            }
        }

        private void submit(Runnable task) {
            try {
                worker.execute(task);
            } catch (RejectedExecutionException closed) {
                busy.set(false);
            }
        }

        private void drawPending() {
            double[] wish;
            while ((wish = pending.getAndSet(null)) != null && model != null) {
                try {
                    Bitmap drawn = model.draw(wish[0], wish[1], (int) wish[2], (int) wish[3]);
                    main.post(() -> {
                        frame = drawn;
                        invalidate();
                    });
                } catch (RuntimeException | OutOfMemoryError e) {
                    AppLog.info("chat 3D viewer: frame not drawn: " + e.getMessage());
                }
            }
            busy.set(false);
            if (pending.get() != null && busy.compareAndSet(false, true)) {
                submit(this::drawPending);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (frame == null) {
                canvas.drawText(status, getWidth() / 2f, getHeight() / 2f, words);
                return;
            }
            float scale = Math.min(getWidth() / (float) frame.getWidth(), getHeight() / (float) frame.getHeight()) * turn.zoom;
            matrix.setScale(scale, scale);
            matrix.postTranslate((getWidth() - frame.getWidth() * scale) / 2f, (getHeight() - frame.getHeight() * scale) / 2f);
            matrix.postRotate((float) turn.roll, getWidth() / 2f, getHeight() / 2f);
            canvas.drawBitmap(frame, matrix, paint);
        }
    }
}
