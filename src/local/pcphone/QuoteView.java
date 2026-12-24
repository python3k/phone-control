package local.pcphone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

// A quoted message: an accent bar on the left, who wrote it, and the quoted words. Used in the reply strip above the
// input field and on top of a sent reply.
final class QuoteView {

    static final int ACCENT = Color.parseColor("#8AB4F8");
    private static final int QUOTE_TEXT = Color.parseColor("#CFD3FF");

    private QuoteView() {
    }

    static LinearLayout create(Context context, String heading, String quoted, boolean oneLine, int background) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout quote = new LinearLayout(context);
        quote.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(6 * density);
        quote.setBackground(shape);
        View bar = new View(context);
        bar.setBackgroundColor(ACCENT);
        quote.addView(bar, new LinearLayout.LayoutParams(Math.round(3 * density), LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8 * density);
        words.setPadding(pad, Math.round(4 * density), pad, Math.round(4 * density));
        TextView who = new TextView(context);
        who.setText(heading);
        who.setTextSize(oneLine ? 12 : 11);
        who.setTextColor(ACCENT);
        who.setTypeface(Typeface.DEFAULT_BOLD);
        words.addView(who);
        TextView said = new TextView(context);
        said.setText(quoted);
        said.setTextSize(oneLine ? 12 : 13);
        said.setTextColor(QUOTE_TEXT);
        if (oneLine) {
            said.setSingleLine(true);
            said.setEllipsize(TextUtils.TruncateAt.END);
        }
        words.addView(said);
        quote.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return quote;
    }
}
