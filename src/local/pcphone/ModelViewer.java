package local.pcphone;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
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
// down to see it from above or below (ModelTurn), pinch to zoom in on the point between the fingers and move them to
// pan, twist two fingers to bank it, double tap to zoom in there or back out, Back closes. The bank turns the drawn
// frame, which for these straight-on (orthographic) frames is the turn about the axis pointing at the viewer; it turns
// about the point between the fingers, as the zoom does. One finger turns and tilts at any zoom. Frames are drawn on a worker thread, the newest wish only: small while the finger moves, as
// large as shown once it stops. A rigged GLB (a skin or animations) is drawn live and animated on the graphics chip
// instead (NpcView), with the same gestures; the processor's frames are the fallback.
final class ModelViewer {

    private ModelViewer() {
    }

    static void show(Context context, String hash, String label) {
        show(context, hash, label, null);
    }

    // onClosed: runs when the viewer closes (null for nothing).
    static void show(Context context, String hash, String label, Runnable onClosed) {
        if (hash == null) {
            if (onClosed != null) {
                onClosed.run();
            }
            return;
        }
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
        FrameLayout frame = new FrameLayout(context);
        TextView caption = new TextView(context);
        caption.setTextColor(Color.WHITE);
        caption.setTextSize(14f);
        caption.setGravity(Gravity.CENTER);
        caption.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        caption.setPadding(padding, padding, padding, padding);
        frame.addView(caption, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        dialog.setContentView(frame);
        Runnable[] closer = {() -> { }};
        // The system may close the page under the viewer; without this the viewer, its model and the page stay in memory
        // for good (two figures filled the app's 256 MB).
        boolean[] pageGone = {false};
        Runnable forgetPage = onPageGone(context, () -> {
            pageGone[0] = true;
            AppLog.info("3D viewer closed with its page");
            dialog.dismiss();
        });
        dialog.setOnDismissListener(closed -> {
            forgetPage.run();
            closer[0].run();
            if (onClosed != null) {
                onClosed.run();
            }
        });
        dialog.show();
        Runnable still = () -> {
            TurnView view = new TurnView(context, hash, label, caption);
            view.setContentDescription(label.isEmpty() ? "3D view" : label);
            frame.addView(view, 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            closer[0] = view::close;
        };
        if (!NpcView.supported(context)) {
            still.run();
            return;
        }
        // A rigged GLB plays live on the graphics chip (NpcView); anything else, or a failure there, is drawn by the processor.
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean rigged = NpcView.rigged(app, hash);
            main.post(() -> {
                if (!dialog.isShowing()) {
                    return;
                }
                if (!rigged) {
                    still.run();
                    return;
                }
                NpcView[] live = new NpcView[1];
                NpcControls[] controls = new NpcControls[1];
                live[0] = new NpcView(context, hash, label, caption, () -> {
                    if (live[0].getParent() != null) {
                        live[0].close();
                        frame.removeView(live[0]);
                        live[0].frameListener = null;
                        controls[0].close();
                        frame.removeView(controls[0]);
                        caption.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
                        if (dialog.isShowing()) {
                            still.run();
                        }
                    }
                });
                live[0].setContentDescription(label.isEmpty() ? "3D view" : label);
                frame.addView(live[0], 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                // The user's controls (mode rail, Undo, Reset, Save, prompt bar, Pose mode) over the live view; the
                // caption moves to the top to leave the bottom to the prompt bar.
                controls[0] = new NpcControls(context, new NpcControls.Host() {
                    @Override
                    public NpcAnimator animator() {
                        return live[0].animator();
                    }

                    @Override
                    public NpcScreen screen() {
                        return live[0].screenNow;
                    }

                    @Override
                    public void wake() {
                        live[0].wake();
                    }

                    @Override
                    public void resetView() {
                        live[0].resetView();
                    }

                    @Override
                    public String view() {
                        return live[0].view();
                    }

                    @Override
                    public String model() {
                        return live[0].model();
                    }

                    @Override
                    public String label() {
                        return live[0].label();
                    }

                    @Override
                    public boolean posesOwnEdits() {
                        return live[0].posesOwnEdits();
                    }
                });
                frame.addView(controls[0], 1, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                live[0].frameListener = controls[0]::onFrame;
                caption.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));
                closer[0] = () -> {
                    controls[0].close();
                    live[0].close(pageGone[0]);
                };
                NpcAnimCommand.closer(dialog::dismiss);
            });
        }, "npc-sniff").start();
    }

    // Runs gone once when the activity behind context is destroyed; the returned Runnable stops waiting for it.
    private static Runnable onPageGone(Context context, Runnable gone) {
        Context at = context;
        while (!(at instanceof Activity) && at instanceof ContextWrapper) {
            at = ((ContextWrapper) at).getBaseContext();
        }
        if (!(at instanceof Activity)) {
            return () -> { };
        }
        Activity page = (Activity) at;
        Application app = page.getApplication();
        Application.ActivityLifecycleCallbacks watch = new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                if (activity == page) {
                    gone.run();
                }
            }
        };
        app.registerActivityLifecycleCallbacks(watch);
        return () -> app.unregisterActivityLifecycleCallbacks(watch);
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
        private final GestureDetector taps;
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
                public boolean onScaleBegin(ScaleGestureDetector detector) {
                    return true;
                }

                // Zoom about the focus; the pan follows the fingers' midpoint on every move (onTouchEvent, ModelTurn.panTo).
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    float x = detector.getFocusX();
                    float y = detector.getFocusY();
                    turn.zoomAt(detector.getScaleFactor(), x, y, getWidth() / 2f, getHeight() / 2f);
                    keepInView();
                    return true;
                }
            });
            taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent event) {
                    if (turn.zoom > 1.01f) {
                        turn.resetZoom();
                    } else {
                        turn.zoomAt(ModelTurn.DOUBLE_TAP_ZOOM / turn.zoom, event.getX(), event.getY(), getWidth() / 2f, getHeight() / 2f);
                    }
                    keepInView();
                    request(false);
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
            if (!pinch.isInProgress()) {
                taps.onTouchEvent(event);
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    turn.grip();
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
            float x = (event.getX(0) + event.getX(1)) / 2f;
            float y = (event.getY(0) + event.getY(1)) / 2f;
            if (anchorTwist) {
                anchorTwist = false;
                turn.twistFrom(angle);
                turn.panFrom(x, y);
            } else {
                turn.twistTo(angle, x, y, getWidth() / 2f, getHeight() / 2f);
                turn.panTo(x, y);
                keepInView();
                describe();
            }
        }

        // The frame's shown size at this zoom, for ModelTurn.keepInView; nothing to keep before the first frame.
        private float fittedScale() {
            return Math.min(getWidth() / (float) frame.getWidth(), getHeight() / (float) frame.getHeight());
        }

        private void keepInView() {
            if (frame != null && getWidth() > 0 && getHeight() > 0) {
                float scale = fittedScale() * turn.zoom;
                turn.keepInView(frame.getWidth() * scale, frame.getHeight() * scale, getWidth(), getHeight());
            }
            invalidate();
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
            float scale = fittedScale() * turn.zoom;
            turn.keepInView(frame.getWidth() * scale, frame.getHeight() * scale, getWidth(), getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate((getWidth() - frame.getWidth() * scale) / 2f, (getHeight() - frame.getHeight() * scale) / 2f);
            matrix.postRotate((float) turn.roll, getWidth() / 2f, getHeight() / 2f);
            matrix.postTranslate(turn.panX, turn.panY);
            canvas.drawBitmap(frame, matrix, paint);
        }
    }
}
