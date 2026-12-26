package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;

// How AR is drawn: by the processor (the default, the fallback) or by the graphics chip (experimental). Read at each
// AR start; switching the chip off also ends GL drawing in a running session.
final class ArDrawSettings {

    static final String GPU_KEY = "ar_gpu";
    static final boolean GPU_DEFAULT = false;
    static final String CPU = "cpu";
    static final String GPU = "gpu";

    private ArDrawSettings() {
    }

    static boolean gpuOn(Context context) {
        return stored(context).getBoolean(GPU_KEY, GPU_DEFAULT);
    }

    static String drawCode(boolean gpu) {
        return gpu ? GPU : CPU;
    }

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
