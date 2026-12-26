package local.pcphone;

import java.util.Locale;

// One 3D build's progress bar, weighted from the measured grid-128 run on the phone (docs/npc-360.md): loading the
// model, reading the photo (the encoder, one call without inner progress), the shape (the grid query, exact per
// slice), the surface with its colours, and the views drawn in the app. A stage without inner progress moves by the
// time the last run took and holds at TIMED_HOLD of its share until it returns.
final class MeshProgress {

    enum Stage {
        LOAD("loading", 10),
        ENCODE("reading photo", 60),
        GRID("shape", 25),
        SURFACE("finishing", 3),
        VIEWS("finishing", 2);

        final String label;
        final int weight;

        Stage(String label, int weight) {
            this.label = label;
            this.weight = weight;
        }

        static Stage named(String name) {
            for (Stage stage : values()) {
                if (stage.name().equals(name)) {
                    return stage;
                }
            }
            return LOAD;
        }
    }

    static final double TIMED_HOLD = 0.95;

    private MeshProgress() {
    }

    // The whole bar, 0 to 100, for a stage and how far it is (0 to 1).
    static int percent(Stage stage, double fraction) {
        int before = 0;
        for (Stage earlier : Stage.values()) {
            if (earlier == stage) {
                break;
            }
            before += earlier.weight;
        }
        double inside = Math.max(0, Math.min(1, fraction));
        return (int) Math.floor(before + stage.weight * inside);
    }

    // How far a stage without inner progress is, by the time it took last time; never past TIMED_HOLD.
    static double timed(long elapsedMs, long expectedMs) {
        if (expectedMs <= 0) {
            return 0;
        }
        return Math.min(TIMED_HOLD, Math.max(0, (double) elapsedMs / expectedMs));
    }

    // What the thumbnail reads under its bar, such as "42% shape".
    static String label(int percent, Stage stage) {
        return String.format(Locale.ROOT, "%d%% %s", percent, stage.label);
    }
}
