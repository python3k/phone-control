package local.pcphone;

public final class EngineRouteRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("system engine with audio auto may use the car", true, EngineRouteRule.mayUseCar(true, false));
        expect("whisper engine with audio auto stays on the phone", false, EngineRouteRule.mayUseCar(true, true));
        expect("system engine with audio phone stays on the phone", false, EngineRouteRule.mayUseCar(false, false));
        expect("whisper engine with audio phone stays on the phone", false, EngineRouteRule.mayUseCar(false, true));
        expect("system engine with audio auto names no blocker", EngineRouteRule.CAR_ALLOWED, EngineRouteRule.carBlockedBy(true, false));
        expect("whisper engine with audio auto names the engine", EngineRouteRule.BLOCKED_BY_WHISPER_ENGINE, EngineRouteRule.carBlockedBy(true, true));
        expect("audio phone names the audio setting", EngineRouteRule.BLOCKED_BY_AUDIO_SETTING, EngineRouteRule.carBlockedBy(false, false));
        expect("audio phone wins over the engine as the reason", EngineRouteRule.BLOCKED_BY_AUDIO_SETTING, EngineRouteRule.carBlockedBy(false, true));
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
