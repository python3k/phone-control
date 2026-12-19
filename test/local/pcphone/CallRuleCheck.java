package local.pcphone;

public final class CallRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("idle, no recording", false, CallRule.callActive(0, false, false));
        expect("carrier call mode", true, CallRule.callActive(2, false, false));
        expect("carrier call mode while own route is set", true, CallRule.callActive(2, true, false));
        expect("communication mode not set by the app (other app call)", true, CallRule.callActive(3, false, false));
        expect("communication mode set by the app, nothing else", false, CallRule.callActive(3, true, false));
        expect("communication mode set by the app, other app records the call source", true, CallRule.callActive(3, true, true));
        expect("normal mode, other app records the call source", true, CallRule.callActive(0, false, true));
        expect("normal mode, app flag set but mode normal", false, CallRule.callActive(0, true, false));
        expect("ringtone mode is not a call", false, CallRule.callActive(1, false, false));
        expect("call screening mode is not a call", false, CallRule.callActive(4, false, false));
        expect("voice communication source is a call source", true, CallRule.isCallSource(7));
        expect("voice call source is a call source", true, CallRule.isCallSource(4));
        expect("voice recognition source is not a call source", false, CallRule.isCallSource(6));
        expect("microphone source is not a call source", false, CallRule.isCallSource(1));
        expect("camcorder source is not a call source", false, CallRule.isCallSource(5));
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
