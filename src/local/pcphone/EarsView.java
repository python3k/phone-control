package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

// The robot's ears on the bubble, as in the robot-ears mockup (v3, E2_WAVES): two sound-wave arcs outside each of the
// robot's own side ears. White while idle; while Whisper transcribes, the side ears and the waves turn the fists' red
// and glow like the fists. Covers the whole bubble and maps the robot glyph's 24-unit grid the same way GlyphView
// does, so the side ears land exactly on the glyph's own.
final class EarsView extends View {

    private static final float GRID = 24f;
    private static final float EAR_TOP = 10.5f;
    private static final float EAR_BOTTOM = 15f;
    private static final float LEFT_EAR_OUTER = 2.4f;
    private static final float RIGHT_EAR_OUTER = 21.6f;
    private static final float EAR_WIDTH = 2.2f;
    private static final float WAVE_Y = 12.75f;
    private static final float WAVE_CENTRE_OFFSET = 0.6f;
    private static final float WAVE_WIDTH = 1f;
    private static final float[] WAVE_RADII = {1.9f, 3.9f};
    private static final float[] WAVE_SWEEPS = {100f, 80f};
    private static final float OUTLINE = 0.9f;
    private static final float GLOW_RADIUS = 4.6f;
    private static final float GLOW_OFFSET = 1.6f;
    private static final int WHITE = 0xFFFFFFFF;

    private final float iconSizePx;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean lit;
    private int litColour = 0xFFFF1744;
    private int glowColour = 0xFFFFC400;

    EarsView(Context context, float iconSizePx) {
        super(context);
        this.iconSizePx = iconSizePx;
        fill.setStyle(Paint.Style.FILL);
        wave.setStyle(Paint.Style.STROKE);
        wave.setStrokeCap(Paint.Cap.ROUND);
    }

    void setLook(int colour, int glowingColour) {
        litColour = colour;
        glowColour = glowingColour;
        invalidate();
    }

    void setLit(boolean wanted) {
        if (wanted == lit) {
            return;
        }
        lit = wanted;
        invalidate();
    }

    boolean lit() {
        return lit;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float unit = iconSizePx / GRID;
        canvas.save();
        canvas.translate((getWidth() - iconSizePx) / 2f, (getHeight() - iconSizePx) / 2f);
        canvas.scale(unit, unit);
        for (int side = 0; side < 2; side++) {
            boolean left = side == 0;
            if (lit) {
                drawGlow(canvas, left);
                drawEar(canvas, left, WHITE, OUTLINE, WAVE_WIDTH + 2 * OUTLINE);
                drawEar(canvas, left, litColour, 0f, WAVE_WIDTH);
            } else {
                drawWaves(canvas, left, WHITE, WAVE_WIDTH);
            }
        }
        canvas.restore();
    }

    private void drawGlow(Canvas canvas, boolean left) {
        float x = left ? LEFT_EAR_OUTER - GLOW_OFFSET : RIGHT_EAR_OUTER + GLOW_OFFSET;
        int inner = (glowColour & 0x00FFFFFF) | (170 << 24);
        glowPaint.setShader(new RadialGradient(x, WAVE_Y, GLOW_RADIUS, new int[] {inner, inner, glowColour & 0x00FFFFFF},
            new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, WAVE_Y, GLOW_RADIUS, glowPaint);
    }

    private void drawEar(Canvas canvas, boolean left, int colour, float grow, float waveWidth) {
        fill.setColor(colour);
        float outer = left ? LEFT_EAR_OUTER : RIGHT_EAR_OUTER - EAR_WIDTH;
        rect.set(outer - grow, EAR_TOP - grow, outer + EAR_WIDTH + grow, EAR_BOTTOM + grow);
        canvas.drawRoundRect(rect, 0.8f + grow, 0.8f + grow, fill);
        drawWaves(canvas, left, colour, waveWidth);
    }

    private void drawWaves(Canvas canvas, boolean left, int colour, float width) {
        wave.setColor(colour);
        wave.setStrokeWidth(width);
        float centre = left ? LEFT_EAR_OUTER - WAVE_CENTRE_OFFSET : RIGHT_EAR_OUTER + WAVE_CENTRE_OFFSET;
        for (int index = 0; index < WAVE_RADII.length; index++) {
            float radius = WAVE_RADII[index];
            float sweep = WAVE_SWEEPS[index];
            rect.set(centre - radius, WAVE_Y - radius, centre + radius, WAVE_Y + radius);
            canvas.drawArc(rect, (left ? 180f : 0f) - sweep / 2f, sweep, false, wave);
        }
    }
}
