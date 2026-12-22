package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

// One of the robot's hands on the floating bubble: a fist seen from the side, resting at the robot's side (wrist on
// top, back of the hand, two curled finger rows, thumb laid over the top), drawn on a 24-unit grid as previewed in the
// mockup (F5_SIDE_RESTING), with a glow around it.
final class FistView extends View {

    private static final float GRID = 24f;
    private static final float ART = 0.82f;
    private static final float EDGE = 1.3f;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final boolean mirrored;
    private int colour = 0xFF6D4C41;
    private int glowColour = 0xFFFF1744;
    private float glow;

    FistView(Context context, boolean mirrored) {
        super(context);
        this.mirrored = mirrored;
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        edge.setStyle(Paint.Style.FILL);
        edge.setColor(0xFFFFFFFF);
    }

    void setLook(int fistColour, int glowingColour, float glowStrength) {
        colour = fistColour;
        glowColour = glowingColour;
        glow = Math.max(0f, Math.min(1f, glowStrength));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        if (glow > 0f) {
            int alpha = (int) (glow * 170);
            int inner = (glowColour & 0x00FFFFFF) | (alpha << 24);
            glowPaint.setShader(new RadialGradient(getWidth() / 2f, getHeight() / 2f, size / 2f,
                new int[] {inner, inner, glowColour & 0x00FFFFFF}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, size / 2f, glowPaint);
        }
        float unit = size * ART / GRID;
        canvas.save();
        canvas.translate((getWidth() - GRID * unit) / 2f, (getHeight() - GRID * unit) / 2f);
        canvas.scale(unit, unit);
        canvas.scale(mirrored ? 1f : -1f, 1f, GRID / 2f, GRID / 2f);
        fill.setColor(colour);
        part(canvas, 8.8f, 0.6f, 14.2f, 8.5f, 1.6f);
        part(canvas, 6.4f, 6f, 15f, 19.6f, 3.6f);
        part(canvas, 10.6f, 8.8f, 18.4f, 14.6f, 2.9f);
        part(canvas, 9.8f, 13.8f, 17.8f, 20.4f, 3f);
        thumb(canvas, 12.6f, 8f, 17f, 10.6f, 3f);
        canvas.restore();
    }

    private void thumb(Canvas canvas, float x1, float y1, float x2, float y2, float width) {
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(width + 2 * EDGE);
        canvas.drawLine(x1, y1, x2, y2, stroke);
        stroke.setColor(colour);
        stroke.setStrokeWidth(width);
        canvas.drawLine(x1, y1, x2, y2, stroke);
    }

    // Each part gets a white edge first and its fill on top, so later parts are outlined against earlier ones.
    private void part(Canvas canvas, float left, float top, float right, float bottom, float radius) {
        rect.set(left - EDGE, top - EDGE, right + EDGE, bottom + EDGE);
        canvas.drawRoundRect(rect, radius + EDGE, radius + EDGE, edge);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, fill);
    }
}
