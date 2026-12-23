package local.pcphone;

enum VoiceChoice {
    CAR("car", "Car"),
    PHONE("phone", "Phone loudspeaker"),
    TEXT("text", "Text only");

    final String word;
    final String label;

    VoiceChoice(String word, String label) {
        this.word = word;
        this.label = label;
    }

    static VoiceChoice of(boolean audioRouteAuto, boolean soundOn) {
        if (!soundOn) {
            return TEXT;
        }
        return audioRouteAuto ? CAR : PHONE;
    }

    static VoiceChoice named(String word) {
        for (VoiceChoice choice : values()) {
            if (choice.word.equals(word)) {
                return choice;
            }
        }
        return null;
    }

    VoiceChoice next() {
        VoiceChoice[] choices = values();
        return choices[(ordinal() + 1) % choices.length];
    }
}
