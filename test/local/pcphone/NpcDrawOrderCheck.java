package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Figures cover each other by their distance from the camera, not by the order they were attached: every frame, both
// drawing paths (GL and Canvas) draw the farthest first, and the placing dot stays on top of every figure.
public final class NpcDrawOrderCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        farthestFirst();
        followsTheCamera();
        tiesKeepIdOrder();
        bothPathsUseIt();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void farthestFirst() {
        Map<Long, float[]> feet = new HashMap<>();
        feet.put(1L, new float[] {0, 0, -1});
        feet.put(2L, new float[] {0, 0, -3});
        feet.put(3L, new float[] {0, 0, -2});
        expect("farthest first, newest not on top", Arrays.asList(2L, 3L, 1L), NpcMath.farthestFirst(feet, new float[] {0, 0, 0}));
        expect("height counts too", Arrays.asList(2L, 1L), NpcMath.farthestFirst(points(1L, new float[] {0, 0, -1}, 2L, new float[] {0, 3, -1}), new float[] {0, 0, 0}));
        expect("nothing placed", Arrays.<Long>asList(), NpcMath.farthestFirst(new HashMap<>(), new float[] {0, 0, 0}));
    }

    private static void followsTheCamera() {
        Map<Long, float[]> feet = points(1L, new float[] {0, 0, -1}, 2L, new float[] {0, 0, -3});
        expect("from the front", Arrays.asList(2L, 1L), NpcMath.farthestFirst(feet, new float[] {0, 0, 0}));
        expect("walked around to the back: the order flips", Arrays.asList(1L, 2L), NpcMath.farthestFirst(feet, new float[] {0, 0, -5}));
    }

    private static void tiesKeepIdOrder() {
        Map<Long, float[]> feet = points(7L, new float[] {1, 0, 0}, 4L, new float[] {-1, 0, 0});
        expect("equal distance: by id", Arrays.asList(4L, 7L), NpcMath.farthestFirst(feet, new float[] {0, 0, 0}));
        expect("stable on the next frame", Arrays.asList(4L, 7L), NpcMath.farthestFirst(feet, new float[] {0, 0, 0}));
    }

    private static void bothPathsUseIt() {
        expect("GL figures in painter's order", true, read("src/local/pcphone/ArVision.java").contains("for (Long id : NpcMath.farthestFirst(points, cameraAt)) {"));
        expect("Canvas sprites in painter's order", true, read("src/local/pcphone/NpcStage.java").contains("for (Long id : NpcMath.farthestFirst(view.npcs, camera)) {"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        int loop = layer.indexOf("for (NpcStage.Sprite sprite : sprites) {");
        int dot = layer.indexOf("placingDot.draw(canvas, fit.x((float) movable.billboard.feetX)");
        expect("placing dot drawn after every figure", true, loop > 0 && dot > loop);
    }

    private static Map<Long, float[]> points(long a, float[] at, long b, float[] bt) {
        Map<Long, float[]> feet = new HashMap<>();
        feet.put(a, at);
        feet.put(b, bt);
        return feet;
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + ", got " + actual);
        }
    }
}
