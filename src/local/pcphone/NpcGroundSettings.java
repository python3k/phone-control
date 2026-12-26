package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

// The switches that make figures touch the ground (shadow, feet trim, room light) and the test chips that flip them,
// kept in the settings so pcphone config, Settings and the chips stay in step. The debug switch (black shadow, contact
// band outline) is temporary and kept only until the app restarts. The drawing threads read the volatile
// copies; set() writes the setting, updates the copy, logs and tells the listeners on the main thread.
final class NpcGroundSettings {

    static final String SHADOW_KEY = "npc_shadow";
    static final String FEET_TRIM_KEY = "npc_feet_trim";
    static final String LIGHT_KEY = "npc_light";
    static final String CHIPS_KEY = "npc_ground_chips";
    static final String KEPT_KEY = "npc_ground_kept";
    static final String SHADOW_COMMAND = "npc-shadow";
    static final String FEET_TRIM_COMMAND = "npc-feet-trim";
    static final String LIGHT_COMMAND = "npc-light";
    static final String CHIPS_COMMAND = "npc-ground-chips";
    static final String DEBUG_COMMAND = "npc-ground-debug";

    static volatile String shadow = NpcGround.SHADOW_DEFAULT;
    static volatile boolean feetTrim = NpcGround.FEET_TRIM_DEFAULT;
    static volatile boolean light = NpcGround.LIGHT_DEFAULT;
    static volatile boolean chips = NpcGround.CHIPS_DEFAULT;
    static volatile boolean debug = NpcGround.DEBUG_DEFAULT;
    static volatile float lightIntensity = Float.NaN;
    static volatile float[] lightFactors = {1, 1, 1};

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Runnable> listeners = new ArrayList<>();

    private NpcGroundSettings() {
    }

    static void load(Context context) {
        SharedPreferences stored = stored(context);
        String style = NpcGround.shadowStyle(stored.getString(SHADOW_KEY, NpcGround.SHADOW_DEFAULT));
        shadow = style == null ? NpcGround.SHADOW_DEFAULT : style;
        feetTrim = stored.getBoolean(FEET_TRIM_KEY, NpcGround.FEET_TRIM_DEFAULT);
        light = stored.getBoolean(LIGHT_KEY, NpcGround.LIGHT_DEFAULT);
        chips = stored.getBoolean(CHIPS_KEY, NpcGround.CHIPS_DEFAULT);
    }

    // Main thread only.
    static void listen(Runnable listener) {
        listeners.add(listener);
    }

    static void unlisten(Runnable listener) {
        listeners.remove(listener);
    }

    static NpcGround.Choice choice() {
        return new NpcGround.Choice(shadow, feetTrim, light);
    }

    // One switch by its config name and word; the error to show, or null when it was set.
    static String set(Context context, String command, String word) {
        if (SHADOW_COMMAND.equals(command)) {
            String style = NpcGround.shadowStyle(word);
            if (style == null) {
                return "npc-shadow must be off, soft or core";
            }
            apply(context, new NpcGround.Choice(style, feetTrim, light));
            return null;
        }
        Boolean on = NpcGround.onOff(word);
        if (on == null) {
            return command + " must be on or off";
        }
        if (FEET_TRIM_COMMAND.equals(command)) {
            apply(context, new NpcGround.Choice(shadow, on, light));
        } else if (LIGHT_COMMAND.equals(command)) {
            apply(context, new NpcGround.Choice(shadow, feetTrim, on));
        } else if (CHIPS_COMMAND.equals(command)) {
            chips = on;
            stored(context).edit().putBoolean(CHIPS_KEY, on).apply();
            AppLog.info("npc ground chips=" + NpcGround.onOff(on));
            changed();
        } else if (DEBUG_COMMAND.equals(command)) {
            debug = on;
            AppLog.info("npc ground debug=" + NpcGround.onOff(on));
            changed();
        } else {
            return "unknown setting " + command;
        }
        return null;
    }

    // The chips' "All": every effect off, or back to the choice before.
    static void toggleAll(Context context) {
        SharedPreferences stored = stored(context);
        NpcGround.Choice[] next = NpcGround.allToggled(choice(), NpcGround.Choice.decode(stored.getString(KEPT_KEY, null)));
        if (next[1] != null) {
            stored.edit().putString(KEPT_KEY, next[1].encode()).apply();
        }
        AppLog.info("npc ground all " + (next[0].anyOn() ? "back to " + next[0].encode() : "off"));
        apply(context, next[0]);
    }

    private static void apply(Context context, NpcGround.Choice wanted) {
        NpcGround.Choice before = choice();
        stored(context).edit()
            .putString(SHADOW_KEY, wanted.shadow)
            .putBoolean(FEET_TRIM_KEY, wanted.feetTrim)
            .putBoolean(LIGHT_KEY, wanted.light)
            .apply();
        shadow = wanted.shadow;
        feetTrim = wanted.feetTrim;
        light = wanted.light;
        if (!wanted.light) {
            lightFactors = new float[] {1, 1, 1};
        }
        if (!wanted.shadow.equals(before.shadow)) {
            AppLog.info("npc ground shadow=" + wanted.shadow);
        }
        if (wanted.feetTrim != before.feetTrim) {
            logFeetTrim();
        }
        if (wanted.light != before.light) {
            float intensity = lightIntensity;
            AppLog.info("npc ground light=" + NpcGround.onOff(wanted.light) + " intensity="
                + (Float.isNaN(intensity) ? "none" : String.format(java.util.Locale.ROOT, "%.2f", intensity)));
        }
        changed();
    }

    private static void logFeetTrim() {
        List<String> offsets = NpcStage.shared.footOffsets();
        if (offsets.isEmpty()) {
            AppLog.info("npc ground feet-trim=" + NpcGround.onOff(feetTrim));
        }
        for (String offset : offsets) {
            AppLog.info("npc ground feet-trim=" + NpcGround.onOff(feetTrim) + " (" + offset + ")");
        }
    }

    private static void changed() {
        MAIN.post(() -> {
            for (Runnable listener : new ArrayList<>(listeners)) {
                listener.run();
            }
        });
    }

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
