package local.pcphone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class JobViews {

    static final int BACKGROUND = Color.parseColor("#14141F");
    static final int CARD = Color.parseColor("#1E1E2C");
    static final int CARD_LINE = Color.parseColor("#33334A");
    static final int TEXT = Color.WHITE;
    static final int HINT = Color.parseColor("#8A8AA8");
    static final int GREEN = Color.parseColor("#43D17A");
    static final int GREY = Color.parseColor("#6B6B80");
    static final int PRIMARY = Color.parseColor("#2E4A7A");
    static final int RED = 0xFFC62828;
    static final int ERROR = Color.parseColor("#FF8A80");
    private static final int AMBER = Color.parseColor("#F4B400");
    private static final int BLUE = Color.parseColor("#5C8DEB");

    private final Context context;

    JobViews(Context context) {
        this.context = context;
    }

    int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density);
    }

    TextView text(String value, int sizeSp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        return view;
    }

    TextView label(String value) {
        TextView label = text(value, 13, HINT);
        label.setPadding(0, dp(16), 0, dp(6));
        return label;
    }

    TextView box(String value) {
        TextView box = text(value, 15, TEXT);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.setBackground(rounded(CARD, 12));
        box.setTextIsSelectable(true);
        return box;
    }

    GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        return shape;
    }

    View dot(int color) {
        View dot = new View(context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        dot.setBackground(circle);
        return dot;
    }

    LinearLayout sessionLine(String session, boolean connected, boolean sayState) {
        LinearLayout line = new LinearLayout(context);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(dot(connected ? GREEN : GREY), new LinearLayout.LayoutParams(dp(10), dp(10)));
        TextView name = text(session, 15, TEXT);
        name.setPadding(dp(8), 0, dp(8), 0);
        line.addView(name);
        if (sayState) {
            line.addView(text(connected ? "connected" : "not connected", 13, HINT));
        }
        return line;
    }

    TextView chip(Occurrence occurrence, ScheduledJob job, long now) {
        String label = occurrence.status == OccurrenceStatus.SNOOZED
            ? "snoozed until " + JobTimeText.shown(occurrence.snoozedUntil, job.rule.zone, now) : occurrence.status.label();
        int color = statusColor(occurrence.status);
        TextView chip = text(label, 12, color);
        chip.setPadding(dp(10), dp(3), dp(10), dp(3));
        GradientDrawable shape = rounded(Color.TRANSPARENT, 12);
        shape.setStroke(dp(1), color);
        chip.setBackground(shape);
        return chip;
    }

    TextView button(String label, int color, View.OnClickListener onClick) {
        TextView button = text(label, 15, TEXT);
        button.setGravity(Gravity.CENTER);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(rounded(color, 24));
        button.setOnClickListener(onClick);
        return button;
    }

    LinearLayout topBar(String title, View.OnClickListener onBack, View extra) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(28), dp(8), dp(8));
        GlyphView arrow = new GlyphView(context);
        arrow.setGlyph(GlyphView.Glyph.BACK);
        FrameLayout back = new FrameLayout(context);
        back.addView(arrow, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        back.setContentDescription("Back");
        back.setOnClickListener(onBack);
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = text(title, 20, TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(dp(4), 0, dp(4), 0);
        bar.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (extra != null) {
            bar.addView(extra, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        return bar;
    }

    TextView iconButton(String glyph, String description, View.OnClickListener onClick) {
        TextView icon = text(glyph, 22, TEXT);
        icon.setGravity(Gravity.CENTER);
        icon.setContentDescription(description);
        icon.setOnClickListener(onClick);
        return icon;
    }

    LinearLayout.LayoutParams weighted(int leftMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(leftMarginDp), 0, 0, 0);
        return params;
    }

    private static int statusColor(OccurrenceStatus status) {
        switch (status) {
            case DUE:
                return AMBER;
            case MISSED:
                return ERROR;
            case SNOOZED:
                return BLUE;
            case EXECUTED:
                return GREEN;
            default:
                return HINT;
        }
    }
}
