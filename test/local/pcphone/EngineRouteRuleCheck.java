package local.pcphone;

public final class EngineRouteRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("audio auto may use the car", true, EngineRouteRule.mayUseCar(true));
        expect("audio phone stays on the phone", false, EngineRouteRule.mayUseCar(false));
        expect("audio auto names no blocker", EngineRouteRule.CAR_ALLOWED, EngineRouteRule.carBlockedBy(true));
        expect("audio phone names the audio setting", EngineRouteRule.BLOCKED_BY_AUDIO_SETTING, EngineRouteRule.carBlockedBy(false));
        expect("open car link is healthy", true, EngineRouteRule.carLinkHealthy(true, true, "voice_channel_open"));
        expect("closed voice channel is not healthy", false, EngineRouteRule.carLinkHealthy(true, true, "voice_channel_closed"));
        expect("lost hands-free is not healthy", false, EngineRouteRule.carLinkHealthy(true, true, "hands_free_disconnected"));
        expect("mode not held is not healthy", false, EngineRouteRule.carLinkHealthy(true, false, "voice_channel_open"));
        expect("another device is not healthy", false, EngineRouteRule.carLinkHealthy(false, true, "not_the_car"));
        expect("a live input on a healthy link is healthy", true, EngineRouteRule.carInputHealthy(true, true, true));
        expect("only zeros while listening is not healthy", false, EngineRouteRule.carInputHealthy(true, false, true));
        expect("zeros while not listening say nothing", true, EngineRouteRule.carInputHealthy(true, false, false));
        expect("a bad link stays unhealthy", false, EngineRouteRule.carInputHealthy(false, true, true));
        expect("without a communication route plays on the phone speaker", true, EngineRouteRule.voiceOnPhoneSpeaker(false));
        expect("while a communication route is held uses that route", false, EngineRouteRule.voiceOnPhoneSpeaker(true));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
