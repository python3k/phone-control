package local.pcphone;

final class ListeningRule {

    private ListeningRule() {
    }

    static boolean wantsToListen(boolean userMuted, boolean paused, boolean connectedOnly, boolean claudeAttached, boolean callActive, boolean captionsOn) {
        boolean claudeAllows = !connectedOnly || claudeAttached || captionsOn;
        return !userMuted && !paused && claudeAllows && !callActive;
    }
}
