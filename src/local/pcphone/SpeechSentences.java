package local.pcphone;

import java.util.ArrayList;
import java.util.List;

final class SpeechSentences {

    private SpeechSentences() {
    }

    static List<int[]> split(String text, int from) {
        List<int[]> sentences = new ArrayList<>();
        int start = skipSpaces(text, from);
        int index = start;
        while (index < text.length()) {
            char letter = text.charAt(index);
            if (letter == '\n') {
                addIfWords(sentences, text, start, index);
                start = skipSpaces(text, index + 1);
                index = start;
                continue;
            }
            boolean ends = letter == '.' || letter == '!' || letter == '?';
            boolean atBoundary = index + 1 >= text.length() || Character.isWhitespace(text.charAt(index + 1));
            if (ends && atBoundary) {
                addIfWords(sentences, text, start, index + 1);
                start = skipSpaces(text, index + 1);
                index = start;
                continue;
            }
            index++;
        }
        addIfWords(sentences, text, start, text.length());
        return sentences;
    }

    private static int skipSpaces(String text, int index) {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private static void addIfWords(List<int[]> sentences, String text, int start, int end) {
        if (text.substring(start, end).trim().isEmpty()) {
            return;
        }
        sentences.add(new int[] {start, end});
    }
}
