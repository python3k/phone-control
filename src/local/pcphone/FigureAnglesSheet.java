package local.pcphone;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.BiConsumer;

// The 3D+ angle sheet (layout C1): one row per picked picture, numbered in pick order, with where it was taken from
// around the figure (15 degree steps) and its height (-30 to +60), prefilled from the file names or spread evenly
// (ViewAngles). A "Build as" row under it picks the builder for this build (Views, Visual hull, Depth fusion; Brush
// splats is shown as coming and cannot be chosen), starting at the stored one. Build 3D hands the angles and the
// builder on; Cancel drops the pictures.
final class FigureAnglesSheet {

    static final String TITLE = "Build a 3D figure";
    static final String HINT = "around: 0 = front, 90 = its left, 180 = back. height: + = from above, - = from below.";
    static final String BUILD = "Build 3D";
    static final String BUILD_AS = "Build as";
    static final String[] CHOICES = {"Views", "Visual hull", "Depth fusion", "Brush splats (coming)"};
    static final FigureBuilders.Kind[] CHOICE_KINDS = {FigureBuilders.Kind.VIEWS, FigureBuilders.Kind.HULL, FigureBuilders.Kind.DEPTH, null};
    private static final int SHEET = Color.parseColor("#1E1E2C");
    private static final int TEXT = Color.WHITE;
    private static final int HINT_COLOUR = Color.parseColor("#8A8AA8");
    private static final int BUTTON_RED = 0xFFC62828;
    private static final int BUTTON_GREY = Color.parseColor("#33334A");
    private static final int YELLOW = 0xFFFFD400;
    private static final int THUMB_DP = 52;

    private FigureAnglesSheet() {
    }

    // angles: per picture {azimuth, elevation}, changed in place by the steppers; stored: the builder chosen at first
    // (one without a choice here, such as TripoSR, stays unless another is tapped).
    static void show(Activity activity, List<Bitmap> thumbs, double[][] angles, FigureBuilders.Kind stored,
                     BiConsumer<double[][], FigureBuilders.Kind> build) {
        FigureBuilders.Kind[] chosen = {stored};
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
        column.addView(label(activity, TITLE, 18, TEXT));
        TextView count = label(activity, angles.length + (angles.length == 1 ? " picture" : " pictures"), 12, HINT_COLOUR);
        count.setPadding(0, 0, 0, dp(activity, 8));
        column.addView(count);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < angles.length; i++) {
            rows.addView(row(activity, i, i < thumbs.size() ? thumbs.get(i) : null, angles[i]));
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(rows);
        int tallest = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.55);
        column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            Math.min(tallest, angles.length * dp(activity, THUMB_DP + 10))));
        TextView hint = label(activity, HINT, 12, HINT_COLOUR);
        hint.setPadding(0, dp(activity, 8), 0, dp(activity, 8));
        column.addView(hint);
        column.addView(label(activity, BUILD_AS, 11, HINT_COLOUR));
        column.addView(choices(activity, chosen));
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        TextView cancel = button(activity, "Cancel", BUTTON_GREY);
        cancel.setOnClickListener(view -> sheet.dismiss());
        TextView go = button(activity, BUILD, BUTTON_RED);
        go.setOnClickListener(view -> {
            sheet.dismiss();
            build.accept(angles, chosen[0]);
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
        sheet.show();
    }

    // One pill per builder in a sideways scrolling line: the chosen one yellow, the coming ones greyed out.
    private static HorizontalScrollView choices(Activity activity, FigureBuilders.Kind[] chosen) {
        LinearLayout line = new LinearLayout(activity);
        line.setPadding(0, dp(activity, 6), 0, dp(activity, 12));
        TextView[] pills = new TextView[CHOICES.length];
        for (int i = 0; i < CHOICES.length; i++) {
            FigureBuilders.Kind kind = CHOICE_KINDS[i];
            TextView pill = label(activity, CHOICES[i], 13, TEXT);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(activity, 14), 0, dp(activity, 14), 0);
            if (kind == null) {
                pill.setEnabled(false);
                pill.setAlpha(0.5f);
            } else {
                pill.setOnClickListener(view -> {
                    chosen[0] = kind;
                    paintChoices(activity, pills, chosen[0]);
                });
            }
            pills[i] = pill;
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 36));
            if (i > 0) {
                place.setMarginStart(dp(activity, 8));
            }
            line.addView(pill, place);
        }
        paintChoices(activity, pills, chosen[0]);
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(line);
        return scroll;
    }

    private static void paintChoices(Activity activity, TextView[] pills, FigureBuilders.Kind chosen) {
        for (int i = 0; i < pills.length; i++) {
            boolean on = CHOICE_KINDS[i] != null && CHOICE_KINDS[i] == chosen;
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(on ? YELLOW : BUTTON_GREY);
            pill.setCornerRadius(dp(activity, 18));
            pills[i].setBackground(pill);
            pills[i].setTextColor(on ? Color.BLACK : CHOICE_KINDS[i] == null ? HINT_COLOUR : TEXT);
            pills[i].setSelected(on);
            pills[i].setContentDescription(BUILD_AS + " " + CHOICES[i] + (on ? ", chosen" : ""));
        }
    }

    private static LinearLayout row(Activity activity, int index, Bitmap thumb, double[] angle) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(activity, 5), 0, dp(activity, 5));
        FrameLayout holder = new FrameLayout(activity);
        GradientDrawable backing = new GradientDrawable();
        backing.setColor(BUTTON_GREY);
        backing.setCornerRadius(dp(activity, 8));
        holder.setBackground(backing);
        ImageView picture = new ImageView(activity);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setImageBitmap(thumb);
        picture.setContentDescription("Picture " + (index + 1));
        holder.addView(picture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView number = label(activity, String.valueOf(index + 1), 11, Color.BLACK);
        number.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(YELLOW);
        number.setBackground(dot);
        holder.addView(number, new FrameLayout.LayoutParams(dp(activity, 18), dp(activity, 18), Gravity.TOP | Gravity.START));
        row.addView(holder, new LinearLayout.LayoutParams(dp(activity, THUMB_DP), dp(activity, THUMB_DP)));
        row.addView(stepper(activity, "around", ViewAngles.azimuthLabel(angle[0]), direction -> {
            angle[0] = ViewAngles.stepAzimuth(angle[0], direction);
            return ViewAngles.azimuthLabel(angle[0]);
        }), weighted(activity));
        row.addView(stepper(activity, "height", ViewAngles.elevationLabel(angle[1]), direction -> {
            angle[1] = ViewAngles.stepElevation(angle[1], direction);
            return ViewAngles.elevationLabel(angle[1]);
        }), weighted(activity));
        return row;
    }

    private interface Step {
        String by(int direction);
    }

    // A name over "- value +"; each tap steps and shows the new value.
    private static LinearLayout stepper(Activity activity, String name, String value, Step step) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(label(activity, name, 11, HINT_COLOUR));
        LinearLayout line = new LinearLayout(activity);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView shown = label(activity, value, 15, TEXT);
        shown.setGravity(Gravity.CENTER);
        shown.setMinWidth(dp(activity, 48));
        TextView less = round(activity, "\u2212");
        less.setContentDescription(name + " less");
        less.setOnClickListener(view -> shown.setText(step.by(-1)));
        TextView more = round(activity, "+");
        more.setContentDescription(name + " more");
        more.setOnClickListener(view -> shown.setText(step.by(1)));
        line.addView(less, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        line.addView(shown);
        line.addView(more, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        box.addView(line);
        return box;
    }

    private static LinearLayout.LayoutParams weighted(Activity activity) {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        place.setMarginStart(dp(activity, 6));
        return place;
    }

    private static TextView round(Activity activity, String text) {
        TextView button = label(activity, text, 18, TEXT);
        button.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BUTTON_GREY);
        button.setBackground(circle);
        return button;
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
