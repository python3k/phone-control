package local.pcphone;

enum RemoteActivity {
    IDLE("Idle"),
    LISTENING("Listening"),
    SEEING("Seeing"),
    TRANSCRIBING("Transcribing"),
    THINKING("Thinking"),
    ACTING("Acting on the phone"),
    SPEAKING("Speaking"),
    DIAGNOSING("Diagnosing"),
    MIC_OFF("Mic off");

    final String label;

    RemoteActivity(String label) {
        this.label = label;
    }

    static RemoteActivity of(Facts facts) {
        if (facts.speaking) {
            return SPEAKING;
        }
        if (facts.acting) {
            return ACTING;
        }
        if (facts.takingPicture) {
            return SEEING;
        }
        if (facts.transcribing) {
            return TRANSCRIBING;
        }
        if (facts.userSpeaking) {
            return LISTENING;
        }
        if (facts.diagnosing) {
            return DIAGNOSING;
        }
        if (facts.waitingForAnswer) {
            return THINKING;
        }
        if (facts.paused || facts.micMode == MicMode.OFF) {
            return MIC_OFF;
        }
        return facts.listening ? LISTENING : IDLE;
    }

    static final class Facts {
        boolean paused;
        MicMode micMode = MicMode.OFF;
        boolean speaking;
        boolean acting;
        boolean takingPicture;
        boolean transcribing;
        boolean userSpeaking;
        boolean diagnosing;
        boolean waitingForAnswer;
        boolean listening;
    }
}
