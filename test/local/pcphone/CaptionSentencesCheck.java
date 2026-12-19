package local.pcphone;

import java.util.List;

public final class CaptionSentencesCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("one phrase with two sentences splits", List.of("Hello there.", "How are you?"), CaptionSentences.split("Hello there. How are you?"));
        expect("a phrase without an end mark stays one sentence", List.of("so we go"), CaptionSentences.split(" so we go "));
        expect("an empty phrase gives nothing", List.of(), CaptionSentences.split("   "));
        CaptionSentences captions = new CaptionSentences();
        captions.add("One. Two.");
        captions.add("Three. Four.");
        captions.add("Five.");
        expect("only the newest four stay, oldest first", List.of("Two.", "Three.", "Four.", "Five."), captions.shown());
        captions.clear();
        expect("clear empties the pane", List.of(), captions.shown());
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, List<String> expected, List<String> actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
