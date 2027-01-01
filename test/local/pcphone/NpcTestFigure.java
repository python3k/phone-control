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
//   smile     a rigged GLB with face morphs        textured  a rigged GLB with textures
//   animated  a rigged GLB with motion clips       latest    the newest rigged GLB, with an idle and a walk clip
//   data      the folder with its own joint_ranges.json and correctives
// A key that is missing gives a path that does not exist: the checks that need it say they skip.
final class NpcTestFigure {

    private static final String DEFAULT = "/mnt/sdcard/3d-models/npc-test-figure.properties";
    private static final Properties FILES = read();

    private NpcTestFigure() {
    }

    static Path file(String key) {
        return Paths.get(FILES.getProperty(key, "/no-test-figure/" + key));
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
