package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class CameraPaneButtonsCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        lensIconsNeverShowTheSnapshotCamera();
        paneHasVisionAndTranslationButtons();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void lensIconsNeverShowTheSnapshotCamera() {
        String button = read("src/local/pcphone/CameraSwitchButton.java");
        expect("the lens button never uses the snapshot icon", false, button.contains("Glyph.SNAPSHOT"));
        expect("wide lens has its own icon", true, button.contains("Glyph.LENS_WIDE"));
        expect("ultra-wide lens icon", true, button.contains("Glyph.LENS_ULTRA_WIDE"));
        expect("tele lens icon", true, button.contains("Glyph.LENS_TELE"));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("wide lens is drawn as an iris", true, glyphs.contains("glyph == Glyph.LENS_WIDE) {\n            drawIris("));
        expect("ultra-wide is drawn from the iris", true, body(glyphs, "private void drawUltraWide(").contains("drawIris("));
    }

    private static void paneHasVisionAndTranslationButtons() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("vision button described", true, pane.contains("roundButton(visionIcon, \"Vision transcription\")"));
        expect("translation button described", true, pane.contains("roundButton(translationIcon, \"Translation\")"));
        expect("vision uses the panel's service action", true, pane.contains("VoiceService.ACTION_TOGGLE_VISION"));
        expect("translation uses the panel's service action", true, pane.contains("VoiceService.ACTION_TOGGLE_TRANSLATION"));
        expect("vision comes after interval", true, pane.indexOf("visionButton") > pane.indexOf("buttons.addView(interval"));
        expect("nine buttons in the column (NPC, rotate, full screen, then the eraser, last)", 9, count(pane, "buttons.addButton("));
        expect("rotate comes after the NPC button", true, pane.indexOf("buttons.addButton(rotateButton)") > pane.indexOf("buttons.addButton(npcButton)"));
        expect("full screen comes after the rotate button", true, pane.indexOf("buttons.addButton(fullscreenButton)") > pane.indexOf("buttons.addButton(rotateButton)"));
        String toggle = body(page, "private void toggleFromPane(");
        expect("toggles only while the camera is on", true, toggle.contains("CameraService.modeOn()"));
        String look = body(page, "private void showVisionButtons()");
        expect("yellow ring follows vision", true, look.contains("paneButtonLook(VisionMode.shared.on())"));
        expect("greyed while the camera is off", true, look.contains("DISABLED_ALPHA"));
        expect("pane refresh shows the vision buttons", true, body(page, "private void showCameraPane(").contains("showVisionButtons()"));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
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
