package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// The diagnostic-line switch: on by default, off makes AppLog.debug() write nothing, and the measurement lines use it.
// Run from the repository root (it reads the sources), with android.jar on the class path.
public final class DebugLogCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        checkSwitch();
        checkSources();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void checkSwitch() {
        expect("on by default", true, AppLog.DEBUG_LINES_DEFAULT);
        expect("starts on", true, AppLog.debugLinesOn());
        expect("key", "debug_log", AppLog.DEBUG_LINES_KEY);
        long before = AppLog.liveAfter(0).newest;
        AppLog.debugLines(false);
        expect("switched off", false, AppLog.debugLinesOn());
        // android.jar's Log.d throws "Stub!", so returning normally proves debug() stopped before logcat and keep().
        String problem = null;
        try {
            AppLog.debug("ar perf fps shown=1.0");
        } catch (Throwable thrown) {
            problem = thrown.toString();
        }
        expect("off writes nothing to logcat", "null", String.valueOf(problem));
        expect("off keeps no line", before, AppLog.liveAfter(0).newest);
        AppLog.debugLines(true);
        expect("switched on", true, AppLog.debugLinesOn());
        boolean reachedLog = false;
        try {
            AppLog.debug("ar perf fps shown=1.0");
        } catch (Throwable thrown) {
            reachedLog = true;
        }
        expect("on goes on to logcat (the stub throws)", true, reachedLog);
    }

    private static void checkSources() {
        String vision = read("src/local/pcphone/ArVision.java");
        String[] moved = {
            "AppLog.debug(ArMeter.line());",
            "AppLog.debug(steadyLine);",
            "AppLog.debug(String.format(java.util.Locale.ROOT, \"ar heap MB",
            "AppLog.debug(\"ar camera supported: camera \"",
            "AppLog.debug(\"ar camera: chose \"",
            "AppLog.debug(\"ar camera: no config fits image \"",
            "AppLog.debug(\"ar camera config \"",
            "AppLog.debug(String.format(java.util.Locale.ROOT, \"ar gpu window",
            "AppLog.debug(\"ar gpu outline \"",
            "AppLog.debug(\"ar display geometry",
            "AppLog.debug(\"ar occlusion depth \" + image",
        };
        for (String line : moved) {
            expect("debug: " + line, true, vision.contains(line));
        }
        String[] kept = {
            "AppLog.info(\"ar gpu off, CPU picture path: \" + why);",
            "AppLog.info(\"ar steady \" + (on ? \"on\" : \"off\"));",
            "AppLog.info(\"ar occlusion \" + (used ? \"on\" : \"off\")",
            "AppLog.info(\"ar occlusion depth failed: \"",
            "AppLog.info(\"ar vision error: \" + why);",
        };
        for (String line : kept) {
            expect("info: " + line, true, vision.contains(line));
        }
        String service = read("src/local/pcphone/VoiceService.java");
        expect("config command", true, service.contains("trimmed.startsWith(\"config debug-log \")"));
        expect("config applies at once", true, service.contains("AppLog.debugLines(value.equals(\"on\"));"));
        expect("status field", true, service.contains("builder.put(\"debug_log\", AppLog.debugLinesOn());"));
        String log = read("src/local/pcphone/AppLog.java");
        expect("read at start", true, log.contains("getBoolean(DEBUG_LINES_KEY, DEBUG_LINES_DEFAULT)"));
        expect("settings row", true, read("src/local/pcphone/SettingsActivity.java").contains("\"config debug-log \""));
        expect("help", true, read("client/pcphone.js").contains("debug-log on|off"));
        expect("README", true, read("README.md").contains("pcphone config debug-log on|off"));
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
