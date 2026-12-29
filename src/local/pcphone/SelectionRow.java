package local.pcphone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

// One chat bubble in selection mode: a round mark in front of it, and a tap anywhere on the row toggles it. The row
// takes every touch, so links, pictures and text selection inside the bubble do not react while selecting.
final class SelectionRow extends LinearLayout {

    static final int MARK_DP = 22;
    static final float DESELECTED_ALPHA = 0.45f;

    private final Mark mark;
    private final View bubble;
    private final GradientDrawable shape;
    private final int ringPx;

    SelectionRow(Context context, View bubble, GradientDrawable shape, boolean alignEnd, int markGapPx) {
        super(context);
        this.bubble = bubble;
        this.shape = shape;
        ringPx = Math.round(2 * context.getResources().getDisplayMetrics().density);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int markPx = Math.round(MARK_DP * context.getResources().getDisplayMetrics().density);
        mark = new Mark(context);
        LayoutParams markPlace = new LayoutParams(markPx, markPx);
        markPlace.setMarginEnd(markGapPx);
        addView(mark, markPlace);
        FrameLayout lane = new FrameLayout(context);
        lane.addView(bubble, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            alignEnd ? Gravity.END : Gravity.START));
        addView(lane, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
    }

    void show(boolean selected) {
        mark.selected = selected;
        mark.invalidate();
        bubble.setAlpha(selected ? 1f : DESELECTED_ALPHA);
        shape.setStroke(selected ? ringPx : 0, QuoteView.ACCENT);
        setContentDescription(selected ? "Selected, tap to keep this message" : "Not selected, tap to select this message");
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return true;
    }

    private static final class Mark extends View {

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean selected;

        Mark(Context context) {
            super(context);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
        }

        // On a 24-unit grid, like GlyphView: a filled accent disc with a dark tick, or an empty grey ring.
        @Override
        protected void onDraw(Canvas canvas) {
            float unit = Math.min(getWidth(), getHeight()) / 24f;
            canvas.save();
            canvas.scale(unit, unit);
            if (selected) {
                fill.setColor(QuoteView.ACCENT);
                canvas.drawCircle(12f, 12f, 11f, fill);
                line.setColor(0xFF14141F);
                line.setStrokeWidth(2.6f);
                Path tick = new Path();
                tick.moveTo(6.8f, 12.4f);
                tick.lineTo(10.4f, 16f);
                tick.lineTo(17.4f, 8.6f);
                canvas.drawPath(tick, line);
            } else {
                line.setColor(0xFF8A8AA8);
                line.setStrokeWidth(2f);
                canvas.drawCircle(12f, 12f, 10f, line);
            }
            canvas.restore();
        }
    }
}
