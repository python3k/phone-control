package local.pcphone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

final class CameraSwitchButton {

    private static final int RED = 0xFFC62828;
    static final int SEE_THROUGH = 0x66000000;
    private static final float AR_DIMMED = 0.35f;

    private CameraSwitchButton() {
    }

    // One red round button that moves the shared camera to the next back lens (wide, ultra-wide, tele, wide...). It
    // shows the icon of the lens in use, never a number.
    static FrameLayout create(Context context, int sizeDp) {
        return create(context, sizeDp, false);
    }

    // seeThrough: a dark see-through circle laid over the picture (the conversation page), instead of the panel's red.
    static FrameLayout create(Context context, int sizeDp, boolean seeThrough) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout button = new FrameLayout(context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(seeThrough ? SEE_THROUGH : RED);
        if (!seeThrough) {
            circle.setStroke(Math.max(1, (int) density), Color.WHITE);
        }
        button.setBackground(circle);
        GlyphView icon = new GlyphView(context);
        if (seeThrough) {
            icon.setBackdrop(SEE_THROUGH);
        }
        int iconSize = (int) (sizeDp * 0.6f * density);
        button.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        button.setTag(icon);
        show(button);
        button.setOnClickListener(view -> {
            CameraService service = CameraService.current;
            if (service != null) {
                service.switchLens();
            }
        });
        return button;
    }

    static void show(View button) {
        if (button == null || !(button.getTag() instanceof GlyphView)) {
            return;
        }
        CameraLens lens = CameraService.lens;
        GlyphView icon = (GlyphView) button.getTag();
        icon.setGlyph(lens == CameraLens.ULTRA_WIDE ? GlyphView.Glyph.LENS_ULTRA_WIDE
            : lens == CameraLens.TELE ? GlyphView.Glyph.LENS_TELE : GlyphView.Glyph.LENS_WIDE);
        boolean inAr = CameraService.arRunning();
        button.setEnabled(!inAr);
        button.setAlpha(inAr ? AR_DIMMED : 1f);
        button.setContentDescription(inAr ? "Camera lens: not available while AR runs" : "Camera lens: " + lens.label + ". Tap for the next lens");
    }

    static FrameLayout.LayoutParams atRightEdge(Context context, int sizeDp, int marginDp) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams((int) (sizeDp * density), (int) (sizeDp * density));
        place.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        place.setMarginEnd((int) (marginDp * density));
        return place;
    }
}
