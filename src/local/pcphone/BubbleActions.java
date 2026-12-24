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
import android.widget.LinearLayout;
import android.widget.TextView;

// A tap on a chat bubble outlines it and shows Copy, Reply and (in the main chat) Thread under it, for one bubble at a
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

        Bubble(String key, LinearLayout holder, View body, GradientDrawable shape, Runnable copy, Runnable reply, Runnable thread) {
            this.key = key;
            this.holder = holder;
            this.body = body;
            this.shape = shape;
            this.copy = copy;
            this.reply = reply;
            this.thread = thread;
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

    // thread is null where no thread can start (a message that is itself in a thread).
    Runnable bind(String key, LinearLayout holder, View body, GradientDrawable shape, Runnable copy, Runnable reply, Runnable thread) {
        Bubble bubble = new Bubble(key, holder, body, shape, copy, reply, thread);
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
        View reply = button("\u21A9 Reply", "Reply to this message", () -> {
            forget();
            bubble.reply.run();
        });
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(48));
        gap.setMarginStart(px(6));
        buttons.addView(reply, gap);
        if (bubble.thread != null) {
            View thread = button("\uD83D\uDCAC Thread", "Reply in a thread under this message", () -> {
                forget();
                bubble.thread.run();
            });
            LinearLayout.LayoutParams threadGap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(48));
            threadGap.setMarginStart(px(6));
            buttons.addView(thread, threadGap);
        }
        return buttons;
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
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(buttonColour);
        pill.setCornerRadius(px(16));
        button.setBackground(new InsetDrawable(pill, 0, px(7), 0, px(7)));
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
