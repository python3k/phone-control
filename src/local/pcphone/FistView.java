package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

// One of the robot's hands on the floating bubble: a fist hanging down from the wrist, seen from the front (wrist,
// back of the hand, four rolled fingers, thumb across; drawn upright and flipped), drawn on a 24-unit grid and previewed at real size before use, with a glow around it.
final class FistView extends View {

    private static final float GRID = 24f;
    private static final float ART = 0.82f;
    private static final float EDGE = 1.3f;
    private static final float FINGER_WIDTH = 3.6f;
    private static final float[] FINGERS_X = {5f, 8.6f, 12.2f, 15.8f};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        canvas.scale(mirrored ? -1f : 1f, -1f, GRID / 2f, GRID / 2f);
        fill.setColor(colour);
        part(canvas, 8.5f, 16f, 15.5f, 23f, 1.5f);
        part(canvas, 5f, 9f, 19f, 18.5f, 3.5f);
        for (int index = 0; index < FINGERS_X.length; index++) {
            float top = index == 0 || index == FINGERS_X.length - 1 ? 5.6f : 5f;
            part(canvas, FINGERS_X[index], top, FINGERS_X[index] + FINGER_WIDTH, 13.5f, FINGER_WIDTH / 2f);
        }
        part(canvas, 4.4f, 12.4f, 15f, 16f, 1.8f);
        canvas.restore();
    }

    // Each part gets a white edge first and its fill on top, so later parts are outlined against earlier ones.
    private void part(Canvas canvas, float left, float top, float right, float bottom, float radius) {
        rect.set(left - EDGE, top - EDGE, right + EDGE, bottom + EDGE);
        canvas.drawRoundRect(rect, radius + EDGE, radius + EDGE, edge);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, fill);
    }
}
