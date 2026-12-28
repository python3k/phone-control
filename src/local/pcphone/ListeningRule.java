package local.pcphone;

final class ListeningRule {

    private ListeningRule() {
    }

    // No AI needs to be attached: what is said without one is transcribed on the phone and queued.
    static boolean wantsToListen(boolean userMuted, boolean paused, boolean callActive) {
        return !userMuted && !paused && !callActive;
    }

    // Push-to-talk with the mic button (unmute, speak, mute at once): the user's own mute keeps what was said, the open
    // sentence still goes to Whisper and its text is still sent. A mute for another reason (another conversation, the
    // conversation deleted) or a pause drops it, as before.
    static boolean keepsSpeechOnMute(boolean byUser, boolean paused) {
        return byUser && !paused;
    }
}
