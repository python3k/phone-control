package local.pcphone;

enum MicMode {
    OFF("off"),
    TALK("talk"),
    OPEN("open");

    final String word;

    MicMode(String word) {
        this.word = word;
    }

    static MicMode of(boolean userMuted, boolean talkMode) {
        if (userMuted) {
            return OFF;
        }
        return talkMode ? TALK : OPEN;
    }

    static MicMode named(String word) {
        for (MicMode mode : values()) {
            if (mode.word.equals(word)) {
                return mode;
            }
        }
        return null;
    }

    MicMode next() {
        MicMode[] modes = values();
        return modes[(ordinal() + 1) % modes.length];
    }
}
