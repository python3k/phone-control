package local.pcphone;

import java.util.List;

public final class SpeechSentencesCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("one sentence stays whole", "[Hello there.]", parts("Hello there.", 0));
        expect("two sentences split after the stop", "[Yes, I hear you.|Go ahead.]", parts("Yes, I hear you. Go ahead.", 0));
        expect("question and exclamation end a sentence", "[Ready?|Go!|Now]", parts("Ready? Go! Now", 0));
        expect("a dot inside a number does not split", "[It is 3.5 metres.]", parts("It is 3.5 metres.", 0));
        expect("a line break ends a sentence", "[First line|Second line]", parts("First line\nSecond line", 0));
        expect("starting mid text skips what came before", "[Go ahead.]", parts("Yes, I hear you. Go ahead.", 16));
        expect("empty text gives nothing", "[]", parts("", 0));
        expect("only spaces give nothing", "[]", parts("   ", 0));
        expect("offsets point into the original text", "17", String.valueOf(SpeechSentences.split("Yes, I hear you. Go ahead.", 0).get(1)[0]));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static String parts(String text, int from) {
        List<int[]> sentences = SpeechSentences.split(text, from);
        StringBuilder joined = new StringBuilder("[");
        for (int[] sentence : sentences) {
            if (joined.length() > 1) {
                joined.append('|');
            }
            joined.append(text, sentence[0], sentence[1]);
        }
        return joined.append(']').toString();
    }

    private static void expect(String name, String expected, String actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
