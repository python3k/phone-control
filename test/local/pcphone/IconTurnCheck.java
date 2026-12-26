package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Option R1: the camera pane's button icons turn to stay upright as the phone turns (snapped to quarters, with
// hysteresis, animated), the layout stays; the listener runs only while the pane shows and the page is in front.
public final class IconTurnCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        snapping();
        iconAngle();
        shortWayRound();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void snapping() {
        expect("upright stays upright", 0, IconTurn.snapped(0, 10));
        expect("past halfway but within the hysteresis: stays", 0, IconTurn.snapped(0, 70));
        expect("75 degrees is still the boundary plus 30", 0, IconTurn.snapped(0, 75));
        expect("beyond it: a quarter turn", 90, IconTurn.snapped(0, 76));
        expect("coming back: kept until 30 past halfway the other way", 90, IconTurn.snapped(90, 20));
        expect("then upright again", 0, IconTurn.snapped(90, 14));
        expect("the other side", 270, IconTurn.snapped(0, 280));
        expect("near 360 is upright", 0, IconTurn.snapped(270, 350));
        expect("upside down", 180, IconTurn.snapped(90, 190));
        expect("flat on the table (unknown): kept", 270, IconTurn.snapped(270, IconTurn.UNKNOWN));
        expect("a jump across: nearest quarter", 180, IconTurn.snapped(0, 175));
    }

    private static void iconAngle() {
        expect("upright: no turn", 0, IconTurn.iconDegrees(0, 0));
        expect("phone turned left (270): icons turn a quarter clockwise", 90, IconTurn.iconDegrees(270, 0));
        expect("phone turned right (90): icons turn a quarter back", 270, IconTurn.iconDegrees(90, 0));
        expect("upside down", 180, IconTurn.iconDegrees(180, 0));
        expect("the display already turned with the phone: no turn", 0, IconTurn.iconDegrees(270, 90));
    }

    private static void shortWayRound() {
        expect("0 to 90", 90, IconTurn.shortest(0, 90));
        expect("0 to 270 is a quarter back", -90, IconTurn.shortest(0, 270));
        expect("270 to 0 is a quarter on", 90, IconTurn.shortest(270, 0));
        expect("accumulated angles", 90, IconTurn.shortest(-90, 0));
        expect("half a turn", 180, IconTurn.shortest(0, 180));
    }

    private static void wiring() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String follow = body(page, "private void followPhoneTurn()");
        expect("only while the pane shows and the page is in front", true,
            follow.contains("boolean wanted = pageResumed && cameraPane != null && cameraPane.getVisibility() == View.VISIBLE;"));
        expect("started and stopped", true, follow.contains("phoneTurn.enable();") && follow.contains("phoneTurn.disable();"));
        expect("resume starts it", true, body(page, "protected void onResume()").contains("pageResumed = true;")
            && body(page, "protected void onResume()").contains("followPhoneTurn();"));
        expect("pause stops it", true, body(page, "protected void onPause()").contains("pageResumed = false;\n        followPhoneTurn();"));
        expect("the camera pane opening or closing", true, body(page, "private void showCameraPane(boolean on)").contains("followPhoneTurn();"));
        String turned = body(page, "private void phoneTurned(int degrees)");
        expect("snapped with hysteresis", true, turned.contains("IconTurn.snapped(phoneQuarter, degrees)"));
        expect("the short way round, animated 200 ms, every button of the column (eraser too)", true,
            turned.contains("iconsTurned += IconTurn.shortest(iconsTurned, icons);")
                && turned.contains("paneButtons.getChildAt(i).animate().rotation(iconsTurned).setDuration(ICON_TURN_MS).start();")
                && page.contains("ICON_TURN_MS = 200;"));
        expect("no re-layout", false, turned.contains("requestLayout"));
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
        return "";
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + got);
        }
    }
}
