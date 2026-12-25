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
    private float paneShown = 1f;
    private boolean folded;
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

    boolean folded() {
        return folded;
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
        if (pane != null) {
            int expanded = PaneFoldRule.expandedHeight(MeasureSpec.getSize(heightMeasureSpec));
            if (!folded && expanded != expandedHeight) {
                expandedHeight = expanded;
                expandedHeightChanged.accept(expanded);
            }
            pane.getLayoutParams().height = PaneFoldRule.shownHeight(expanded, paneShown);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
