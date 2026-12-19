package local.pcphone;

public final class CaptureRouteRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("not capturing never restarts", false, CaptureRouteRule.shouldRestart(false, true, false, 100000, 0, 0));
        expect("recorder already on the wanted input needs nothing", false, CaptureRouteRule.shouldRestart(true, true, true, 100000, 0, 0));
        expect("phone route and phone input need nothing", false, CaptureRouteRule.shouldRestart(true, false, false, 100000, 0, 0));
        expect("car wanted but phone microphone in use restarts", true, CaptureRouteRule.shouldRestart(true, true, false, 100000, 0, 0));
        expect("car given back but car microphone still in use restarts", true, CaptureRouteRule.shouldRestart(true, false, true, 100000, 0, 0));
        expect("a restart just happened waits", false, CaptureRouteRule.shouldRestart(true, true, false, 103000, 100000, 1));
        expect("exactly at the wait restarts", true, CaptureRouteRule.shouldRestart(true, true, false, 106000, 100000, 1));
        expect("last allowed retry still restarts", true, CaptureRouteRule.shouldRestart(true, true, false, 200000, 100000, 4));
        expect("after the retry limit it only reports", false, CaptureRouteRule.shouldRestart(true, true, false, 200000, 100000, 5));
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
