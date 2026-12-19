package local.pcphone;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SelfWordFilterCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        SelfWordFilter filter = new SelfWordFilter();
        filter.setSpoken(SelfWordFilter.wordsOf("Test two, barge-in is on. Please stay quiet for the first ten seconds. The weather today in Ghent was grey and mild, with a little wind from the west."));
        expect("the AI's own sentence is all echo", Collections.emptyList(),
            user(filter, "Test 2. Bargain is on. Please stay quiet for the first 10 seconds. The weather today in Gent was grey and mild with a little wind from the west."));
        expect("misheard single words inside the echo do not count as the user", Collections.emptyList(),
            user(filter, "the weather today in gentle with a little wind from the west"));
        expect("the user's words after the echo are kept", words("hold that thought"),
            user(filter, "with a little wind from the west hold that thought"));
        expect("limit: user words that repeat two of the AI's words in order are taken for echo", Collections.emptyList(),
            user(filter, "with a little wind from the west hold on please"));
        expect("a single command word after the echo is kept", words("stop"),
            user(filter, "the weather today in Ghent stop"));
        expect("a sentence with no echo in it is passed on whole", words("can you stop talking now"),
            user(filter, "Can you stop talking now?"));
        expect("a one-word answer with no echo is passed on", words("yes"), user(filter, "Yes."));
        expect("a fragment of the AI's opening words is echo", Collections.emptyList(), user(filter, "Test two, bargain is on."));

        SelfWordFilter car = new SelfWordFilter();
        car.setSpoken(SelfWordFilter.wordsOf("Navigation to Decathlon Gent is running now: six minutes, three kilometres."));
        expect("one shared word never cuts the user (car log 15:17)", words("destination and start navigation"),
            user(car, "destination and start navigation"));
        expect("limit: a two-word piece of the AI's sentence at the end is dropped, the question stays (car log 15:14)", words("can you navigate"),
            user(car, "can you navigate to Decathlon"));

        SelfWordFilter silent = new SelfWordFilter();
        expect("nothing spoken yet: everything is the user", words("what is the time"), user(silent, "What is the time?"));
        expect("isUser agrees", true, filter.isUser(SelfWordFilter.wordsOf("with a little wind hold that thought")));
        expect("isUser on pure echo", false, filter.isUser(SelfWordFilter.wordsOf("please stay quiet for the first ten seconds")));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static List<String> user(SelfWordFilter filter, String heard) {
        return filter.userWords(SelfWordFilter.wordsOf(heard));
    }

    private static List<String> words(String text) {
        return Arrays.asList(text.split(" "));
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
