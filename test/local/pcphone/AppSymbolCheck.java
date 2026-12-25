package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

public final class AppSymbolCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        statusBarShowsTheRobot();
        cameraNotificationShowsTheRobotWithCamera();
        launcherShowsTheWhiteRobotOnRed();
        wavesSymbolIsGone();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void statusBarShowsTheRobot() {
        String icon = read("src/local/pcphone/StatusIcon.java");
        expect("main status icon is the robot", true, icon.contains("\"ic_stat_robot\""));
        expect("camera status icon is the robot with camera", true, icon.contains("\"ic_stat_robot_camera\""));
        expect("falls back to a system icon", true, icon.contains("android.R.drawable."));
        expect("robot drawable exists", true, Files.exists(Paths.get("res/drawable/ic_stat_robot.xml")));
        expect("robot status icon is plain white", true, read("res/drawable/ic_stat_robot.xml").contains("#FFFFFFFF"));
        expect("voice notification uses the robot", true, read("src/local/pcphone/VoiceService.java").contains("StatusIcon.resource(this)"));
        expect("job notification uses the robot", true, read("src/local/pcphone/JobNotifier.java").contains("StatusIcon.resource(context)"));
    }

    private static void cameraNotificationShowsTheRobotWithCamera() {
        String camera = read("src/local/pcphone/CameraService.java");
        expect("camera notification uses the camera variant", true, camera.contains("setSmallIcon(StatusIcon.camera(this))"));
        expect("camera notification has no other small icon", 1, count(camera, "setSmallIcon("));
        expect("robot with camera drawable exists", true, Files.exists(Paths.get("res/drawable/ic_stat_robot_camera.xml")));
        expect("robot with camera is plain white", true, read("res/drawable/ic_stat_robot_camera.xml").contains("#FFFFFFFF"));
    }

    private static void launcherShowsTheWhiteRobotOnRed() {
        expect("launcher background is red", true, read("res/drawable/ic_launcher_background.xml").contains("#FFC62828"));
        String foreground = read("res/drawable/ic_launcher_foreground.xml");
        expect("launcher robot is white", true, foreground.contains("#FFFFFFFF"));
        expect("launcher robot has the status robot's outline", true, foreground.contains(pathData(read("res/drawable/ic_stat_robot.xml"))));
        String adaptive = read("res/mipmap-anydpi-v26/ic_launcher.xml");
        expect("adaptive icon background", true, adaptive.contains("@drawable/ic_launcher_background"));
        expect("adaptive icon foreground", true, adaptive.contains("@drawable/ic_launcher_foreground"));
    }

    private static void wavesSymbolIsGone() {
        expect("waves drawable removed", false, Files.exists(Paths.get("res/drawable/ic_stat_waves.xml")));
        for (String folder : new String[] {"src", "res"}) {
            try (Stream<Path> files = Files.walk(Paths.get(folder))) {
                files.filter(Files::isRegularFile).forEach(file ->
                    expect("no waves reference in " + file, false, read(file.toString()).contains("ic_stat_waves")));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        expect("no waves reference in the manifest", false, read("AndroidManifest.xml").contains("ic_stat_waves"));
    }

    private static String pathData(String vector) {
        int start = vector.indexOf("android:pathData=\"") + "android:pathData=\"".length();
        return vector.substring(start, vector.indexOf('"', start));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (!wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
