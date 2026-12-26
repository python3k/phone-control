package local.pcphone;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

// The bottom sheet of the menu's "+ New conversation" (N1_MENU_TOP): a name, prefilled with a suggestion, and Start.
final class NewConversationSheet {

    private static final int SHEET = Color.parseColor("#1E1E2C");
    private static final int TEXT = Color.WHITE;
    private static final int HINT = Color.parseColor("#8A8AA8");
    private static final int BUTTON_RED = 0xFFC62828;
    private static final int BUTTON_GREY = Color.parseColor("#33334A");

    private NewConversationSheet() {
    }

    // An empty name starts the conversation under the suggestion.
    static void show(Activity activity, String suggestion, Consumer<String> start) {
        Dialog sheet = new Dialog(activity);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 20), dp(activity, 16));
        GradientDrawable top = new GradientDrawable();
        top.setColor(SHEET);
        float corner = dp(activity, 16);
        top.setCornerRadii(new float[] {corner, corner, corner, corner, 0, 0, 0, 0});
        column.setBackground(top);
        TextView title = label(activity, "New conversation", 18, TEXT);
        column.addView(title);
        EditText name = new EditText(activity);
        name.setSingleLine(true);
        name.setText(suggestion);
        name.setHint(suggestion);
        name.setSelectAllOnFocus(true);
        name.setTextColor(TEXT);
        name.setHintTextColor(HINT);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(SessionDirectory.MAX_NAME_LENGTH)});
        name.setContentDescription("Conversation name");
        column.addView(name);
        TextView note = label(activity, "Not tied to a Claude tab: what you write here is not sent. "
            + "Link it to a tab later from the menu (long press).", 12, HINT);
        note.setPadding(0, dp(activity, 4), 0, dp(activity, 12));
        column.addView(note);
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        TextView cancel = button(activity, "Cancel", BUTTON_GREY);
        cancel.setOnClickListener(view -> sheet.dismiss());
        TextView go = button(activity, "Start", BUTTON_RED);
        Runnable startNow = () -> {
            sheet.dismiss();
            start.accept(name.getText().toString());
        };
        go.setOnClickListener(view -> startNow.run());
        name.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) {
                return false;
            }
            startNow.run();
            return true;
        });
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 48));
        gap.setMarginStart(dp(activity, 10));
        buttons.addView(cancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 48)));
        buttons.addView(go, gap);
        column.addView(buttons);
        sheet.setContentView(column);
        Window window = sheet.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.show();
        name.requestFocus();
    }

    private static TextView button(Activity activity, String text, int colour) {
        TextView button = label(activity, text, 15, TEXT);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(dp(activity, 88));
        button.setPadding(dp(activity, 18), 0, dp(activity, 18), 0);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(colour);
        pill.setCornerRadius(dp(activity, 24));
        button.setBackground(pill);
        return button;
    }

    private static TextView label(Activity activity, String text, int sizeSp, int colour) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(colour);
        return view;
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density);
    }
}
