package local.pcphone;

final class CallRule {

    static final int MODE_IN_CALL = 2;
    static final int MODE_IN_COMMUNICATION = 3;
    private static final int SOURCE_VOICE_UPLINK = 2;
    private static final int SOURCE_VOICE_DOWNLINK = 3;
    private static final int SOURCE_VOICE_CALL = 4;
    private static final int SOURCE_VOICE_COMMUNICATION = 7;

    private CallRule() {
    }

    static boolean callActive(int audioMode, boolean modeSetByApp, boolean otherCallRecording) {
        if (audioMode == MODE_IN_CALL) {
            return true;
        }
        if (audioMode == MODE_IN_COMMUNICATION && !modeSetByApp) {
            return true;
        }
        return otherCallRecording;
    }

    static boolean isCallSource(int audioSource) {
        return audioSource == SOURCE_VOICE_UPLINK
            || audioSource == SOURCE_VOICE_DOWNLINK
            || audioSource == SOURCE_VOICE_CALL
            || audioSource == SOURCE_VOICE_COMMUNICATION;
    }
}
