package local.pcphone;

final class TalkWindow {

    // provisional: how long an opened talk window waits for speech, until the user settles it in the car
    static final long NO_SPEECH_CLOSE_MS = 8000;

    private boolean open;
    private boolean userSpeaking;
    private long idleSinceMs;

    void open(long nowMs) {
        open = true;
        userSpeaking = false;
        idleSinceMs = nowMs;
    }

    void close() {
        open = false;
        userSpeaking = false;
    }

    boolean isOpen() {
        return open;
    }

    void speechStarted() {
        userSpeaking = true;
    }

    void speechEnded(long nowMs) {
        userSpeaking = false;
        idleSinceMs = nowMs;
    }

    boolean mayListen(MicMode mode) {
        return mode == MicMode.OPEN || (mode == MicMode.TALK && open);
    }

    boolean idleTooLong(long nowMs, boolean phraseUnderway) {
        return open && !userSpeaking && !phraseUnderway && nowMs - idleSinceMs >= NO_SPEECH_CLOSE_MS;
    }

    long closeCheckAtMs() {
        return idleSinceMs + NO_SPEECH_CLOSE_MS;
    }
}
