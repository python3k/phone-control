package local.pcphone;

final class EngineRouteRule {

    static final String CAR_ALLOWED = "none";
    static final String BLOCKED_BY_AUDIO_SETTING = "audio_phone";

    private EngineRouteRule() {
    }

    static boolean mayUseCar(boolean audioRouteAuto) {
        return audioRouteAuto;
    }

    static boolean voiceOnPhoneSpeaker(boolean whisperEngine, boolean communicationRouteTaken) {
        return whisperEngine && !communicationRouteTaken;
    }

    static String carBlockedBy(boolean audioRouteAuto) {
        return audioRouteAuto ? CAR_ALLOWED : BLOCKED_BY_AUDIO_SETTING;
    }

    static boolean carLinkHealthy(boolean deviceIsCar, boolean modeHeld, String link, boolean inputLive) {
        return deviceIsCar && modeHeld && inputLive
            && !link.equals("voice_channel_closed") && !link.equals("hands_free_disconnected");
    }
}
