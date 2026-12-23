package local.pcphone;

final class RemoteStatus {

    static final String PAUSED = "Paused";
    static final String MIC_OFF = "Mic off";
    static final String NO_SESSION = "No Claude session";
    static final String SPEAKING = "Speaking";
    static final String LISTENING = "Listening";
    static final String THINKING = "Thinking";
    static final String READY = "Tap Talk to speak";

    private RemoteStatus() {
    }

    static String of(boolean paused, MicMode mode, boolean claudeConnected, boolean speaking, boolean userSpeaking, boolean waitingForAnswer, boolean listening) {
        if (paused) {
            return PAUSED;
        }
        if (mode == MicMode.OFF) {
            return MIC_OFF;
        }
        if (!claudeConnected) {
            return NO_SESSION;
        }
        if (speaking) {
            return SPEAKING;
        }
        if (userSpeaking) {
            return LISTENING;
        }
        if (waitingForAnswer) {
            return THINKING;
        }
        if (listening) {
            return LISTENING;
        }
        return mode == MicMode.TALK ? READY : LISTENING;
    }
}
