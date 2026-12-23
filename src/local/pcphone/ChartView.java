package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

// Draws a ChartSpec in a chat bubble: as wide as the bubble may grow, a fixed height. A line scales to its own range;
// bars start at zero, negative bars in red.
final class ChartView extends View {

    private static final int HEIGHT_DP = 150;
    private static final int BACKGROUND = Color.parseColor("#1A1A26");
    private static final int GRID = Color.parseColor("#33334A");
    private static final int LINE = Color.parseColor("#82B1FF");
    private static final int NEGATIVE = Color.parseColor("#FF5252");
    private static final int LABEL = Color.parseColor("#8A8AA8");
    private static final int VALUE = Color.parseColor("#DDDDDD");

    private final ChartSpec chart;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    ChartView(Context context, ChartSpec chart) {
        super(context);
        this.chart = chart;
        this.density = context.getResources().getDisplayMetrics().density;
        text.setTextSize(11 * density);
        setContentDescription(chart.title);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Math.round(280 * density) : MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Math.round(HEIGHT_DP * density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float pad = 8 * density;
        float labelBand = 16 * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BACKGROUND);
        rect.set(0, 0, width, height);
        canvas.drawRoundRect(rect, pad, pad, paint);
        float left = pad;
        float right = width - pad;
        float top = pad + 12 * density;
        float bottom = height - labelBand - pad / 2;
        int count = chart.values.size();
        float low = Float.MAX_VALUE;
        float high = -Float.MAX_VALUE;
        for (float value : chart.values) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        if (chart.kind == ChartSpec.Kind.BARS) {
            low = Math.min(0f, low);
            high = Math.max(0f, high);
        } else {
            float margin = (high - low) * 0.08f;
            low -= margin;
            high += margin;
        }
        if (high - low < 1e-6f) {
            high = low + 1f;
        }
        paint.setColor(GRID);
        paint.setStrokeWidth(density);
        for (int line = 0; line < 3; line++) {
            float y = top + line * (bottom - top) / 2f;
            canvas.drawLine(left, y, right, y, paint);
        }
        if (chart.kind == ChartSpec.Kind.LINE) {
            path.reset();
            for (int index = 0; index < count; index++) {
                float x = left + index * (right - left) / (count - 1);
                float y = yOf(chart.values.get(index), low, high, top, bottom);
                if (index == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f * density);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(LINE);
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(right, yOf(chart.values.get(count - 1), low, high, top, bottom), 4 * density, paint);
        } else {
            float slot = (right - left) / count;
            float zero = yOf(0f, low, high, top, bottom);
            for (int index = 0; index < count; index++) {
                float value = chart.values.get(index);
                float y = yOf(value, low, high, top, bottom);
                paint.setColor(value < 0 ? NEGATIVE : LINE);
                rect.set(left + index * slot + slot * 0.15f, Math.min(y, zero), left + (index + 1) * slot - slot * 0.15f, Math.max(y, zero));
                canvas.drawRoundRect(rect, 2 * density, 2 * density, paint);
            }
        }
        text.setColor(VALUE);
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(number(chart.values.get(count - 1)), right, pad + 8 * density, text);
        text.setColor(LABEL);
        drawLabel(canvas, 0, Paint.Align.LEFT, left, height - pad / 2);
        if (count > 2) {
            drawLabel(canvas, count / 2, Paint.Align.CENTER, centreOf(count / 2, count, left, right), height - pad / 2);
        }
        if (count > 1) {
            drawLabel(canvas, count - 1, Paint.Align.RIGHT, right, height - pad / 2);
        }
    }

    private float centreOf(int index, int count, float left, float right) {
        if (chart.kind == ChartSpec.Kind.LINE) {
            return left + index * (right - left) / (count - 1);
        }
        float slot = (right - left) / count;
        return left + index * slot + slot / 2f;
    }

    private void drawLabel(Canvas canvas, int index, Paint.Align align, float x, float y) {
        text.setTextAlign(align);
        canvas.drawText(chart.labels.get(index), x, y, text);
    }

    private static float yOf(float value, float low, float high, float top, float bottom) {
        return bottom - (value - low) / (high - low) * (bottom - top);
    }

    private static String number(float value) {
        return value == Math.rint(value) && Math.abs(value) < 1e9 ? String.valueOf((long) value) : String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
