package local.pcphone;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

// An NPC plug-in's files, kept in the app's own files per model (its GLB's SHA-256), on top of the generic engine:
// its joint table (limits: the skeleton test's joint_ranges.json, rows), corrective drivers (correctives: drivers),
// role map for an unknown rig (roles) and shape names (shapes). Which kind a JSON text is, and where each is kept.
// One job: storing plug-in files. Plain Java, no Android types.
final class NpcRigData {

    static final String FOLDER = "npc-rig";
    static final String LIMITS = "limits";
    static final String CORRECTIVES = "correctives";
    static final String ROLES = "roles";
    static final String SHAPES = "shapes";

    private final File folder;

    NpcRigData(File filesDir) {
        this.folder = new File(filesDir, FOLDER);
    }

    // The kind of a plug-in file by its top-level key, null for none.
    static String kind(String json) {
        if (json.contains("\"rows\"")) {
            return LIMITS;
        }
        if (json.contains("\"drivers\"")) {
            return CORRECTIVES;
        }
        if (json.contains("\"roles\"")) {
            return ROLES;
        }
        if (json.contains("\"shapes\"")) {
            return SHAPES;
        }
        return null;
    }

    // A model key the folder can hold: a SHA-256 or an AR figure's own key.
    static boolean validModel(String model) {
        return model != null && model.matches("[0-9A-Za-z_-]{1,80}");
    }

    void keep(String model, String kind, String json) throws IOException {
        File dir = new File(folder, model);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("no folder " + dir);
        }
        Files.write(new File(dir, kind + ".json").toPath(), json.getBytes(StandardCharsets.UTF_8));
    }

    // The kept file of this kind for the model, null when there is none.
    String read(String model, String kind) {
        if (!validModel(model)) {
            return null;
        }
        File file = new File(new File(folder, model), kind + ".json");
        try {
            return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
