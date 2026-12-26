package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;

// Hidden switches for figures that have a mesh (3D file, visual hull, depth fusion, TripoSR) while AR is drawn with the
// graphics chip: npc-mesh-live on (the default) keeps each figure's mesh and draws it in 3D every frame, off shows the
// pictures drawn around it as before; npc-mesh-shade on (the default) gives the live mesh the soft light its pictures
// get (3D files and TripoSR; meshes painted from photos keep the photos' light), off shows the bare vertex colours.
// Kept in the settings; the drawing threads read the volatile copies.
final class NpcMeshSettings {

    static final String LIVE_KEY = "npc_mesh_live";
    static final String SHADE_KEY = "npc_mesh_shade";
    static final String LIVE_COMMAND = "npc-mesh-live";
    static final String SHADE_COMMAND = "npc-mesh-shade";
    static final String PREFIX = "npc-mesh-";
    static final boolean LIVE_DEFAULT = true;
    static final boolean SHADE_DEFAULT = true;

    static volatile boolean live = LIVE_DEFAULT;
    static volatile boolean shade = SHADE_DEFAULT;

    private NpcMeshSettings() {
    }

    static void load(Context context) {
        SharedPreferences stored = stored(context);
        live = stored.getBoolean(LIVE_KEY, LIVE_DEFAULT);
        shade = stored.getBoolean(SHADE_KEY, SHADE_DEFAULT);
    }

    // One switch by its config name and word: the error to show, or null when it was set.
    static String set(Context context, String command, String word) {
        String key = keyOf(command);
        if (key == null) {
            return "unknown setting " + command;
        }
        Boolean on = NpcGround.onOff(word);
        if (on == null) {
            return command + " must be on or off";
        }
        stored(context).edit().putBoolean(key, on).apply();
        if (LIVE_KEY.equals(key)) {
            live = on;
        } else {
            shade = on;
        }
        AppLog.info("npc mesh " + (LIVE_KEY.equals(key) ? "live" : "shade") + "=" + NpcGround.onOff(on));
        return null;
    }

    // The settings key of a config name; null when it is not one of these switches.
    static String keyOf(String command) {
        if (LIVE_COMMAND.equals(command)) {
            return LIVE_KEY;
        }
        if (SHADE_COMMAND.equals(command)) {
            return SHADE_KEY;
        }
        return null;
    }

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
