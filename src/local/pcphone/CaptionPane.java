package local.pcphone;

import android.view.View;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class CaptionPane {

    private static final int HEIGHT_DP = 240;
    private static final int BOTTOM_GAP_DP = 16;
    private static final int PADDING_DP = 12;
    private static final float TEXT_SP = 17f;
    private static final int BACKGROUND = 0xCC000000;
    private static final int NEWEST_COLOUR = 0xFFFFFFFF;
    private static final int OLDER_COLOUR = 0xFFB0B0B0;
    private static final long SLIDE_MS = 250;

    private final WindowManager windowManager;
    private final float density;
    private final LinearLayout lines;
    private final List<TextView> rows = new ArrayList<>();
    private final CaptionSentences sentences = new CaptionSentences();
    private boolean shown;

    CaptionPane(Context context, WindowManager windowManager) {
        this.windowManager = windowManager;
        this.density = context.getResources().getDisplayMetrics().density;
        lines = new LinearLayout(context);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setGravity(Gravity.BOTTOM);
        lines.setBackground(new ColorDrawable(BACKGROUND));
        int padding = dp(PADDING_DP);
        lines.setPadding(padding, padding, padding, padding);
        for (int index = 0; index < CaptionSentences.SHOWN; index++) {
            boolean newestRow = index == CaptionSentences.SHOWN - 1;
            TextView row = line(context, newestRow ? NEWEST_COLOUR : OLDER_COLOUR);
            rows.add(row);
            lines.addView(row);
        }
    }

    void setHiddenForScreenshot(boolean hidden) {
        lines.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    void setVisible(boolean visible) {
        if (visible == shown) {
            return;
        }
        AppLog.info("caption pane " + (visible ? "opened" : "closed"));
        if (visible) {
            windowManager.addView(lines, layout());
        } else {
            windowManager.removeView(lines);
            sentences.clear();
            render();
        }
        shown = visible;
    }

    void addPhrase(String phrase) {
        if (!shown) {
            return;
        }
        sentences.add(phrase);
        render();
        TextView newestRow = rows.get(rows.size() - 1);
        lines.setTranslationY(newestRow.getHeight());
        lines.animate().translationY(0f).setDuration(SLIDE_MS).start();
    }

    private void render() {
        List<String> shownSentences = sentences.shown();
        int emptyRows = rows.size() - shownSentences.size();
        for (int index = 0; index < rows.size(); index++) {
            int sentenceIndex = index - emptyRows;
            rows.get(index).setText(sentenceIndex < 0 ? "" : shownSentences.get(sentenceIndex));
        }
    }

    private TextView line(Context context, int colour) {
        TextView view = new TextView(context);
        view.setTextColor(colour);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        view.setMaxLines(2);
        return view;
    }

    private WindowManager.LayoutParams layout() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(HEIGHT_DP),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.START;
        params.y = dp(BOTTOM_GAP_DP);
        return params;
    }

    private int dp(int value) {
        return (int) (value * density);
    }
}
