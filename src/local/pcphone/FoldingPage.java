package local.pcphone;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

final class FoldingPage extends LinearLayout {

    static final long FOLD_MS = 150;

    private View pane;
    private IntConsumer expandedHeightChanged;
    private int expandedHeight = -1;
    private int reportedHeight = -1;
    private float paneShown = 1f;
    private boolean folded;
    private boolean paneFills;
    private int headerFreed;
    private ValueAnimator fold;

    FoldingPage(Context context) {
        super(context);
        setOrientation(VERTICAL);
    }

    void addFoldingPane(View pane, IntConsumer expandedHeightChanged) {
        this.pane = pane;
        this.expandedHeightChanged = expandedHeightChanged;
        addView(pane, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
    }

    // The header above the pane is this much lower than it used to be; the expanded pane takes it.
    void headerFreed(int pixels) {
        headerFreed = pixels;
        requestLayout();
    }

    boolean folded() {
        return folded;
    }

    // The pane alone fills the page; the other rows get no room, so they are neither drawn nor touched.
    void fillWithPane(boolean fill) {
        if (fill != paneFills) {
            paneFills = fill;
            requestLayout();
        }
    }

    boolean paneFills() {
        return paneFills;
    }

    void fold(boolean fold, Runnable done) {
        if (fold == folded) {
            return;
        }
        folded = fold;
        ValueAnimator running = this.fold;
        this.fold = null;
        if (running != null) {
            running.cancel();
        }
        ValueAnimator animator = ValueAnimator.ofFloat(paneShown, fold ? 0f : 1f);
        animator.setDuration(FOLD_MS);
        animator.addUpdateListener(step -> {
            paneShown = (float) step.getAnimatedValue();
            requestLayout();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (FoldingPage.this.fold == animation) {
                    FoldingPage.this.fold = null;
                    done.run();
                }
            }
        });
        this.fold = animator;
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (pane != null && paneFills) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            report(height);
            pane.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            setMeasuredDimension(width, height);
            return;
        }
        if (pane != null) {
            int expanded = PaneFoldRule.expandedHeight(MeasureSpec.getSize(heightMeasureSpec), headerFreed);
            if (!folded && expanded != expandedHeight) {
                expandedHeight = expanded;
            }
            if (!folded || reportedHeight != expandedHeight) {
                report(expandedHeight);
            }
            pane.getLayoutParams().height = PaneFoldRule.shownHeight(expanded, paneShown);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (pane == null || !paneFills) {
            super.onLayout(changed, left, top, right, bottom);
            return;
        }
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child == pane) {
                child.layout(0, 0, right - left, bottom - top);
            } else {
                child.layout(0, 0, 0, 0);
            }
        }
    }

    private void report(int paneHeight) {
        if (paneHeight != reportedHeight && paneHeight >= 0) {
            reportedHeight = paneHeight;
            expandedHeightChanged.accept(paneHeight);
        }
    }
}
