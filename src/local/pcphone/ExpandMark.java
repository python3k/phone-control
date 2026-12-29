package local.pcphone;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

// The small expand mark in the lower-right corner of a 3D picture in the chat: two white arrows pointing out to
// opposite corners on a translucent dark circle, drawn on a 24-unit grid SIZE_DP across. It only marks that a tap opens
// the full-screen viewer; the tap itself belongs to the whole picture.
final class ExpandMark {

    static final float SIZE_DP = 28f;
    static final float MARGIN_DP = 8f;
    private static final float[][] STROKES = {
        {7.5f, 16.5f, 16.5f, 7.5f},
        {16.5f, 7.5f, 11.5f, 7.5f}, {16.5f, 7.5f, 16.5f, 12.5f},
        {7.5f, 16.5f, 12.5f, 16.5f}, {7.5f, 16.5f, 7.5f, 11.5f},
    };

    private final float density;
    private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrows = new Paint(Paint.ANTI_ALIAS_FLAG);

    ExpandMark(float density) {
        this.density = density;
        circle.setColor(Color.argb(140, 0, 0, 0));
        arrows.setColor(Color.WHITE);
        arrows.setStyle(Paint.Style.STROKE);
        arrows.setStrokeCap(Paint.Cap.ROUND);
    }

    void draw(Canvas canvas, RectF picture) {
        float size = SIZE_DP * density;
        float unit = size / 24f;
        float left = picture.right - MARGIN_DP * density - size;
        float top = picture.bottom - MARGIN_DP * density - size;
        canvas.drawCircle(left + 12 * unit, top + 12 * unit, 12 * unit, circle);
        arrows.setStrokeWidth(2.2f * unit);
        for (float[] stroke : STROKES) {
            canvas.drawLine(left + stroke[0] * unit, top + stroke[1] * unit, left + stroke[2] * unit, top + stroke[3] * unit, arrows);
        }
    }
}
