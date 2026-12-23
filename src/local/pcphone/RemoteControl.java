package local.pcphone;

final class RemoteControl {

    private RemoteControl() {
    }

    static boolean appRunning() {
        return VoiceService.current != null;
    }

    static String status() {
        return RemoteStatus.of(VoiceService.pausedNow, VoiceService.micModeNow, VoiceService.claudeConnectedNow, VoiceService.speakingNow,
            VoiceService.userSpeakingNow, VoiceService.waitingForAnswerNow, VoiceService.listeningNow);
    }

    static String lastPhrase() {
        return VoiceService.lastPhraseNow;
    }

    static MicMode micMode() {
        return VoiceService.micModeNow;
    }

    static boolean talkWindowOpen() {
        return VoiceService.talkWindowOpenNow;
    }

    static VoiceChoice voiceChoice() {
        return VoiceService.voiceChoiceNow;
    }

    static boolean paused() {
        return VoiceService.pausedNow;
    }

    static boolean cameraOn() {
        return CameraService.modeOn();
    }

    static boolean visionOn() {
        CameraFrames frames = CameraFrames.current;
        return frames != null && frames.intervalOn();
    }

    static int visionSeconds() {
        CameraFrames frames = CameraFrames.current;
        return frames == null ? CameraFrames.DEFAULT_INTERVAL_S : frames.intervalSeconds();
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

    static boolean toggleCamera() {
        KeyService accessibility = KeyService.current;
        if (accessibility == null) {
            return false;
        }
        accessibility.toggleCameraEyeFromCar();
        return true;
    }

    static boolean stopSpeaking() {
        return VoiceService.fromCar("stop");
    }

    static boolean repeatLastAnswer() {
        return VoiceService.fromCar("repeat");
    }

    static boolean toggleStandby() {
        return VoiceService.fromCar(paused() ? "resume" : "pause");
    }
}
