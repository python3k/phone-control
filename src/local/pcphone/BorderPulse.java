package local.pcphone;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.view.View;
import android.view.WindowManager;

// A white border that pulses once around the whole screen after an AI took a screenshot. Shown only after the capture,
// so it never appears in the screenshot itself. It lets every touch through.
final class BorderPulse extends View {

    private static final long PULSE_MS = 600;
    private static final float BORDER_DP = 5f;

    private final WindowManager windowManager;
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean shown;

    BorderPulse(Context context, WindowManager windowManager) {
        super(context);
        this.windowManager = windowManager;
        border.setStyle(Paint.Style.STROKE);
        border.setColor(0xFFFFFFFF);
        border.setStrokeWidth(BORDER_DP * context.getResources().getDisplayMetrics().density);
        border.setAlpha(0);
    }

    void play() {
        if (shown) {
            return;
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        windowManager.addView(this, params);
        shown = true;
        ValueAnimator pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setDuration(PULSE_MS);
        pulse.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            float strength = progress < 0.3f ? progress / 0.3f : (1f - progress) / 0.7f;
            border.setAlpha(Math.round(255 * strength));
            invalidate();
        });
        pulse.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                windowManager.removeView(BorderPulse.this);
                shown = false;
            }
        });
        pulse.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float half = border.getStrokeWidth() / 2f;
        canvas.drawRect(half, half, getWidth() - half, getHeight() - half, border);
    }
}
