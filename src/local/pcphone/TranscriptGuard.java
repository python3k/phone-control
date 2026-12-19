package local.pcphone;

import java.util.Locale;

final class TranscriptGuard {

    static final int MIN_SPEECH_MS = 400; // shortest speech worth transcribing: car log 19 Dec, 11 of 14 fragments under 400 ms came back empty or as a marker, and each costs about 4.5 s of Whisper
    static final int MAX_REPEATED_TOKENS = 4;

    private TranscriptGuard() {
    }

    static boolean hasEnoughSpeech(int speechMs) {
        return speechMs >= MIN_SPEECH_MS;
    }

    static String rejectionReason(String rawText) {
        String text = rawText.trim();
        if (text.isEmpty()) {
            return "empty";
        }
        if (isBracketedMarker(text)) {
            return "non_speech_marker";
        }
        if (!hasLetterOrDigit(text)) {
            return "no_words";
        }
        if (repeatsOneToken(text)) {
            return "repeated_token";
        }
        return null;
    }

    private static boolean isBracketedMarker(String text) {
        boolean square = text.startsWith("[") && text.endsWith("]");
        boolean round = text.startsWith("(") && text.endsWith(")");
        return square || round;
    }

    private static boolean hasLetterOrDigit(String text) {
        for (int index = 0; index < text.length(); index++) {
            if (Character.isLetterOrDigit(text.charAt(index))) {
                return true;
            }
        }
        return false;
    }

    private static boolean repeatsOneToken(String text) {
        String[] tokens = text.toLowerCase(Locale.ROOT).split("\\s+");
        int run = 1;
        for (int index = 1; index < tokens.length; index++) {
            String previous = stripPunctuation(tokens[index - 1]);
            String current = stripPunctuation(tokens[index]);
            run = previous.equals(current) && !current.isEmpty() ? run + 1 : 1;
            if (run >= MAX_REPEATED_TOKENS) {
                return true;
            }
        }
        return false;
    }

    private static String stripPunctuation(String token) {
        return token.replaceAll("[^\\p{L}\\p{N}']", "");
    }
}
