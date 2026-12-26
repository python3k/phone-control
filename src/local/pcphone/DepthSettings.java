package local.pcphone;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The depth fusion builder's settings (pcphone config depth-model FOLDER, depth-precision int8|fp32): where Depth
// Anything V2 Small is read from and which of its two files is tried first. The model is never bundled or downloaded:
// it is read from that folder, else from the app's own folder on the shared storage (readable without any storage
// permission). The other precision is the fallback when the preferred file is missing or does not load.
final class DepthSettings {

    static final String MODEL_KEY = "depth_model";
    static final String PRECISION_KEY = "depth_precision";
    static final String DEFAULT_FOLDER = "/sdcard/models/depth-anything-v2-small";
    static final String OWN_FOLDER = "depth-anything-v2-small";

    enum Precision {
        INT8("model_int8.onnx"), FP32("model.onnx");

        final String file;

        Precision(String file) {
            this.file = file;
        }

        String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        Precision other() {
            return this == INT8 ? FP32 : INT8;
        }

        // null when the text names no precision.
        static Precision of(String text) {
            if (text == null) {
                return null;
            }
            for (Precision precision : values()) {
                if (precision.code().equals(text.trim().toLowerCase(Locale.ROOT))) {
                    return precision;
                }
            }
            return null;
        }
    }

    // A model file to try, with the precision it holds.
    static final class Candidate {
        final File file;
        final Precision precision;

        Candidate(File file, Precision precision) {
            this.file = file;
            this.precision = precision;
        }
    }

    final String folder;
    final File ownFolder;
    final Precision precision;

    DepthSettings(String folder, File ownFolder, Precision precision) {
        this.folder = folder;
        this.ownFolder = ownFolder;
        this.precision = precision;
    }

    static DepthSettings defaults() {
        return new DepthSettings(DEFAULT_FOLDER, null, Precision.INT8);
    }

    static DepthSettings stored(Context context) {
        android.content.SharedPreferences stored = context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
        Precision precision = Precision.of(stored.getString(PRECISION_KEY, Precision.INT8.code()));
        File own = context.getExternalFilesDir(null);
        return new DepthSettings(stored.getString(MODEL_KEY, DEFAULT_FOLDER), own == null ? null : new File(own, OWN_FOLDER),
            precision == null ? Precision.INT8 : precision);
    }

    static void store(Context context, String key, String value) {
        context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putString(key, value).apply();
    }

    // The readable model files in the order to try them: the preferred precision first (set folder, then own
    // folder), then the other one.
    List<Candidate> candidates() {
        List<Candidate> found = new ArrayList<>();
        for (Precision each : new Precision[] {precision, precision.other()}) {
            for (File place : folders()) {
                File file = new File(place, each.file);
                if (file.canRead()) {
                    found.add(new Candidate(file, each));
                }
            }
        }
        return found;
    }

    // Why a depth fusion build cannot start when no model file can be read.
    String missingText() {
        StringBuilder where = new StringBuilder();
        for (File place : folders()) {
            where.append(where.length() == 0 ? "" : " or ").append(place.getPath());
        }
        return "depth model not found: put " + Precision.INT8.file + " or " + Precision.FP32.file + " of Depth Anything V2 Small in " + where;
    }

    private List<File> folders() {
        List<File> places = new ArrayList<>();
        places.add(new File(folder));
        if (ownFolder != null) {
            places.add(ownFolder);
        }
        return places;
    }
}
