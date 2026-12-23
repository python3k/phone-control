package local.pcphone;

final class RemoteControl {

    private RemoteControl() {
    }

    static boolean appRunning() {
        return VoiceService.current != null;
    }

    static RemoteActivity activity() {
        RemoteActivity.Facts facts = new RemoteActivity.Facts();
        facts.paused = VoiceService.pausedNow;
        facts.micMode = VoiceService.micModeNow;
        facts.speaking = VoiceService.speakingNow;
        facts.acting = KeyService.actingNow;
        facts.takingPicture = CameraFrames.takingPictureNow;
        facts.transcribing = VoiceService.transcribingNow;
        facts.userSpeaking = VoiceService.userSpeakingNow;
        facts.diagnosing = VoiceService.diagnosingNow;
        facts.waitingForAnswer = VoiceService.waitingForAnswerNow;
        facts.listening = VoiceService.listeningNow;
        return RemoteActivity.of(facts);
    }

    static String lastPhrase() {
        return VoiceService.lastPhraseNow;
    }

    static boolean diagnoseFixArmed() {
        return VoiceService.diagnoseFixArmedNow;
    }

    static MicMode micMode() {
        return VoiceService.micModeNow;
    }

    static VoiceChoice voiceChoice() {
        return VoiceService.voiceChoiceNow;
    }

    static boolean visionOn() {
        CameraFrames frames = CameraFrames.current;
        return frames != null && frames.intervalOn();
    }

    static int visionSeconds() {
        CameraFrames frames = CameraFrames.current;
        return frames == null ? CameraFrames.DEFAULT_INTERVAL_S : frames.intervalSeconds();
    }

    static int lastPictureId() {
        return CameraFrames.lastPictureId;
    }

    static CapturedPhoto lastPicture() {
        return CameraFrames.lastPicture;
    }

    static boolean lastPictureIsSnapshot() {
        return CameraFrames.lastPictureIsSnapshot;
    }

    static boolean diagnose() {
        return VoiceService.fromCar("diagnose-tap");
    }

    static boolean cycleMicMode() {
        return VoiceService.fromCar("config mic-mode " + micMode().next().word);
    }

    static boolean talk() {
        return VoiceService.fromCar("talk");
    }

    static boolean cycleVoiceChoice() {
        return VoiceService.fromCar("config voice-output " + voiceChoice().next().word);
    }

    static boolean snapshotAndAsk() {
        return VoiceService.fromCar("ask-snapshot");
    }

    static boolean cycleVision() {
        int seconds = VisionCycle.next(visionOn(), visionSeconds());
        return VoiceService.fromCar(seconds == VisionCycle.OFF ? "vision off" : "vision " + seconds);
    }

    static boolean stopSpeaking() {
        return VoiceService.fromCar("stop");
    }

    static boolean repeatLastAnswer() {
        return VoiceService.fromCar("repeat");
    }
}
