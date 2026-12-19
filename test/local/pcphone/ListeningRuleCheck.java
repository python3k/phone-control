package local.pcphone;

public final class ListeningRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("everything allows", true, ListeningRule.wantsToListen(false, false, true, true, false, false));
        expect("muted by the user blocks, also after an AI resume (paused is false)", false, ListeningRule.wantsToListen(true, false, true, true, false, false));
        expect("muted and paused is still blocked", false, ListeningRule.wantsToListen(true, true, true, true, false, false));
        expect("paused by the AI blocks", false, ListeningRule.wantsToListen(false, true, true, true, false, false));
        expect("no Claude attached blocks when connected-only is on", false, ListeningRule.wantsToListen(false, false, true, false, false, false));
        expect("no Claude attached is fine when connected-only is off", true, ListeningRule.wantsToListen(false, false, false, false, false, false));
        expect("an active call blocks", false, ListeningRule.wantsToListen(false, false, true, true, true, false));
        expect("an active call blocks even with connected-only off", false, ListeningRule.wantsToListen(false, false, false, true, true, false));
        expect("the user mute holds with connected-only off", false, ListeningRule.wantsToListen(true, false, false, false, false, false));
        expect("captions on listen with no Claude attached", true, ListeningRule.wantsToListen(false, false, true, false, false, true));
        expect("captions on still stop during a call", false, ListeningRule.wantsToListen(false, false, true, false, true, true));
        expect("captions on still obey the user mute", false, ListeningRule.wantsToListen(true, false, true, false, false, true));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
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
