package local.pcphone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

// The test row for the ground effects in the camera pane: Shadow (cycles off, soft, core), Feet, Light and All (every
// effect off, or back to the choice before, for a quick before and after). Yellow while on, grey while off. They write
// the same settings as pcphone config and Settings. Shown only while a figure is placed and the chips switch is on;
// scrolls sideways when the pane is too narrow, so it never runs under the button column.
final class NpcGroundChips extends HorizontalScrollView {

    static final int ON_FILL = 0xFFFFD400;
    static final int ON_TEXT = Color.BLACK;
    static final int OFF_FILL = 0xE0303040;
    static final int OFF_TEXT = 0xFFB0B0C0;

    private final float density;
    private final TextView[] chips = new TextView[NpcGround.CHIP_COUNT];

    NpcGroundChips(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setHorizontalScrollBarEnabled(false);
        setVisibility(View.GONE);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int at = 0; at < chips.length; at++) {
            TextView chip = new TextView(context);
            chip.setTextSize(12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            int which = at;
            chip.setOnClickListener(view -> tapped(which));
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (at > 0) {
                place.setMarginStart(dp(6));
            }
            row.addView(chip, place);
            chips[at] = chip;
        }
        addView(row);
    }

    void refresh() {
        boolean shown = NpcGround.chipsShown(NpcGroundSettings.chips, NpcStage.shared.placedCount());
        setVisibility(shown ? View.VISIBLE : View.GONE);
        if (!shown) {
            return;
        }
        NpcGround.Choice choice = NpcGroundSettings.choice();
        String[] labels = NpcGround.chipLabels(choice);
        boolean[] on = NpcGround.chipsOn(choice);
        for (int at = 0; at < chips.length; at++) {
            TextView chip = chips[at];
            chip.setText(labels[at]);
            chip.setTextColor(on[at] ? ON_TEXT : OFF_TEXT);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(on[at] ? ON_FILL : OFF_FILL);
            fill.setCornerRadius(dp(12));
            chip.setBackground(fill);
            chip.setContentDescription(labels[at] + (on[at] ? ", on" : ", off"));
        }
    }

    private void tapped(int which) {
        Context context = getContext();
        switch (which) {
            case NpcGround.CHIP_SHADOW:
                NpcGroundSettings.set(context, NpcGroundSettings.SHADOW_COMMAND, NpcGround.nextShadow(NpcGroundSettings.shadow));
                break;
            case NpcGround.CHIP_FEET:
                NpcGroundSettings.set(context, NpcGroundSettings.FEET_TRIM_COMMAND, NpcGround.onOff(!NpcGroundSettings.feetTrim));
                break;
            case NpcGround.CHIP_LIGHT:
                NpcGroundSettings.set(context, NpcGroundSettings.LIGHT_COMMAND, NpcGround.onOff(!NpcGroundSettings.light));
                break;
            default:
                NpcGroundSettings.toggleAll(context);
        }
        refresh();
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
