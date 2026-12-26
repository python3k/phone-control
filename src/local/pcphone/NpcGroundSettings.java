package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

// The effects that make figures touch the ground (shadow, feet trim, room light) are always on. Hidden pcphone config
// switches turn them off for debugging and are kept in the settings; the debug switch (black shadow, contact band
// outline) only until the app restarts. Values kept by an older build are reset to the defaults once, by the settings
// version. The drawing threads read the volatile copies.
final class NpcGroundSettings {

    static final String SHADOW_KEY = "npc_shadow";
    static final String FEET_TRIM_KEY = "npc_feet_trim";
    static final String LIGHT_KEY = "npc_light";
    static final String VERSION_KEY = "npc_ground_version";
    static final String[] RETIRED_KEYS = {"npc_ground_chips", "npc_ground_kept"};
    static final String SHADOW_COMMAND = "npc-shadow";
    static final String FEET_TRIM_COMMAND = "npc-feet-trim";
    static final String LIGHT_COMMAND = "npc-light";
    static final String DEBUG_COMMAND = "npc-ground-debug";

    static volatile String shadow = NpcGround.SHADOW_DEFAULT;
    static volatile boolean feetTrim = NpcGround.FEET_TRIM_DEFAULT;
    static volatile boolean light = NpcGround.LIGHT_DEFAULT;
    static volatile boolean debug = NpcGround.DEBUG_DEFAULT;
    static volatile float lightIntensity = Float.NaN;
    static volatile float[] lightFactors = {1, 1, 1};

    private NpcGroundSettings() {
    }

    static void load(Context context) {
        SharedPreferences stored = stored(context);
        int version = stored.getInt(VERSION_KEY, 0);
        if (NpcGround.resetDue(version)) {
            SharedPreferences.Editor edit = stored.edit().remove(SHADOW_KEY).remove(FEET_TRIM_KEY).remove(LIGHT_KEY);
            for (String retired : RETIRED_KEYS) {
                edit.remove(retired);
            }
            edit.putInt(VERSION_KEY, NpcGround.SETTINGS_VERSION).commit();
            AppLog.info("npc ground settings reset to the defaults (version " + version + " to " + NpcGround.SETTINGS_VERSION + ")");
        }
        String style = NpcGround.shadowStyle(stored.getString(SHADOW_KEY, NpcGround.SHADOW_DEFAULT));
        shadow = style == null ? NpcGround.SHADOW_DEFAULT : style;
        feetTrim = stored.getBoolean(FEET_TRIM_KEY, NpcGround.FEET_TRIM_DEFAULT);
        light = stored.getBoolean(LIGHT_KEY, NpcGround.LIGHT_DEFAULT);
    }

    // One switch by its config name and word; the error to show, or null when it was set.
    static String set(Context context, String command, String word) {
        if (SHADOW_COMMAND.equals(command)) {
            String style = NpcGround.shadowStyle(word);
            if (style == null) {
                return "npc-shadow must be off, soft or core";
            }
            setShadow(context, style);
            return null;
        }
        Boolean on = NpcGround.onOff(word);
        if (on == null) {
            return command + " must be on or off";
        }
        if (FEET_TRIM_COMMAND.equals(command)) {
            setFeetTrim(context, on);
        } else if (LIGHT_COMMAND.equals(command)) {
            setLight(context, on);
        } else if (DEBUG_COMMAND.equals(command)) {
            debug = on;
            AppLog.info("npc ground debug=" + NpcGround.onOff(on));
        } else {
            return "unknown setting " + command;
        }
        return null;
    }

    private static void setShadow(Context context, String style) {
        stored(context).edit().putString(SHADOW_KEY, style).apply();
        boolean changed = !style.equals(shadow);
        shadow = style;
        if (changed) {
            AppLog.info("npc ground shadow=" + style);
        }
    }

    private static void setFeetTrim(Context context, boolean on) {
        stored(context).edit().putBoolean(FEET_TRIM_KEY, on).apply();
        boolean changed = on != feetTrim;
        feetTrim = on;
        if (changed) {
            logFeetTrim();
        }
    }

    private static void setLight(Context context, boolean on) {
        stored(context).edit().putBoolean(LIGHT_KEY, on).apply();
        boolean changed = on != light;
        light = on;
        if (!on) {
            lightFactors = new float[] {1, 1, 1};
        }
        if (changed) {
            float intensity = lightIntensity;
            AppLog.info("npc ground light=" + NpcGround.onOff(on) + " intensity="
                + (Float.isNaN(intensity) ? "none" : String.format(java.util.Locale.ROOT, "%.2f", intensity)));
        }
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

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
