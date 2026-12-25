package local.pcphone;

import android.content.Context;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.ActionMode;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.function.Consumer;

// A long press selects words inside a message with Android's own handles and text toolbar, which gets a Reply item
// for the selected part. Each text view selects on its own, so in a rich message a selection stays inside one
// paragraph, list item, table cell or code block.
final class SelectableText {

    private static final int REPLY_ITEM = 0x5245;
    private static final int BEFORE_COPY = 0;

    private SelectableText() {
    }

    static void apply(View view, Runnable onTap, Consumer<String> onReply) {
        if (view instanceof TextView) {
            selectable((TextView) view, onTap, onReply);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                apply(group.getChildAt(index), onTap, onReply);
            }
        }
    }

    private static void selectable(TextView text, Runnable onTap, Consumer<String> onReply) {
        boolean linked = text.getMovementMethod() instanceof LinkMovementMethod;
        text.setTextIsSelectable(true);
        if (linked) {
            text.setMovementMethod(LinkMovementMethod.getInstance());
        }
        if (onReply != null) {
            text.setCustomSelectionActionModeCallback(replyItem(text, onReply));
        }
        text.setOnTouchListener(tapListener(text, onTap));
    }

    private static ActionMode.Callback replyItem(TextView text, Consumer<String> onReply) {
        return new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(Menu.NONE, REPLY_ITEM, BEFORE_COPY, "Reply");
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() != REPLY_ITEM) {
                    return false;
                }
                int start = Math.max(0, Math.min(text.getSelectionStart(), text.getSelectionEnd()));
                int end = Math.max(text.getSelectionStart(), text.getSelectionEnd());
                String part = text.getText().subSequence(start, end).toString();
                mode.finish();
                if (!part.trim().isEmpty()) {
                    onReply.accept(part);
                }
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }
        };
    }

    // A selectable text view spends its first tap on taking focus and never reports it as a click, so taps are
    // recognised here. A tap that only ends a selection, or opens a link, is not a tap on the bubble.
    private static View.OnTouchListener tapListener(TextView text, Runnable onTap) {
        Context context = text.getContext();
        boolean[] selectedAtDown = new boolean[1];
        GestureDetector taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent event) {
                if (!selectedAtDown[0] && !onLink(text, event)) {
                    onTap.run();
                }
                return false;
            }
        });
        return (view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                selectedAtDown[0] = text.hasSelection();
            }
            taps.onTouchEvent(event);
            return false;
        };
    }

    private static boolean onLink(TextView text, MotionEvent event) {
        if (!(text.getText() instanceof Spanned)) {
            return false;
        }
        int offset = text.getOffsetForPosition(event.getX(), event.getY());
        return offset >= 0 && ((Spanned) text.getText()).getSpans(offset, offset, ClickableSpan.class).length > 0;
    }
}
