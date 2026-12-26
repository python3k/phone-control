package local.pcphone;

import android.graphics.Canvas;
import android.graphics.Paint;

// The yellow dot at the feet of the figure being placed: a small ring in the focus ring's yellow with a dark halo and a
// filled centre when it stands on a surface ARCore found; thin, dimmed and hollow when no surface was found and the
// distance is a guess. The overlay draws it in both drawing paths (CPU and GPU), on the feet as each AR frame shows them.
final class PlacingDot {

    static final float SIZE_DP = 14;
    static final float RING_DP = 3;
    static final float GUESSED_RING_DP = 1.5f;
    static final float HALO_DP = 2;
    static final float CENTRE_DP = 2.5f;
    static final int HALO = 0x66000000;
    static final int GUESSED_ALPHA = 140;

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centre = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    PlacingDot(float density) {
        this.density = density;
        ring.setStyle(Paint.Style.STROKE);
        halo.setStyle(Paint.Style.STROKE);
        halo.setColor(HALO);
        centre.setStyle(Paint.Style.FILL);
        centre.setColor(FocusRing.COLOUR);
    }

    void draw(Canvas canvas, float x, float y, boolean guessed) {
        float stroke = (guessed ? GUESSED_RING_DP : RING_DP) * density;
        float radius = (SIZE_DP * density - stroke) / 2;
        halo.setStrokeWidth(stroke + 2 * HALO_DP * density);
        canvas.drawCircle(x, y, radius, halo);
        ring.setColor(FocusRing.COLOUR);
        ring.setStrokeWidth(stroke);
        ring.setAlpha(guessed ? GUESSED_ALPHA : 255);
        canvas.drawCircle(x, y, radius, ring);
        if (!guessed) {
            canvas.drawCircle(x, y, CENTRE_DP * density, centre);
        }
    }
}
