package local.pcphone;

public final class ListeningRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("everything allows", true, ListeningRule.wantsToListen(false, false, false));
        expect("muted by the user blocks, also after an AI resume (paused is false)", false, ListeningRule.wantsToListen(true, false, false));
        expect("muted and paused is still blocked", false, ListeningRule.wantsToListen(true, true, false));
        expect("paused by the AI blocks", false, ListeningRule.wantsToListen(false, true, false));
        expect("an active call blocks (the call guard stays)", false, ListeningRule.wantsToListen(false, false, true));
        String rule = read("src/local/pcphone/ListeningRule.java");
        expect("no AI needs to be attached to listen", false, rule.contains("claudeAttached"));
        String service = read("src/local/pcphone/VoiceService.java");
        expect("the service asks the rule without the AI's presence", true,
            service.contains("ListeningRule.wantsToListen(userMuted, paused, callActive())"));
        expect("the microphone switch no longer refuses without a conversation", false,
            service.contains("put(\"where\", \"microphone\").put(\"message\", \"no active conversation\")"));
        expect("the selected tab going offline no longer turns the microphone off", false,
            service.contains("setMicrophone(false, \"the selected conversation went offline\")"));
        expect("losing the AI no longer stops listening", false,
            service.substring(service.indexOf("private void enforceClaudeConnection()"), service.indexOf("private void setRichText(")).contains("stopListeningNow()"));
        expect("speech heard without an AI is kept for the queue", true, service.contains("boolean wanted = !paused;"));
        expect("the call guard still decides callActive", true, service.contains("return callGuard && callWatcher != null && callWatcher.callActive();"));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static String read(String path) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void expect(String name, boolean expected, boolean actual) {
        checks++;
        if (expected != actual) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
