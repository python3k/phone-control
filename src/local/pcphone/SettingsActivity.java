package local.pcphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SettingsActivity extends Activity {

    private static final int BACKGROUND = Color.parseColor("#14141F");
    private static final int TEXT = Color.WHITE;
    private static final int HINT = Color.parseColor("#8A8AA8");
    private static final String[] WAIT_CHOICES = {"0.5", "1", "1.5", "2", "3", "5", "8", "15"};

    private static final long SERVICE_START_WAIT_MS = 700;
    static final String AR_ANCHOR_TITLE = "Anchor boxes in 3D (AR)";
    static final String AR_ANCHOR_NOTE = "Parked, off by default. For Scan frame only; figures use AR without it. Uses about 250 MB memory and more battery";
    static final String AR_GPU_TITLE = "Draw AR with the graphics chip (experimental)";
    static final String AR_GPU_NOTE = "Smoother, still experimental. Off uses the processor.";
    static final String AR_OCCLUSION_TITLE = "Hide figures behind real objects";
    static final String AR_STEADY_TITLE = "Steady picture in AR";
    static final String AR_STEADY_NOTE = "Only while AR is drawn with the graphics chip. Evens out shaking; the picture is cropped a little at the edges.";
    static final String DEBUG_LOG_TITLE = "Diagnostic log lines";
    static final String DEBUG_LOG_NOTE = "Measurement lines in the app log (pcphone log), such as AR speed and memory. Errors and state changes are always logged.";
    static final String NPC_SHADOW_TITLE = "Figure shadow on the floor";
    static final String[] NPC_SHADOW_CHOICES = {NpcGround.SHADOW_OFF, NpcGround.SHADOW_SOFT, NpcGround.SHADOW_CORE};
    static final String NPC_FEET_TRIM_TITLE = "Figures stand on their real feet";
    static final String NPC_FEET_TRIM_NOTE = "Moves each figure down by the empty rows under its feet in the cut-out, so its feet stand on the placing dot. Nothing is cropped.";
    static final String NPC_LIGHT_TITLE = "Match figures to the room's light (test)";
    static final String NPC_LIGHT_NOTE = "Brightness and tint from ARCore's light estimate, never very dark. With the graphics chip the figure is also softened a little.";
    static final String NPC_CHIPS_TITLE = "Test buttons for the figure effects";
    static final String NPC_CHIPS_NOTE = "A row of chips at the top of the camera pane while a figure stands: Shadow, Feet, Light and All (before and after).";
    static final String AR_OCCLUSION_NOTE = "Only while AR is drawn with the graphics chip. Parts of a figure behind real things are hidden, from ARCore's depth.";

    private LinearLayout rows;
    private String languages = LanguageAllowList.AUTO;
    private boolean updatingChecks;

    static Intent opening(Context context) {
        return new Intent(context, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    @Override
    protected void onDestroy() {
        AppLog.info("settings screen closed");
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.info("settings screen opened");
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        rows.setPadding(padding, padding, padding, padding);
        scroll.addView(rows);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BACKGROUND);
        page.addView(titleBar());
        page.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(page);
    }

    private View titleBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(28), dp(16), dp(8));
        GlyphView arrow = new GlyphView(this);
        arrow.setGlyph(GlyphView.Glyph.BACK);
        android.widget.FrameLayout back = new android.widget.FrameLayout(this);
        back.addView(arrow, new android.widget.FrameLayout.LayoutParams(dp(24), dp(24), android.view.Gravity.CENTER));
        back.setContentDescription("Back");
        back.setOnClickListener(view -> goBack());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(48), dp(48));
        size.setMargins(0, 0, dp(4), 0);
        bar.addView(back, size);
        bar.addView(text("Settings", 20, TEXT));
        return bar;
    }

    // Back to the conversation page: the page it was opened from, or a new one when Settings was opened on its own.
    private void goBack() {
        if (isTaskRoot()) {
            startActivity(new Intent(this, ConversationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showRows();
        if (!VoiceService.running) {
            rows.postDelayed(this::showRows, SERVICE_START_WAIT_MS);
        }
    }

    private SharedPreferences settings() {
        return getSharedPreferences(VoiceService.SETTINGS, MODE_PRIVATE);
    }

    private void showRows() {
        SharedPreferences stored = settings();
        String model = stored.getString(VoiceService.MODEL_KEY, WhisperListening.DEFAULT_MODEL);
        String savedLanguages = LanguageAllowList.normalize(stored.getString(VoiceService.LANGUAGES_KEY, LanguageAllowList.AUTO));
        languages = savedLanguages == null ? LanguageAllowList.AUTO : savedLanguages;
        long waitMs = stored.getLong(VoiceService.WAIT_KEY, VoiceService.DEFAULT_WAIT_MS);
        rows.removeAllViews();
        rows.addView(text("PC Phone settings", 24, TEXT));
        rows.addView(text("The same settings as pcphone config, so the screen and the AI stay in step.", 13, HINT));
        if (!VoiceService.running) {
            rows.addView(text("PC Phone is stopped. Start it to change settings; this page never starts the microphone by itself.", 15, Color.parseColor("#FF8A80")));
            rows.addView(picturesRow());
            rows.addView(licensesRow());
            return;
        }
        rows.addView(choiceRow("Whisper model", model, new String[] {"base", "tiny"}, "config model "));
        rows.addView(row("Whisper languages", describeLanguages(languages), view -> showLanguageList(false)));
        rows.addView(choiceRow("Wait before sending (seconds)", seconds(waitMs), WAIT_CHOICES, "config wait "));
        rows.addView(switchRow("Use the car or headset audio", stored.getBoolean(VoiceService.AUDIO_ROUTE_AUTO_KEY, true), "config audio ", "auto", "phone"));
        rows.addView(switchRow("Talk over the AI to interrupt it (barge-in)", stored.getBoolean(VoiceService.BARGE_IN_KEY, false), "config barge-in ", "on", "off"));
        rows.addView(switchRow("Pause listening during calls", stored.getBoolean(VoiceService.CALL_GUARD_KEY, true), "config call-guard ", "on", "off"));
        rows.addView(switchRow("Echo canceller (phone microphone)", stored.getBoolean(VoiceService.ECHO_CANCELLER_KEY, VoiceService.ECHO_CANCELLER_DEFAULT), "config echo-canceller ", "on", "off"));
        rows.addView(text("Camera", 19, TEXT));
        rows.addView(arAnchorRow(stored.getBoolean(VoiceService.AR_ANCHOR_KEY, VoiceService.AR_ANCHOR_DEFAULT)));
        rows.addView(noteSwitchRow(AR_GPU_TITLE, stored.getBoolean(ArDrawSettings.GPU_KEY, ArDrawSettings.GPU_DEFAULT), "config ar-gpu ", AR_GPU_NOTE));
        rows.addView(noteSwitchRow(AR_STEADY_TITLE, stored.getBoolean(ArDrawSettings.STEADY_KEY, ArDrawSettings.STEADY_DEFAULT), "config ar-steady ", AR_STEADY_NOTE));
        rows.addView(noteSwitchRow(AR_OCCLUSION_TITLE, stored.getBoolean(ArDrawSettings.OCCLUSION_KEY, ArDrawSettings.OCCLUSION_DEFAULT), "config ar-occlusion ", AR_OCCLUSION_NOTE));
        rows.addView(choiceRow(NPC_SHADOW_TITLE, stored.getString(NpcGroundSettings.SHADOW_KEY, NpcGround.SHADOW_DEFAULT), NPC_SHADOW_CHOICES, "config npc-shadow "));
        rows.addView(noteSwitchRow(NPC_FEET_TRIM_TITLE, stored.getBoolean(NpcGroundSettings.FEET_TRIM_KEY, NpcGround.FEET_TRIM_DEFAULT), "config npc-feet-trim ", NPC_FEET_TRIM_NOTE));
        rows.addView(noteSwitchRow(NPC_LIGHT_TITLE, stored.getBoolean(NpcGroundSettings.LIGHT_KEY, NpcGround.LIGHT_DEFAULT), "config npc-light ", NPC_LIGHT_NOTE));
        rows.addView(noteSwitchRow(NPC_CHIPS_TITLE, stored.getBoolean(NpcGroundSettings.CHIPS_KEY, NpcGround.CHIPS_DEFAULT), "config npc-ground-chips ", NPC_CHIPS_NOTE));
        rows.addView(text("Diagnostics", 19, TEXT));
        rows.addView(noteSwitchRow(DEBUG_LOG_TITLE, stored.getBoolean(AppLog.DEBUG_LINES_KEY, AppLog.DEBUG_LINES_DEFAULT), "config debug-log ", DEBUG_LOG_NOTE));
        rows.addView(clearChatsRow());
        rows.addView(picturesRow());
        rows.addView(licensesRow());
    }

    // Scan frame with this on runs ARCore, so boxes stay on their objects as the phone moves; greyed with the reason
    // when ARCore cannot run on this phone.
    private View arAnchorRow(boolean on) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        String unavailable = ArSupport.unavailableReason(this);
        Switch toggle = (Switch) switchRow(AR_ANCHOR_TITLE, on && unavailable == null, "config ar-anchor ", "on", "off");
        toggle.setPadding(0, dp(14), 0, 0);
        toggle.setEnabled(unavailable == null);
        row.addView(toggle);
        row.addView(text(unavailable == null ? AR_ANCHOR_NOTE : unavailable, 13, HINT));
        row.setAlpha(unavailable == null ? 1f : 0.5f);
        return row;
    }

    private View noteSwitchRow(String title, boolean on, String command, String note) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        Switch toggle = (Switch) switchRow(title, on, command, "on", "off");
        toggle.setPadding(0, dp(14), 0, 0);
        row.addView(toggle);
        row.addView(text(note, 13, HINT));
        return row;
    }

    private View clearChatsRow() {
        return row("Clear chat history", "Delete the conversations stored in PC Phone (Termux keeps its own)", view ->
            new android.app.AlertDialog.Builder(this)
                .setTitle("Clear chat history?")
                .setMessage("Deletes the stored conversations; sessions that are connected stay in the list.")
                .setPositiveButton("Clear", (dialog, which) ->
                    startForegroundService(new Intent(this, VoiceService.class).setAction(VoiceService.ACTION_CLEAR_CHATS)))
                .setNegativeButton("Cancel", null)
                .show());
    }

    private View licensesRow() {
        return row("Licenses", "Copyright and license texts of the app and the software in it", view -> Licenses.showList(this));
    }

    private View choiceRow(String title, String current, String[] choices, String command) {
        return row(title, current, view -> new AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(choices, indexOf(choices, current), (dialog, which) -> {
                send(command + choices[which]);
                dialog.dismiss();
                rows.postDelayed(this::showRows, 300);
            })
            .show());
    }

    private View switchRow(String title, boolean on, String command, String onValue, String offValue) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setTextSize(17);
        toggle.setTextColor(TEXT);
        toggle.setPadding(0, dp(14), 0, dp(14));
        toggle.setChecked(on);
        toggle.setOnCheckedChangeListener((button, checked) -> send(command + (checked ? onValue : offValue)));
        return toggle;
    }

    private View row(String title, String value, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        row.addView(text(title, 17, TEXT));
        row.addView(text(value, 14, HINT));
        row.setOnClickListener(onClick);
        return row;
    }

    private View picturesRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        TextView size = text("Calculating the size...", 14, HINT);
        Button delete = new Button(this);
        delete.setText("Delete all camera pictures");
        delete.setEnabled(false);
        delete.setOnClickListener(view -> new AlertDialog.Builder(this)
            .setTitle("Delete all camera pictures?")
            .setMessage("This cannot be undone. Photos in the Gallery are not touched.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (dialog, which) -> {
                delete.setEnabled(false);
                size.setText("Deleting...");
                SavedPictures.deleteAll(getApplicationContext(), left -> showUsage(left, size, delete));
            })
            .show());
        row.addView(text("Pictures taken with the camera button", 17, TEXT));
        row.addView(size);
        row.addView(delete);
        SavedPictures.measure(getApplicationContext(), usage -> showUsage(usage, size, delete));
        return row;
    }

    private void showUsage(SavedPictures.Usage usage, TextView size, Button delete) {
        size.setText(usage.files == 0 ? "No pictures saved" : usage.files + (usage.files == 1 ? " picture, " : " pictures, ") + Formatter.formatShortFileSize(this, usage.bytes));
        delete.setEnabled(usage.files > 0);
    }

    private void showLanguageList(boolean all) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(8), dp(20), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Whisper languages")
            .setView(scroll)
            .setPositiveButton("Done", (shown, which) -> showRows())
            .create();
        CheckBox auto = new CheckBox(this);
        auto.setText("Auto (all languages)");
        list.addView(auto);
        List<CheckBox> boxes = new ArrayList<>();
        for (String code : LanguageSelection.shown(languages, all)) {
            CheckBox box = new CheckBox(this);
            box.setText(languageName(code));
            box.setTag(code);
            box.setOnCheckedChangeListener((button, checked) -> {
                if (!updatingChecks) {
                    changeLanguages(LanguageSelection.toggle(languages, code), auto, boxes);
                }
            });
            boxes.add(box);
            list.addView(box);
        }
        auto.setOnCheckedChangeListener((button, checked) -> {
            if (!updatingChecks) {
                changeLanguages(LanguageAllowList.AUTO, auto, boxes);
            }
        });
        if (!all) {
            TextView more = text("More languages...", 16, Color.parseColor("#7FB0FF"));
            more.setOnClickListener(view -> {
                dialog.dismiss();
                showLanguageList(true);
            });
            list.addView(more);
        }
        showChecks(auto, boxes);
        dialog.show();
    }

    private void changeLanguages(String value, CheckBox auto, List<CheckBox> boxes) {
        languages = value;
        send("config languages " + value);
        showChecks(auto, boxes);
    }

    private void showChecks(CheckBox auto, List<CheckBox> boxes) {
        updatingChecks = true;
        Set<String> ticked = LanguageSelection.ticked(languages);
        auto.setChecked(ticked.isEmpty());
        for (CheckBox box : boxes) {
            box.setChecked(ticked.contains((String) box.getTag()));
        }
        updatingChecks = false;
    }

    private void send(String line) {
        Intent config = new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_CONFIG)
            .putExtra(VoiceService.EXTRA_CONFIG_LINE, line);
        startForegroundService(config);
    }

    private String describeLanguages(String value) {
        if (LanguageAllowList.AUTO.equals(value)) {
            return "Auto (all languages)";
        }
        StringBuilder names = new StringBuilder();
        for (String code : LanguageSelection.ticked(value)) {
            names.append(names.length() == 0 ? "" : ", ").append(languageName(code));
        }
        return names.toString();
    }

    private static String languageName(String code) {
        String name = new Locale(code).getDisplayLanguage(Locale.ENGLISH);
        return name.isEmpty() || name.equals(code) ? code : name + " (" + code + ")";
    }

    private static String seconds(long millis) {
        double value = millis / 1000.0;
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static int indexOf(String[] choices, String current) {
        for (int index = 0; index < choices.length; index++) {
            if (choices[index].equals(current)) {
                return index;
            }
        }
        return -1;
    }

    private TextView text(String value, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
