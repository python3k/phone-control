package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class ArDrawSettingsCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        drawSwitchDefaultsToProcessor();
        drawSwitchChoosesThePath();
        drawSwitchInSettingsAndStatus();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void drawSwitchDefaultsToProcessor() {
        expect("default off: the processor draws", false, ArDrawSettings.GPU_DEFAULT);
        expect("stored key", "ar_gpu", ArDrawSettings.GPU_KEY);
        expect("off reads cpu", "cpu", ArDrawSettings.drawCode(false));
        expect("on reads gpu", "gpu", ArDrawSettings.drawCode(true));
    }

    private static void drawSwitchChoosesThePath() {
        String vision = read("src/local/pcphone/ArVision.java");
        String run = body(vision, "public void run()");
        expect("renderer only when the switch is on", true, run.contains("renderer = ArDrawSettings.gpuOn(context) ? startRenderer(gl, texture) : null;"));
        expect("off logs the processor path", true, run.contains("ar drawing by the processor (Settings), CPU picture path"));
        expect("GL path only with a renderer", true, run.contains("gpu = renderer != null;"));
        expect("matching camera config only for GL", true, run.contains("if (renderer != null) {\n                chooseMatchingCameraConfig(session);"));
        expect("GL init failure still falls back", true, body(vision, "private ArGlRenderer startRenderer(").contains("ar gpu off, CPU picture path"));
        expect("GL failure while running still falls back", true, body(vision, "private void drawGpu(").contains("gpuOff("));
        expect("switching off in a session ends GL", true, body(vision, "void gpuOffBySetting()").contains("gpuOff(\"switched off in Settings\")"));
        String service = read("src/local/pcphone/CameraService.java");
        String changed = body(service, "static void arDrawChanged()");
        expect("camera service ends GL when switched off", true, changed.contains("!ArDrawSettings.gpuOn(service)") && changed.contains("vision.gpuOffBySetting();"));
        expect("preview path shows what runs", true, body(service, "static String arPreviewPath()").contains("vision.drawsWithGl() ? \"gl\" : \"cpu\""));
    }

    private static void drawSwitchInSettingsAndStatus() {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config command", true, voice.contains("} else if (trimmed.startsWith(\"config ar-gpu \")) {"));
        String set = body(voice, "private void setArGpu(");
        expect("config stores the key", true, set.contains("putBoolean(ArDrawSettings.GPU_KEY, value.equals(\"on\"))"));
        expect("config tells the camera", true, set.contains("CameraService.arDrawChanged();"));
        expect("config refuses other words", true, set.contains("ar-gpu must be on or off"));
        expect("pcphone status ar_draw", true, voice.contains("builder.put(\"ar_draw\", ArDrawSettings.drawCode(ArDrawSettings.gpuOn(this)));"));
        expect("pcphone status ar_preview", true, voice.contains("builder.put(\"ar_preview\", CameraService.arPreviewPath());"));
        String npc = read("src/local/pcphone/NpcCommand.java");
        expect("npc status ar_draw", true, npc.contains(".put(\"ar_draw\", ArDrawSettings.drawCode("));
        expect("npc status ar_preview", true, npc.contains(".put(\"ar_preview\", CameraService.arPreviewPath())"));
        String settings = read("src/local/pcphone/SettingsActivity.java");
        expect("switch title", true, settings.contains("\"Draw AR with the graphics chip (experimental)\""));
        expect("small print", true, settings.contains("\"Smoother, still experimental. Off uses the processor.\""));
        expect("switch row with default off", true, settings.contains("noteSwitchRow(AR_GPU_TITLE, stored.getBoolean(ArDrawSettings.GPU_KEY, ArDrawSettings.GPU_DEFAULT), \"config ar-gpu \", AR_GPU_NOTE)"));
        int camera = settings.indexOf("rows.addView(text(\"Camera\", 19, TEXT));");
        int anchor = settings.indexOf("rows.addView(arAnchorRow(");
        int gpu = settings.indexOf("rows.addView(noteSwitchRow(AR_GPU_TITLE");
        expect("in the Camera section after the AR anchor switch", true, camera >= 0 && anchor > camera && gpu > anchor);
        expect("client usage", true, read("client/pcphone.js").contains("ar-gpu on|off"));
        String readme = read("README.md");
        expect("README names the switch", true, readme.contains("Draw AR with the graphics chip (experimental)") && readme.contains("`pcphone config ar-gpu on|off`"));
        expect("README status field", true, readme.contains("`ar_draw`"));
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, at + 1);
                }
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
