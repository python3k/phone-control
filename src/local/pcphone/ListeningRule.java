package local.pcphone;

final class ListeningRule {

    private ListeningRule() {
    }

    // No AI needs to be attached: what is said without one is transcribed on the phone and queued.
    static boolean wantsToListen(boolean userMuted, boolean paused, boolean callActive) {
        return !userMuted && !paused && !callActive;
    }
}
