package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

// Source checks: the main message box keeps the cursor after sending and when messages arrive,
// unless the user is typing in a thread reply box.
public class InputFocusCheck {
    private static int failures;

    public static void main(String[] args) throws Exception {
        String page = new String(Files.readAllBytes(Paths.get("src/local/pcphone/ConversationActivity.java")), StandardCharsets.UTF_8);
        int send = page.indexOf("private void sendTyped()");
        int sendEnd = page.indexOf("\n    }\n", send);
        check("sending puts the cursor back", send > 0 && page.substring(send, sendEnd).contains("keepMainInputFocus();"));
        int render = page.indexOf("messages.removeAllViews();");
        check("re-render keeps the main box focused when no thread box is", render > 0
            && page.indexOf("keepMainInputFocus();", render) > render);
        check("main box marks itself active on focus", page.contains("mainInputActive = true;"));
        check("thread box takes over", page.contains("mainInputActive = false;"));
        int keep = page.indexOf("private void keepMainInputFocus()");
        check("never steals from a thread box", keep > 0 && page.indexOf("focusedThreadInput() == null", keep) > keep);
        System.out.println("InputFocusCheck failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }
}
