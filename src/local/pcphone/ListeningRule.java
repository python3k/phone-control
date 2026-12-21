package local.pcphone;

final class ListeningRule {

    private ListeningRule() {
    }

    static boolean wantsToListen(boolean userMuted, boolean paused, boolean claudeAttached, boolean callActive, boolean captionsOn) {
        boolean claudeAllows = claudeAttached || captionsOn;
        return !userMuted && !paused && claudeAllows && !callActive;
    }
}
