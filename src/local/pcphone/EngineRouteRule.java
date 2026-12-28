package local.pcphone;

final class EngineRouteRule {

    static final String CAR_ALLOWED = "none";
    static final String BLOCKED_BY_AUDIO_SETTING = "audio_phone";
    static final String BLOCKED_BY_SILENT_CAR_MICROPHONE = "car_microphone_silent";

    private EngineRouteRule() {
    }

    static boolean mayUseCar(boolean audioRouteAuto) {
        return audioRouteAuto;
    }

    static boolean voiceOnPhoneSpeaker(boolean communicationRouteTaken) {
        return !communicationRouteTaken;
    }

    static String carBlockedBy(boolean audioRouteAuto) {
        return audioRouteAuto ? CAR_ALLOWED : BLOCKED_BY_AUDIO_SETTING;
    }

    static boolean carLinkHealthy(boolean deviceIsCar, boolean modeHeld, String link) {
        return deviceIsCar && modeHeld
            && !link.equals("voice_channel_closed") && !link.equals("hands_free_disconnected");
    }

    // A link that looks fine but gives only zeros while the app listens is not healthy either.
    static boolean carInputHealthy(boolean linkHealthy, boolean inputLive, boolean listening) {
        return linkHealthy && (inputLive || !listening);
    }
}
