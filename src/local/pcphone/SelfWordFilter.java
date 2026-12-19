package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Removes the AI's own words from what the microphone heard, for every speech engine. Echo is a piece of the AI's
// sentence in the same order, so only runs of at least two words that occur in that order in the spoken sentence
// count as echo (a single shared word such as "navigation" never cuts the user's sentence). What is left counts as
// the user only as a run of at least two words, or a single command word, so scattered misheard echo words
// ("Ghent" heard as "gentle") are not taken for the user. A phrase with no echo in it is passed on whole.
final class SelfWordFilter {

    static final int MIN_ECHO_RUN = 2;
    static final int MIN_USER_RUN = 2;
    static final Set<String> COMMAND_WORDS = new HashSet<>(Arrays.asList("stop", "wait", "skip", "cancel", "enough", "quiet", "pause"));

    private List<String> spoken = Collections.emptyList();

    void setSpoken(List<String> words) {
        spoken = new ArrayList<>(words);
    }

    private static final List<String> NUMBER_WORDS = Arrays.asList("zero", "one", "two", "three", "four", "five", "six",
        "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen",
        "eighteen", "nineteen", "twenty");

    static List<String> wordsOf(String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.toLowerCase(Locale.US).split("[^a-z0-9']+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (word.matches("[0-9]+") && Integer.parseInt(word) < NUMBER_WORDS.size()) {
                word = NUMBER_WORDS.get(Integer.parseInt(word));
            }
            words.add(word);
        }
        return words;
    }

    boolean isUser(List<String> heard) {
        return !userWords(heard).isEmpty();
    }

    List<String> userWords(List<String> heard) {
        int count = heard.size();
        boolean[] echo = new boolean[count];
        boolean anyEcho = false;
        int index = 0;
        while (index < count) {
            int run = longestSpokenRunAt(heard, index);
            if (run >= MIN_ECHO_RUN) {
                for (int offset = 0; offset < run; offset++) {
                    echo[index + offset] = true;
                }
                anyEcho = true;
                index += run;
            } else {
                index++;
            }
        }
        if (!anyEcho) {
            return new ArrayList<>(heard);
        }
        List<String> user = new ArrayList<>();
        List<String> run = new ArrayList<>();
        for (int position = 0; position <= count; position++) {
            if (position < count && !echo[position]) {
                run.add(heard.get(position));
                continue;
            }
            boolean command = run.size() == 1 && COMMAND_WORDS.contains(run.get(0));
            if (run.size() >= MIN_USER_RUN || command) {
                user.addAll(run);
            }
            run.clear();
        }
        return user;
    }

    private int longestSpokenRunAt(List<String> heard, int start) {
        int best = 0;
        for (int from = 0; from < spoken.size(); from++) {
            int length = 0;
            while (start + length < heard.size() && from + length < spoken.size()
                && heard.get(start + length).equals(spoken.get(from + length))) {
                length++;
            }
            best = Math.max(best, length);
        }
        return best;
    }
}
