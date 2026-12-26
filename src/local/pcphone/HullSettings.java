package local.pcphone;

import android.content.Context;

// The visual hull's settings (pcphone config hull-grid 64..192, hull-tolerance 1..4): the voxel cells over the
// figure's height, and in how many views a voxel must fall outside the silhouette before it is carved away.
final class HullSettings {

    static final String GRID_KEY = "hull_grid";
    static final String TOLERANCE_KEY = "hull_tolerance";
    static final int GRID_MIN = 64;
    static final int GRID_MAX = 192;
    static final int GRID_DEFAULT = 128;
    static final int TOLERANCE_MIN = 1;
    static final int TOLERANCE_MAX = 4;
    static final int TOLERANCE_DEFAULT = 2;

    final int grid;
    final int tolerance;

    HullSettings(int grid, int tolerance) {
        this.grid = grid;
        this.tolerance = tolerance;
    }

    static HullSettings defaults() {
        return new HullSettings(GRID_DEFAULT, TOLERANCE_DEFAULT);
    }

    static HullSettings stored(Context context) {
        android.content.SharedPreferences stored = context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE);
        return new HullSettings(clamp(stored.getInt(GRID_KEY, GRID_DEFAULT), GRID_MIN, GRID_MAX, GRID_DEFAULT),
            clamp(stored.getInt(TOLERANCE_KEY, TOLERANCE_DEFAULT), TOLERANCE_MIN, TOLERANCE_MAX, TOLERANCE_DEFAULT));
    }

    static void store(Context context, String key, int value) {
        context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putInt(key, value).apply();
    }

    // GRID_MIN to GRID_MAX; -1 when not valid.
    static int parseGrid(String text) {
        return within(text, GRID_MIN, GRID_MAX);
    }

    // TOLERANCE_MIN to TOLERANCE_MAX; -1 when not valid.
    static int parseTolerance(String text) {
        return within(text, TOLERANCE_MIN, TOLERANCE_MAX);
    }

    private static int within(String text, int low, int high) {
        try {
            int value = Integer.parseInt(text == null ? "" : text.trim());
            return value >= low && value <= high ? value : -1;
        } catch (NumberFormatException wrong) {
            return -1;
        }
    }

    private static int clamp(int value, int low, int high, int fallback) {
        return value >= low && value <= high ? value : fallback;
    }
}
