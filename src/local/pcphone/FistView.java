package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

// One of the robot's hands on the floating bubble: a small fist seen from the front, knuckles up, with a glow around it.
final class FistView extends View {

    private static final float GRID = 24f;
    private static final float FIST_SIZE = 14f;
    private static final float[] KNUCKLES_X = {7.2f, 10.4f, 13.6f, 16.8f};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setColor(0x66000000);
        edge.setStyle(Paint.Style.STROKE);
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
            int alpha = (int) (glow * 200);
            int inner = (glowColour & 0x00FFFFFF) | (alpha << 24);
            glowPaint.setShader(new RadialGradient(getWidth() / 2f, getHeight() / 2f, size / 2f,
                new int[] {inner, inner, glowColour & 0x00FFFFFF}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, size / 2f, glowPaint);
        }
        float unit = size * (FIST_SIZE / GRID) / GRID;
        canvas.save();
        canvas.translate((getWidth() - GRID * unit) / 2f, (getHeight() - GRID * unit) / 2f);
        canvas.scale(unit, unit);
        if (mirrored) {
            canvas.scale(-1f, 1f, GRID / 2f, GRID / 2f);
        }
        fill.setColor(colour);
        edge.setStrokeWidth(1.4f);
        rect.set(5.2f, 8f, 18.8f, 20.5f);
        canvas.drawRoundRect(rect, 3.2f, 3.2f, edge);
        for (float x : KNUCKLES_X) {
            canvas.drawCircle(x, 8.6f, 2f, edge);
        }
        canvas.drawRoundRect(rect, 3.2f, 3.2f, fill);
        for (float x : KNUCKLES_X) {
            canvas.drawCircle(x, 8.6f, 2f, fill);
        }
        line.setStrokeWidth(0.9f);
        for (int index = 1; index < KNUCKLES_X.length; index++) {
            float x = (KNUCKLES_X[index - 1] + KNUCKLES_X[index]) / 2f;
            canvas.drawLine(x, 8.4f, x, 13f, line);
        }
        rect.set(5.6f, 13.6f, 14.8f, 17.4f);
        canvas.drawRoundRect(rect, 1.9f, 1.9f, line);
        canvas.restore();
    }
}
