package local.pcphone;

import java.util.Arrays;
import java.util.Collections;

public final class TypedHistoryCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        TypedHistory history = new TypedHistory(Arrays.asList("first", "second", "third"));
        expect("not browsing at the start", false, history.browsing());
        expect("down at the start does nothing", null, history.newer());
        expect("up gives the newest", "third", history.older("my draft"));
        expect("browsing after up", true, history.browsing());
        expect("up again gives the one before", "second", history.older("third"));
        expect("up to the oldest", "first", history.older("second"));
        expect("up past the oldest does nothing", null, history.older("first"));
        expect("down gives the next", "second", history.newer());
        expect("down again", "third", history.newer());
        expect("down past the newest brings the draft back", "my draft", history.newer());
        expect("not browsing after the draft", false, history.browsing());
        expect("down after the draft does nothing", null, history.newer());
        expect("up again keeps a new draft", "third", history.older("other draft"));
        expect("that draft comes back", "other draft", history.newer());
        TypedHistory repeated = new TypedHistory(Arrays.asList("yes", "yes", "no", "yes"));
        expect("a repeat in a row is kept once", "yes", repeated.older(""));
        expect("then the message before it", "no", repeated.older("yes"));
        expect("the earlier yes once", "yes", repeated.older("no"));
        expect("nothing older", null, repeated.older("yes"));
        TypedHistory empty = new TypedHistory(Collections.emptyList());
        expect("no history: up does nothing", null, empty.older("draft"));
        expect("no history: not browsing", false, empty.browsing());
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAIL " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
