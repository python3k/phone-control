package local.pcphone;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

// The 3D builds' settings (pcphone config mesh-grid, mesh-threads, mesh-min-mb, mesh-model): the grid size (auto: 128
// while AR runs, 192 otherwise), the model's threads (2 by default, so AR stays smooth), the free memory a build needs
// to start, and the folder holding the TripoSR files. The model is never bundled or downloaded: it is read from that
// folder, else from the app's own folder on the shared storage, which the app reads without any storage permission.
final class MeshSettings {

    static final String GRID_KEY = "mesh_grid";
    static final String THREADS_KEY = "mesh_threads";
    static final String MIN_MB_KEY = "mesh_min_mb";
    static final String MODEL_KEY = "mesh_model";
    static final int GRID_AUTO = 0;
    static final int GRID_WITH_AR = 128;
    static final int GRID_WITHOUT_AR = 192;
    static final int GRID_MIN = 64;
    static final int GRID_MAX = 256;
    static final int THREADS_DEFAULT = 2;
    static final int THREADS_MAX = 4;
    static final long MIN_MB_LOWEST = 800;
    static final long MIN_MB_HIGHEST = 6000;
    static final String DEFAULT_MODEL_FOLDER = "/sdcard/models/triposr/onnx-fernandotonon";
    static final String OWN_MODEL_FOLDER = "triposr";
    static final String ENCODER_FILE = "triposr_encoder_int8.onnx";
    static final String DECODER_FILE = "triposr_decoder.onnx";

    private MeshSettings() {
    }

    // "auto" or a whole number from GRID_MIN to GRID_MAX; GRID_AUTO for auto, -1 when not valid.
    static int parseGrid(String text) {
        if ("auto".equals(text)) {
            return GRID_AUTO;
        }
        int value = whole(text);
        return value >= GRID_MIN && value <= GRID_MAX ? value : -1;
    }

    static int gridFor(int setting, boolean arRunning) {
        if (setting != GRID_AUTO) {
            return setting;
        }
        return arRunning ? GRID_WITH_AR : GRID_WITHOUT_AR;
    }

    // 1 to THREADS_MAX; -1 when not valid.
    static int parseThreads(String text) {
        int value = whole(text);
        return value >= 1 && value <= THREADS_MAX ? value : -1;
    }

    static long parseMinMb(String text) {
        int value = whole(text);
        return value >= MIN_MB_LOWEST && value <= MIN_MB_HIGHEST ? value : -1;
    }

    static int grid(Context context) {
        return stored(context).getInt(GRID_KEY, GRID_AUTO);
    }

    static int threads(Context context) {
        return stored(context).getInt(THREADS_KEY, THREADS_DEFAULT);
    }

    static long minMb(Context context) {
        return stored(context).getLong(MIN_MB_KEY, MeshMemoryGate.DEFAULT_START_MB);
    }

    static String modelSetting(Context context) {
        return stored(context).getString(MODEL_KEY, DEFAULT_MODEL_FOLDER);
    }

    static void store(Context context, String key, Object value) {
        SharedPreferences.Editor editor = stored(context).edit();
        if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else {
            editor.putString(key, String.valueOf(value));
        }
        editor.apply();
    }

    // The first folder holding both model files the app can read, else null.
    static File modelFolder(Context context) {
        File own = context.getExternalFilesDir(null);
        return firstReadable(new File(modelSetting(context)), own == null ? null : new File(own, OWN_MODEL_FOLDER));
    }

    static File firstReadable(File... folders) {
        for (File folder : folders) {
            if (folder != null && new File(folder, ENCODER_FILE).canRead() && new File(folder, DECODER_FILE).canRead()) {
                return folder;
            }
        }
        return null;
    }

    // The short note a 360 circle shows when no model can be read.
    static String missingText(Context context) {
        File own = context.getExternalFilesDir(null);
        return "3D model not found: put " + ENCODER_FILE + " and " + DECODER_FILE + " in " + modelSetting(context)
            + (own == null ? "" : " or " + new File(own, OWN_MODEL_FOLDER).getAbsolutePath());
    }

    private static int whole(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException | NullPointerException e) {
            return -1;
        }
    }

    private static SharedPreferences stored(Context context) {
        return context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
    }
}
