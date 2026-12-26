package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;

// How AR is drawn: by the processor (the default, the fallback) or by the graphics chip (experimental), and what the
// graphics chip adds: hiding figures behind real objects and a steady picture. Read at each AR start; switching the
// chip off also ends GL drawing in a running session, and occlusion and the steady picture follow their switches at once.
final class ArDrawSettings {

    static final String GPU_KEY = "ar_gpu";
    static final boolean GPU_DEFAULT = false;
    static final String OCCLUSION_KEY = "ar_occlusion";
    static final boolean OCCLUSION_DEFAULT = true;
    static final String STEADY_KEY = "ar_steady";
    static final boolean STEADY_DEFAULT = true;
    static final String CPU = "cpu";
    static final String GPU = "gpu";

    private ArDrawSettings() {
    }

    static boolean gpuOn(Context context) {
        return stored(context).getBoolean(GPU_KEY, GPU_DEFAULT);
    }

    static boolean occlusionOn(Context context) {
        return stored(context).getBoolean(OCCLUSION_KEY, OCCLUSION_DEFAULT);
    }

    // Occlusion needs the graphics chip: the processor path draws figures whole.
    static boolean occludes(boolean gpuDrawing, boolean occlusionSwitch) {
        return gpuDrawing && occlusionSwitch;
    }

    static boolean steadyOn(Context context) {
        return stored(context).getBoolean(STEADY_KEY, STEADY_DEFAULT);
    }

    // The steady picture needs the graphics chip: the processor path shows the picture as it comes.
    static boolean steadies(boolean gpuDrawing, boolean steadySwitch) {
        return gpuDrawing && steadySwitch;
    }

    static String drawCode(boolean gpu) {
        return gpu ? GPU : CPU;
    }

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
