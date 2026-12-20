package local.pcphone;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

final class FocusRing {

    private static final int SIZE_DP = 28;
    private static final int STROKE_DP = 2;
    private static final int COLOUR = 0xFFFFC107;
    private static final long SHOWN_MS = 1200;

    private FocusRing() {
    }

    static void showOn(View view, float centerX, float centerY, float density) {
        float radius = SIZE_DP * density / 2;
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke((int) (STROKE_DP * density), COLOUR);
        ring.setBounds((int) (centerX - radius), (int) (centerY - radius), (int) (centerX + radius), (int) (centerY + radius));
        removeFrom(view);
        view.getOverlay().add(ring);
        view.postDelayed(() -> view.getOverlay().remove(ring), SHOWN_MS);
    }

    static void removeFrom(View view) {
        view.getOverlay().clear();
    }
}
