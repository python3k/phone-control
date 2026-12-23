package local.pcphone;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

// Holds one chat bubble: as wide as its content needs, at most the given share of the width the chat actually has.
// Measured from the parent at every layout, so it follows any screen size, rotation, split screen or folding phone.
final class BubbleFrame extends FrameLayout {

    private final float maxShare;

    BubbleFrame(Context context, View bubble, float maxShare) {
        super(context);
        this.maxShare = maxShare;
        addView(bubble, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int limit = (int) (MeasureSpec.getSize(widthMeasureSpec) * maxShare);
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
