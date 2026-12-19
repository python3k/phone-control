package local.pcphone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

final class CaptionSentences {

    static final int SHOWN = 4;

    private final Deque<String> newest = new ArrayDeque<>();

    void add(String phrase) {
        for (String sentence : split(phrase)) {
            newest.addLast(sentence);
            if (newest.size() > SHOWN) {
                newest.removeFirst();
            }
        }
    }

    List<String> shown() {
        return new ArrayList<>(newest);
    }

    void clear() {
        newest.clear();
    }

    static List<String> split(String phrase) {
        List<String> sentences = new ArrayList<>();
        for (String part : phrase.trim().split("(?<=[.!?…])\\s+")) {
            String sentence = part.trim();
            if (!sentence.isEmpty()) {
                sentences.add(sentence);
            }
        }
        return sentences;
    }
}
