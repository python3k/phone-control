package local.pcphone;

import android.view.View;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;

import java.util.function.IntSupplier;

final class CameraPreview {

    private static final int WIDTH_DP = 120;
    private static final int HEIGHT_DP = 160;
    private static final int SIDE_DP = 12;
    private static final int BORDER_DP = 2;
    private static final int RED = 0xFFC62828;
    static final int FLASH_MS = 350;
    static final int FLASH_PEAK_ALPHA = 230;
    private static final int TEMPORARY_VIEW_MS = 650;

    private final Context context;
    private final WindowManager windowManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final float density;
    private final int touchSlop;
    private final IntSupplier panelLeftEdge;
    private final IntSupplier panelCenterY;
    private final IntSupplier panelTopEdge;
    private final IntSupplier panelCenterX;
    private final java.util.function.Consumer<PreviewFrame> sink = this::showFrame;
    private android.widget.FrameLayout view;
    private ImageView image;
    private ArScreen arScreen;
    private DrawingLayer drawing;
    private View lensButton;
    private WindowManager.LayoutParams layout;
    private int rememberedX = Integer.MIN_VALUE;
    private int rememberedY;
    private float startRawX;
    private float startRawY;
    private int startLayoutX;
    private int startLayoutY;
    private PreviewFrame shownFrame;
    private FocusSpot pressedSpot;
    private float pressedX;
    private float pressedY;
    private boolean couldBeTap;

    CameraPreview(Context context, WindowManager windowManager, IntSupplier panelLeftEdge, IntSupplier panelCenterY, IntSupplier panelTopEdge, IntSupplier panelCenterX) {
        this.context = context;
        this.windowManager = windowManager;
        this.panelLeftEdge = panelLeftEdge;
        this.panelCenterY = panelCenterY;
        this.panelTopEdge = panelTopEdge;
        this.panelCenterX = panelCenterX;
        this.density = context.getResources().getDisplayMetrics().density;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void showWhileCameraIsOn() {
        if (!CameraService.floatingShown()) {
            hide();
            return;
        }
        if (view == null) {
            addView();
        }
        CameraService.previewSinks.add(sink);
        CameraSwitchButton.show(lensButton);
    }

    void flashShutter() {
        mainHandler.post(() -> {
            boolean temporary = view == null;
            if (temporary) {
                addView();
            }
            View flashed = shownFrame != null && shownFrame.onGpu ? view : image;
            ColorDrawable white = new ColorDrawable(Color.WHITE);
            flashed.setForeground(white);
            ValueAnimator fade = ValueAnimator.ofInt(FLASH_PEAK_ALPHA, 0);
            fade.setDuration(FLASH_MS);
            fade.addUpdateListener(animation -> white.setAlpha((int) animation.getAnimatedValue()));
            fade.start();
            if (temporary) {
                mainHandler.postDelayed(() -> {
                    if (!CameraService.modeOn()) {
                        hide();
                    }
                }, TEMPORARY_VIEW_MS);
            }
        });
    }

    void setHiddenForScreenshot(boolean hidden) {
        if (view != null) {
            view.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
        }
    }

    void hide() {
        CameraService.previewSinks.remove(sink);
        if (view == null) {
            return;
        }
        rememberedX = layout.x;
        rememberedY = layout.y;
        windowManager.removeView(view);
        DrawingBoard.shared.detach(DrawTarget.CAMERA_PANE, drawing);
        view = null;
        image = null;
        arScreen = null;
        drawing = null;
        shownFrame = null;
    }

    private void showFrame(PreviewFrame frame) {
        mainHandler.post(() -> {
            if (view != null) {
                PreviewFrame before = shownFrame;
                matchWindowToFrame(frame.width, frame.height);
                if (frame.onGpu) {
                    if (before == null || !before.onGpu) {
                        image.setImageDrawable(new ColorDrawable(Color.BLACK));
                    }
                } else {
                    image.setImageBitmap(frame.picture);
                }
                arScreen.show(frame.onGpu);
                shownFrame = frame;
                if (!frame.sameShape(before)) {
                    drawing.invalidate();
                }
            }
        });
    }

    private void matchWindowToFrame(int frameWidth, int frameHeight) {
        boolean landscape = frameWidth > frameHeight;
        int width = (int) ((landscape ? HEIGHT_DP : WIDTH_DP) * density);
        int height = (int) ((landscape ? WIDTH_DP : HEIGHT_DP) * density);
        if (layout.width != width || layout.height != height) {
            layout.width = width;
            layout.height = height;
            placeAroundPanel(landscape);
            FocusRing.removeFrom(image);
            windowManager.updateViewLayout(view, layout);
        }
    }

    private void addView() {
        ImageView picture = new ImageView(context);
        ImageView image = picture;
        image.setBackgroundColor(RED);
        image.setImageDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int border = borderPixels();
        image.setPadding(border, border, border, border);
        layout = new WindowManager.LayoutParams(
            (int) (WIDTH_DP * density),
            (int) (HEIGHT_DP * density),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.START;
        if (rememberedX == Integer.MIN_VALUE) {
            placeAroundPanel(false);
        } else {
            layout.x = rememberedX;
            layout.y = rememberedY;
        }
        image.setOnTouchListener((touched, motion) -> onTouch(motion));
        android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
        frame.addView(image, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ArScreen screen = new ArScreen(context, false);
        android.widget.FrameLayout.LayoutParams inside = new android.widget.FrameLayout.LayoutParams(-1, -1);
        inside.setMargins(border, border, border, border);
        frame.addView(screen.view, inside);
        drawing = new DrawingLayer(context, (width, height) -> {
            PreviewFrame shown = shownFrame;
            return shown == null ? null : PictureFit.inside(width, height, border, shown.width, shown.height);
        });
        frame.addView(drawing, new android.widget.FrameLayout.LayoutParams(-1, -1));
        lensButton = CameraSwitchButton.create(context, 28);
        frame.addView(lensButton, CameraSwitchButton.atRightEdge(context, 28, 4));
        windowManager.addView(frame, layout);
        view = frame;
        this.image = picture;
        arScreen = screen;
        DrawingBoard.shared.attach(DrawTarget.CAMERA_PANE, drawing);
    }

    private void placeAroundPanel(boolean landscape) {
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        int gap = (int) (SIDE_DP * density);
        int x;
        int y;
        if (landscape) {
            x = panelLeftEdge.getAsInt() - layout.width - gap;
            y = panelCenterY.getAsInt() - layout.height / 2;
        } else {
            x = panelCenterX.getAsInt() - layout.width / 2;
            y = panelTopEdge.getAsInt() - layout.height - gap;
        }
        layout.x = Math.max(0, Math.min(screen.width() - layout.width, x));
        layout.y = Math.max(0, Math.min(screen.height() - layout.height, y));
    }

    private int borderPixels() {
        return (int) (BORDER_DP * density);
    }

    private boolean onTouch(MotionEvent motion) {
        watchForTap(motion);
        dragBox(motion);
        return true;
    }

    private void watchForTap(MotionEvent motion) {
        int type = motion.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN) {
            couldBeTap = true;
            pressedX = motion.getX();
            pressedY = motion.getY();
            pressedSpot = spotAt(pressedX, pressedY);
            return;
        }
        boolean moved = Math.hypot(motion.getRawX() - startRawX, motion.getRawY() - startRawY) > touchSlop;
        boolean tooLong = motion.getEventTime() - motion.getDownTime() > ViewConfiguration.getLongPressTimeout();
        if (moved || tooLong || type == MotionEvent.ACTION_POINTER_DOWN || type == MotionEvent.ACTION_CANCEL) {
            couldBeTap = false;
        }
        if (type == MotionEvent.ACTION_UP && couldBeTap) {
            focusOnPressedSpot();
        }
    }

    private FocusSpot spotAt(float x, float y) {
        if (view == null || shownFrame == null) {
            return null;
        }
        return FocusSpot.underTouch(x, y, image.getWidth(), image.getHeight(), borderPixels(),
            shownFrame.width, shownFrame.height, shownFrame.rotation);
    }

    private void focusOnPressedSpot() {
        CameraService service = CameraService.current;
        if (view != null && pressedSpot != null && service != null && service.focusOn(pressedSpot)) {
            FocusRing.showOn(image, pressedX, pressedY, density);
        }
    }

    private void dragBox(MotionEvent motion) {
        int type = motion.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN) {
            startRawX = motion.getRawX();
            startRawY = motion.getRawY();
            startLayoutX = layout.x;
            startLayoutY = layout.y;
        } else if (type == MotionEvent.ACTION_MOVE && view != null) {
            Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
            int maximumX = screen.width() - layout.width;
            int maximumY = screen.height() - layout.height;
            layout.x = Math.max(0, Math.min(maximumX, startLayoutX + (int) (motion.getRawX() - startRawX)));
            layout.y = Math.max(0, Math.min(maximumY, startLayoutY + (int) (motion.getRawY() - startRawY)));
            windowManager.updateViewLayout(view, layout);
        }
    }
}
