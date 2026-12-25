package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

// Draws one target's shapes on a Canvas. It never takes a touch, so taps reach the views below it. It redraws on its
// own only while a stroke is being traced on or fading out; otherwise only when the scene changes.
class DrawingLayer extends View implements DrawingBoard.Surface {

    interface Area {
        // null while there is nothing to draw on (no camera picture yet)
        PictureFit of(int width, int height);
    }

    private static final int LABEL_BACKDROP = 0xB0000000;

    private final Area area;
    private final float density;
    private final float scaledDensity;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<DrawShape> shapes = new ArrayList<>();

    DrawingLayer(Context context, Area area) {
        super(context);
        this.area = area;
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        backdrop.setColor(LABEL_BACKDROP);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override
    public void show(List<DrawShape> scene) {
        shapes = new ArrayList<>(scene);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        PictureFit fit = area.of(getWidth(), getHeight());
        if (fit == null || shapes.isEmpty()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean moving = false;
        canvas.save();
        canvas.clipRect(fit.left, fit.top, fit.left + fit.width, fit.top + fit.height);
        for (DrawShape shape : shapes) {
            float alpha = shape.alphaAt(now);
            if (alpha <= 0f) {
                continue;
            }
            moving |= shape.animatingAt(now);
            drawShape(canvas, shape, fit, alpha, shape.progressAt(now));
        }
        canvas.restore();
        if (moving) {
            postInvalidateOnAnimation();
        }
    }

    private void drawShape(Canvas canvas, DrawShape shape, PictureFit fit, float alpha, float progress) {
        float[] at = ShapePlacement.on(shape, fit);
        stroke.setColor(shape.color);
        stroke.setAlpha(Math.round(alphaOf(shape.color) * alpha));
        stroke.setStrokeWidth(shape.widthDp * density);
        switch (shape.kind) {
            case TEXT:
                drawLabel(canvas, shape.text, at[0], at[1], shape.sizeSp, shape.color, alpha, false);
                return;
            case LINE:
                canvas.drawLine(at[0], at[1], at[0] + (at[2] - at[0]) * progress, at[1] + (at[3] - at[1]) * progress, stroke);
                break;
            default:
                if (shape.hand) {
                    drawStroke(canvas, HandStroke.tracedPart(HandStroke.around(shape.kind, at[0], at[1], at[2], at[3], shape.seed()), progress));
                } else if (shape.kind == DrawShape.Kind.RECT) {
                    canvas.drawRect(at[0], at[1], at[2], at[3], stroke);
                } else {
                    canvas.drawOval(new RectF(at[0], at[1], at[2], at[3]), stroke);
                }
        }
        if (shape.label != null) {
            drawLabel(canvas, shape.label, at[0], at[1], 14f, shape.color, alpha, true);
        }
    }

    private void drawStroke(Canvas canvas, float[] points) {
        if (points.length < 4) {
            return;
        }
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(points[i], points[i + 1]);
        }
        canvas.drawPath(path, stroke);
    }

    // A label sits just above its shape's top-left corner, or just inside when there is no room above.
    private void drawLabel(Canvas canvas, String text, float x, float y, float sizeSp, int color, float alpha, boolean above) {
        words.setTextSize(sizeSp * scaledDensity);
        words.setColor(color);
        words.setAlpha(Math.round(alphaOf(color) * alpha));
        backdrop.setAlpha(Math.round((LABEL_BACKDROP >>> 24) * alpha));
        Paint.FontMetrics metrics = words.getFontMetrics();
        float pad = 3 * density;
        float height = metrics.descent - metrics.ascent + 2 * pad;
        float width = words.measureText(text) + 2 * pad;
        float top = above && y - height >= 0 ? y - height : y;
        canvas.drawRoundRect(new RectF(x, top, x + width, top + height), pad, pad, backdrop);
        canvas.drawText(text, x + pad, top + pad - metrics.ascent, words);
    }

    private static int alphaOf(int argb) {
        return argb >>> 24;
    }
}
