package local.pcphone;

final class EngineRouteRule {

    static final String CAR_ALLOWED = "none";
    static final String BLOCKED_BY_AUDIO_SETTING = "audio_phone";
    static final String BLOCKED_BY_WHISPER_ENGINE = "engine_whisper";

    private EngineRouteRule() {
    }

    static boolean mayUseCar(boolean audioRouteAuto, boolean whisperEngine) {
        return audioRouteAuto && !whisperEngine;
    }

    static boolean voiceOnPhoneSpeaker(boolean whisperEngine, boolean communicationRouteTaken) {
        return whisperEngine && !communicationRouteTaken;
    }

    static String carBlockedBy(boolean audioRouteAuto, boolean whisperEngine) {
        if (!audioRouteAuto) {
            return BLOCKED_BY_AUDIO_SETTING;
        }
        if (whisperEngine) {
            return BLOCKED_BY_WHISPER_ENGINE;
        }
        return CAR_ALLOWED;
    }
}
