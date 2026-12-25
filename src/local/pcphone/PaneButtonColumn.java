package local.pcphone;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

// The camera pane's round buttons, top to bottom. When the pane is too low for one column (landscape), they wrap into
// more columns side by side, so every button stays reachable at full size; only the gaps shrink.
final class PaneButtonColumn extends ViewGroup {

    private final int buttonSize;
    private final int widestGap;
    private final int narrowestGap;
    private int rows = 1;
    private int gap;
    private int paneHeight;

    PaneButtonColumn(Context context, int buttonSize, int widestGap, int narrowestGap) {
        super(context);
        this.buttonSize = buttonSize;
        this.widestGap = widestGap;
        this.narrowestGap = narrowestGap;
    }

    // The pane's unfolded height: the layout keeps while the pane folds away.
    void fitTo(int unfoldedPaneHeight) {
        if (unfoldedPaneHeight != paneHeight) {
            paneHeight = unfoldedPaneHeight;
            requestLayout();
        }
    }

    void addButton(View button) {
        addView(button, new LayoutParams(buttonSize, buttonSize));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int shown = shownCount();
        int room = paneHeight > 0 ? paneHeight : MeasureSpec.getSize(heightMeasureSpec);
        rows = PaneFoldRule.rows(room, shown, buttonSize, narrowestGap);
        gap = PaneFoldRule.buttonGap(room, rows, buttonSize, widestGap);
        int columns = PaneFoldRule.columns(shown, rows);
        int exact = MeasureSpec.makeMeasureSpec(buttonSize, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(exact, exact);
        }
        int width = columns * buttonSize + Math.max(0, columns - 1) * widestGap;
        int used = Math.min(shown, rows);
        int height = used * buttonSize + Math.max(0, used - 1) * gap;
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int index = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            int column = index / rows;
            int row = index % rows;
            int x = column * (buttonSize + widestGap);
            int y = row * (buttonSize + gap);
            child.layout(x, y, x + buttonSize, y + buttonSize);
            index++;
        }
    }

    private int shownCount() {
        int shown = 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i).getVisibility() != GONE) {
                shown++;
            }
        }
        return shown;
    }
}
