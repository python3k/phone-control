package local.pcphone;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

// A tap on a chat bubble outlines it and shows Copy, Reply, Thread (main chat) and Delete under it, for one bubble at a
// time. A tap anywhere else closes them. The open bubble is known by its message, so it stays open when the chat is drawn again.
final class BubbleActions {

    private static final class Bubble {
        final String key;
        final LinearLayout holder;
        final View body;
        final GradientDrawable shape;
        final Runnable copy;
        final Runnable reply;
        final Runnable thread;
        final Runnable delete;

        Bubble(String key, LinearLayout holder, View body, GradientDrawable shape, Runnable copy, Runnable reply, Runnable thread,
               Runnable delete) {
            this.key = key;
            this.holder = holder;
            this.body = body;
            this.shape = shape;
            this.copy = copy;
            this.reply = reply;
            this.thread = thread;
            this.delete = delete;
        }
    }

    private final Context context;
    private final float density;
    private final int buttonColour;
    private final int touchSlop;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String pickedKey;
    private Bubble picked;
    private View row;
    private float downX;
    private float downY;

    BubbleActions(Context context, int buttonColour) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
        this.buttonColour = buttonColour;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    static String key(SessionDirectory.Message message) {
        return "m" + message.id;
    }

    // reply and thread are null where they do not apply (a message in a thread).
    Runnable bind(String key, LinearLayout holder, View body, GradientDrawable shape, Runnable copy, Runnable reply, Runnable thread,
                  Runnable delete) {
        Bubble bubble = new Bubble(key, holder, body, shape, copy, reply, thread, delete);
        if (key.equals(pickedKey)) {
            open(bubble);
        }
        return () -> toggle(bubble);
    }

    void chatRedrawn() {
        picked = null;
        row = null;
    }

    void forget() {
        close();
        pickedKey = null;
    }

    void touched(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
            return;
        }
        if (event.getActionMasked() != MotionEvent.ACTION_UP || picked == null
            || Math.abs(event.getRawX() - downX) > touchSlop || Math.abs(event.getRawY() - downY) > touchSlop
            || inside(picked.body, event) || inside(row, event)) {
            return;
        }
        String keyAtTap = pickedKey;
        main.post(() -> {
            if (keyAtTap.equals(pickedKey)) {
                forget();
            }
        });
    }

    private void toggle(Bubble bubble) {
        boolean same = bubble.key.equals(pickedKey);
        forget();
        if (!same) {
            open(bubble);
        }
    }

    private void open(Bubble bubble) {
        pickedKey = bubble.key;
        picked = bubble;
        bubble.shape.setStroke(px(2), QuoteView.ACCENT);
        row = actionsRow(bubble);
        bubble.holder.addView(row, 1);
    }

    private void close() {
        if (picked != null) {
            picked.shape.setStroke(0, 0);
            picked.holder.removeView(row);
        }
        picked = null;
        row = null;
    }

    private View actionsRow(Bubble bubble) {
        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(button("\u29C9 Copy", "Copy the whole message", () -> {
            forget();
            bubble.copy.run();
        }));
        if (bubble.reply != null) {
            buttons.addView(button("\u21A9 Reply", "Reply to this message", () -> {
                forget();
                bubble.reply.run();
            }), gap());
        }
        if (bubble.thread != null) {
            buttons.addView(button("\uD83D\uDCAC Thread", "Reply in a thread under this message", () -> {
                forget();
                bubble.thread.run();
            }), gap());
        }
        buttons.addView(deleteButton(() -> {
            forget();
            bubble.delete.run();
        }), gap());
        HorizontalScrollView narrowScreen = new HorizontalScrollView(context);
        narrowScreen.setHorizontalScrollBarEnabled(false);
        narrowScreen.addView(buttons);
        return narrowScreen;
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(48));
        gap.setMarginStart(px(6));
        return gap;
    }

    private View deleteButton(Runnable action) {
        LinearLayout button = new LinearLayout(context);
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinimumHeight(px(48));
        button.setContentDescription("Delete this message");
        GlyphView trash = new GlyphView(context);
        trash.setGlyph(GlyphView.Glyph.TRASH);
        trash.setBackdrop(buttonColour);
        button.addView(trash, new LinearLayout.LayoutParams(px(17), px(17)));
        TextView label = new TextView(context);
        label.setText("Delete");
        label.setTextSize(13);
        label.setTextColor(0xFFFFFFFF);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams afterIcon = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        afterIcon.setMarginStart(px(4));
        button.addView(label, afterIcon);
        button.setBackground(new InsetDrawable(pill(), 0, px(7), 0, px(7)));
        button.setPadding(px(10), 0, px(12), 0);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private GradientDrawable pill() {
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(buttonColour);
        pill.setCornerRadius(px(16));
        return pill;
    }

    // The pill is drawn smaller than the 48 dp touch target around it.
    private View button(String label, String description, Runnable action) {
        TextView button = new TextView(context);
        button.setText(label);
        button.setTextSize(13);
        button.setTextColor(0xFFFFFFFF);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(px(48));
        button.setContentDescription(description);
        button.setBackground(new InsetDrawable(pill(), 0, px(7), 0, px(7)));
        button.setPadding(px(12), 0, px(12), 0);
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(48)));
        return button;
    }

    private static boolean inside(View view, MotionEvent event) {
        Rect area = new Rect();
        return view != null && view.getGlobalVisibleRect(area) && area.contains((int) event.getRawX(), (int) event.getRawY());
    }

    private int px(int dp) {
        return Math.round(dp * density);
    }
}
