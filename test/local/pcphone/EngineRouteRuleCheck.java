package local.pcphone;

public final class EngineRouteRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("audio auto may use the car", true, EngineRouteRule.mayUseCar(true));
        expect("audio phone stays on the phone", false, EngineRouteRule.mayUseCar(false));
        expect("audio auto names no blocker", EngineRouteRule.CAR_ALLOWED, EngineRouteRule.carBlockedBy(true));
        expect("audio phone names the audio setting", EngineRouteRule.BLOCKED_BY_AUDIO_SETTING, EngineRouteRule.carBlockedBy(false));
        expect("open car link with live input is healthy", true, EngineRouteRule.carLinkHealthy(true, true, "voice_channel_open", true));
        expect("open car link with dead input is not healthy", false, EngineRouteRule.carLinkHealthy(true, true, "voice_channel_open", false));
        expect("closed voice channel is not healthy", false, EngineRouteRule.carLinkHealthy(true, true, "voice_channel_closed", true));
        expect("lost hands-free is not healthy", false, EngineRouteRule.carLinkHealthy(true, true, "hands_free_disconnected", true));
        expect("mode not held is not healthy", false, EngineRouteRule.carLinkHealthy(true, false, "voice_channel_open", true));
        expect("another device is not healthy", false, EngineRouteRule.carLinkHealthy(false, true, "not_the_car", true));
        expect("whisper without a communication route plays on the phone speaker", true, EngineRouteRule.voiceOnPhoneSpeaker(true, false));
        expect("whisper while a communication route is held uses that route", false, EngineRouteRule.voiceOnPhoneSpeaker(true, true));
        expect("system engine keeps its own playback", false, EngineRouteRule.voiceOnPhoneSpeaker(false, false));
        expect("system engine on the car route keeps the car", false, EngineRouteRule.voiceOnPhoneSpeaker(false, true));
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
