package local.pcphone;

import android.content.Context;

// The 3D texture size setting (config figure-texture 4096|2048, the settings screen's "3D texture size"): the longer
// side a textured 3D file's picture (a GLB) is kept at for the live drawing on the graphics chip. 4096 (the default)
// keeps the texture bake's atlas whole (64 MB of graphics memory); 2048 uses a quarter. Applies to figures loaded
// after the change. Kept in the settings; the builder reads the volatile copy.
final class FigureTextureSettings {

    static final String KEY = "figure_texture_px";
    static final String COMMAND = "figure-texture";
    static final String[] CHOICES = {"4096", "2048"};
    static final int DEFAULT_PX = 4096;

    static volatile int maxPx = DEFAULT_PX;

    private FigureTextureSettings() {
    }

    static void load(Context context) {
        maxPx = stored(context);
    }

    static int stored(Context context) {
        Integer px = parse(String.valueOf(context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).getInt(KEY, DEFAULT_PX)));
        return px == null ? DEFAULT_PX : px;
    }

    // The error to show, or null when it was set.
    static String set(Context context, String word) {
        Integer px = parse(word);
        if (px == null) {
            return COMMAND + " must be 4096 or 2048";
        }
        context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putInt(KEY, px).apply();
        maxPx = px;
        AppLog.info("figure texture px=" + px);
        return null;
    }

    // 4096 or 2048; null for anything else.
    static Integer parse(String word) {
        if (word == null) {
            return null;
        }
        for (String choice : CHOICES) {
            if (choice.equals(word.trim())) {
                return Integer.valueOf(choice);
            }
        }
        return null;
    }
}
