package local.pcphone;

import android.graphics.Canvas;
import android.graphics.Paint;

// The yellow dot at the feet of the figure being placed: a small ring in the focus ring's yellow with a dark halo and a
// filled centre when it stands on a surface ARCore found; thin, dimmed and hollow when no surface was found and the
// distance is a guess. The overlay draws it in both drawing paths (CPU and GPU), on the feet as each AR frame shows them.
// Beside it, the handle: for a 3D figure the turn handle, the same dot (same ring, halo and centre, drawn by the same
// code) with two curved arrows around it; for a 2D figure the mirror handle, the same dot with a vertical line through
// it and two small triangles facing apart. At the same height, to the right unless that would leave the picture.
final class PlacingDot {

    static final float SIZE_DP = 14;
    static final float RING_DP = 3;
    static final float GUESSED_RING_DP = 1.5f;
    static final float HALO_DP = 2;
    static final float CENTRE_DP = 2.5f;
    static final int HALO = 0x66000000;
    static final int GUESSED_ALPHA = 140;
    // The turn handle: its centre this far from the dot's centre (about 3 dot radii, so a gap of about one radius
    // between them); tune here after trying it on the phone.
    static final float TURN_HANDLE_DISTANCE_DP = 20;
    // Its curved arrows: their radius from the handle's centre, their stroke, their arrowheads.
    static final float TURN_ARC_RADIUS_DP = 9.5f;
    static final float TURN_ARC_DP = 1.6f;
    static final float TURN_HEAD_DP = 2.4f;
    // A press this close to the handle's centre takes it (a 48 dp target; the dot itself has none: a drag anywhere moves).
    static final float TURN_TOUCH_DP = 24;
    // The mirror handle's triangles, from the ring outwards.
    static final float MIRROR_HEAD_DP = 3;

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

    // The turn handle: the dot as it stands on a surface, and two curved arrows around it, above and below (so they
    // stay clear of the dot beside it), pointing clockwise, in the same yellow over the same dark halo.
    void drawTurnHandle(Canvas canvas, float x, float y) {
        draw(canvas, x, y, false);
        float radius = TURN_ARC_RADIUS_DP * density;
        android.graphics.RectF around = new android.graphics.RectF(x - radius, y - radius, x + radius, y + radius);
        for (int pass = 0; pass < 2; pass++) {
            boolean shade = pass == 0;
            ring.setAlpha(255);
            Paint arc = shade ? halo : ring;
            float width = TURN_ARC_DP * density + (shade ? 2 * HALO_DP * density : 0);
            arc.setStrokeWidth(width);
            arc.setColor(shade ? HALO : FocusRing.COLOUR);
            arc.setStrokeCap(Paint.Cap.ROUND);
            for (float start : new float[] {215f, 35f}) {
                float sweep = 95f;
                canvas.drawArc(around, start, sweep, false, arc);
                double end = Math.toRadians(start + sweep);
                float cos = (float) Math.cos(end);
                float sin = (float) Math.sin(end);
                float px = x + radius * cos;
                float py = y + radius * sin;
                float head = TURN_HEAD_DP * density + (shade ? HALO_DP * density : 0);
                android.graphics.Path tip = new android.graphics.Path();
                tip.moveTo(px - sin * head * 1.3f, py + cos * head * 1.3f);
                tip.lineTo(px + cos * head, py + sin * head);
                tip.lineTo(px - cos * head, py - sin * head);
                tip.close();
                centre.setColor(shade ? HALO : FocusRing.COLOUR);
                canvas.drawPath(tip, centre);
            }
            arc.setStrokeCap(Paint.Cap.BUTT);
        }
        centre.setColor(FocusRing.COLOUR);
    }

    // The mirror handle (2D figures): the dot as it stands on a surface, a vertical line through it (the mirror) and two
    // small triangles beside the ring, facing apart, in the same yellow over the same dark halo.
    void drawMirrorHandle(Canvas canvas, float x, float y) {
        draw(canvas, x, y, false);
        float line = TURN_ARC_RADIUS_DP * density;
        float inner = (SIZE_DP / 2 + 0.8f) * density;
        float outer = inner + MIRROR_HEAD_DP * density;
        float half = MIRROR_HEAD_DP * 0.8f * density;
        for (int pass = 0; pass < 2; pass++) {
            boolean shade = pass == 0;
            ring.setAlpha(255);
            Paint stroke = shade ? halo : ring;
            stroke.setColor(shade ? HALO : FocusRing.COLOUR);
            stroke.setStrokeWidth(TURN_ARC_DP * density + (shade ? 2 * HALO_DP * density : 0));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(x, y - line, x, y - SIZE_DP / 2 * density, stroke);
            canvas.drawLine(x, y + SIZE_DP / 2 * density, x, y + line, stroke);
            stroke.setStrokeCap(Paint.Cap.BUTT);
            float grow = shade ? HALO_DP * density : 0;
            centre.setColor(shade ? HALO : FocusRing.COLOUR);
            for (int side = -1; side <= 1; side += 2) {
                android.graphics.Path tip = new android.graphics.Path();
                tip.moveTo(x + side * (outer + grow), y);
                tip.lineTo(x + side * (inner - grow), y - half - grow);
                tip.lineTo(x + side * (inner - grow), y + half + grow);
                tip.close();
                canvas.drawPath(tip, centre);
            }
        }
        centre.setColor(FocusRing.COLOUR);
    }

    // Where the handle's centre goes across: TURN_HANDLE_DISTANCE_DP right of the dot, or left of it when its
    // arrows would pass right (view pixels; left and right: the visible picture's edges).
    static float turnHandleX(float dotX, float density, float left, float right) {
        float distance = TURN_HANDLE_DISTANCE_DP * density;
        float reach = (TURN_ARC_RADIUS_DP + TURN_HEAD_DP) * density;
        if (dotX + distance + reach <= right || dotX - distance - reach < left) {
            return dotX + distance;
        }
        return dotX - distance;
    }

    // True when a press at (x, y) takes the handle at (handleX, handleY).
    static boolean onTurnHandle(float x, float y, float handleX, float handleY, float density) {
        return Math.hypot(x - handleX, y - handleY) <= TURN_TOUCH_DP * density;
    }
}
