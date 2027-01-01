package local.pcphone;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

// Where the checks find a real humanoid figure. Its files are named in a properties file outside the repository
// (NPC_TEST_FIGURE, else DEFAULT), so no figure is named here and another one can be tested by changing that file:
//   latest    the newest rigged GLB, with an idle and a walk clip: what most checks run on
//   textured  a rigged GLB with textures           smile     a rigged GLB with face morphs
//   data      a folder with a joint_ranges.json and correctives, for the checks that load such a table
// A key that is missing gives a path that does not exist: the checks that need it say they skip.
final class NpcTestFigure {

    private static final String DEFAULT = "/mnt/sdcard/3d-models/npc-test-figure.properties";
    private static final Properties FILES = read();

    private NpcTestFigure() {
    }

    static Path file(String key) {
        return Paths.get(FILES.getProperty(key, "/no-test-figure/" + key));
    }

    // The figure-to-glTF matrix as the app makes it from the skin: 1 = its height, the origin on the floor under it. Files
    // differ in size and in where their origin lies (the feet, the hips).
    static float[] frame(GlbModel model) {
        return frame(model.mesh.positions);
    }

    static float[] frame(float[] positions) {
        float low = Float.MAX_VALUE;
        float high = -Float.MAX_VALUE;
        for (int i = 1; i < positions.length; i += 3) {
            low = Math.min(low, positions[i]);
            high = Math.max(high, positions[i]);
        }
        float[] m = new float[16];
        m[0] = m[5] = m[10] = high - low;
        m[13] = low;
        m[15] = 1;
        return m;
    }

    private static Properties read() {
        Properties p = new Properties();
        String named = System.getenv("NPC_TEST_FIGURE");
        Path from = Paths.get(named == null ? DEFAULT : named);
        if (Files.exists(from)) {
            try (Reader in = Files.newBufferedReader(from, StandardCharsets.UTF_8)) {
                p.load(in);
            } catch (IOException e) {
                System.out.println("the test figure's file cannot be read: " + e.getMessage());
            }
        }
        return p;
    }
}
