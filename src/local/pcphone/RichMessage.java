package local.pcphone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

// Draws a markdown chat message as views: formatted text, tables and code blocks that scroll sideways so their lines
// keep their width on a narrow phone, charts, images that open full screen on a tap, and sets of views to swipe through.
final class RichMessage {

    private static final int TEXT = Color.WHITE;
    private static final int CODE_BACKGROUND = Color.parseColor("#1A1A26");
    private static final int TABLE_HEADER = Color.parseColor("#33334A");
    private static final int TABLE_LINE = Color.parseColor("#3A3A4E");
    private static final int LINK = Color.parseColor("#82B1FF");
    private static final int CAPTION = Color.parseColor("#8A8AA8");
    private static final float CELL_MAX_SHARE = 0.42f;
    private static final float[] HEADING_SIZES = {20f, 18f, 17f, 16f, 16f, 16f};

    private final Context context;
    private final float density;
    private final int cellMaxWidth;
    private final String key;
    private int viewSets;

    // Long table cells wrap at a share of the window's own width (follows split screen, rotation and folding phones),
    // so a two-column table fits without scrolling; wider tables still scroll sideways.
    RichMessage(Context context) {
        this(context, null);
    }

    // Key names the message, so a set of views keeps the view it shows when the chat is rebuilt or the set is edited.
    RichMessage(Context context, String key) {
        this.context = context;
        this.key = key;
        this.density = context.getResources().getDisplayMetrics().density;
        this.cellMaxWidth = Math.round(context.getResources().getConfiguration().screenWidthDp * CELL_MAX_SHARE * density);
    }

    View render(String markdown) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        for (Markdown.Block block : Markdown.blocks(markdown)) {
            View view = block(block);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(block.kind == Markdown.Kind.CHART || block.kind == Markdown.Kind.IMAGE || block.kind == Markdown.Kind.VIEWS ? LinearLayout.LayoutParams.MATCH_PARENT : LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = column.getChildCount() == 0 ? 0 : dp(block.kind == Markdown.Kind.BULLET || block.kind == Markdown.Kind.NUMBERED ? 2 : 6);
            column.addView(view, params);
        }
        return column;
    }

    private View block(Markdown.Block block) {
        switch (block.kind) {
            case HEADING:
                TextView heading = text(block.text, HEADING_SIZES[block.level - 1]);
                heading.setTypeface(Typeface.DEFAULT_BOLD);
                return heading;
            case BULLET:
                return item("\u2022", block.text, block.level);
            case NUMBERED:
                return item(block.level + ".", block.text, 0);
            case TABLE:
                return table(block);
            case CODE:
                return code(block.text);
            case CHART:
                return chart(ChartSpec.parse(block.text));
            case IMAGE:
                return image(block);
            case VIEWS:
                return views(ViewSet.parse(block.text));
            default:
                return text(block.text, 16f);
        }
    }

    private View views(ViewSet set) {
        ViewSet.Entry model = set.model();
        if (model != null) {
            return new ModelView(context, set.title, model, dp(8));
        }
        return new ViewSetView(context, set, key == null ? null : key + "#" + viewSets++, dp(8));
    }

    private View item(String marker, String text, int depth) {
        LinearLayout row = new LinearLayout(context);
        row.setPadding(dp(4 + 14 * depth), 0, 0, 0);
        TextView mark = new TextView(context);
        mark.setText(marker);
        mark.setTextColor(TEXT);
        mark.setTextSize(16f);
        mark.setMinWidth(dp(18));
        row.addView(mark);
        row.addView(text(text, 16f), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View table(Markdown.Block block) {
        TableLayout table = new TableLayout(context);
        GradientDrawable frame = new GradientDrawable();
        frame.setStroke(dp(1), TABLE_LINE);
        frame.setCornerRadius(dp(8));
        table.setBackground(frame);
        table.setPadding(dp(1), dp(1), dp(1), dp(1));
        for (int index = 0; index < block.rows.size(); index++) {
            TableRow row = new TableRow(context);
            if (index == 0) {
                row.setBackgroundColor(TABLE_HEADER);
            }
            for (String cell : block.rows.get(index)) {
                TextView view = text(cell, 14f);
                view.setMaxWidth(cellMaxWidth);
                view.setPadding(dp(8), dp(6), dp(8), dp(6));
                if (index == 0) {
                    view.setTypeface(Typeface.DEFAULT_BOLD);
                }
                row.addView(view);
            }
            table.addView(row);
        }
        return sideways(table);
    }

    private View chart(ChartSpec spec) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        if (!spec.title.isEmpty()) {
            TextView title = text(spec.title, 15f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            column.addView(title);
        }
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        size.topMargin = dp(4);
        column.addView(new ChartView(context, spec), size);
        return column;
    }

    private View image(Markdown.Block block) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        String hash = ChatImages.storedHash(block.text);
        Bitmap bitmap = hash == null ? null : ChatImageFiles.chatBitmap(context, hash);
        if (bitmap == null) {
            column.addView(caption("image could not be shown"));
        } else {
            ChatImageView view = new ChatImageView(context, bitmap, dp(8), block.alt);
            view.setOnClickListener(tapped -> ImageViewer.show(context, hash, block.alt));
            column.addView(view, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        if (!block.alt.isEmpty()) {
            LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            below.topMargin = dp(4);
            column.addView(caption(block.alt), below);
        }
        return column;
    }

    private TextView caption(String words) {
        TextView view = new TextView(context);
        view.setText(words);
        view.setTextColor(CAPTION);
        view.setTextSize(12f);
        return view;
    }

    private View code(String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(TEXT);
        view.setTextSize(13f);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(false);
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(CODE_BACKGROUND);
        shape.setCornerRadius(dp(8));
        view.setBackground(shape);
        return sideways(view);
    }

    private HorizontalScrollView sideways(View content) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(true);
        scroll.addView(content);
        return scroll;
    }

    private TextView text(String source, float size) {
        TextView view = new TextView(context);
        view.setTextColor(TEXT);
        view.setTextSize(size);
        view.setLinkTextColor(LINK);
        SpannableStringBuilder styled = new SpannableStringBuilder();
        boolean linked = false;
        for (Markdown.Run run : Markdown.runs(source)) {
            int start = styled.length();
            styled.append(run.text);
            int end = styled.length();
            if (run.bold && run.italic) {
                styled.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (run.bold) {
                styled.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (run.italic) {
                styled.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (run.code) {
                styled.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                styled.setSpan(new BackgroundColorSpan(CODE_BACKGROUND), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (run.link != null && (run.link.startsWith("http://") || run.link.startsWith("https://"))) {
                styled.setSpan(new URLSpan(run.link), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                linked = true;
            }
        }
        view.setText(styled);
        if (linked) {
            view.setMovementMethod(LinkMovementMethod.getInstance());
        }
        return view;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
