package local.pcphone;

import java.util.Arrays;

public final class LanguageSelectionCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("ticking a language turns auto off", "nl", LanguageSelection.toggle("auto", "nl"));
        expect("ticking a second language adds it", "en,nl", LanguageSelection.toggle("en", "nl"));
        expect("unticking one keeps the rest", "nl", LanguageSelection.toggle("en,nl", "en"));
        expect("unticking the last one turns auto back on", "auto", LanguageSelection.toggle("nl", "nl"));
        expect("nothing ticked under auto", 0, LanguageSelection.ticked("auto").size());
        expect("ticked ones come first", Arrays.asList("ja", "en"), LanguageSelection.shown("ja,en", false).subList(0, 2));
        expect("a ticked language is not listed twice", 1, count(LanguageSelection.shown("en", false), "en"));
        expect("short list without more", LanguageSelection.SHORT_LIST.size(), LanguageSelection.shown("auto", false).size());
        expect("more shows every whisper language", LanguageSelection.WHISPER_CODES.size(), LanguageSelection.shown("en,nl", true).size());
        expect("every code passes the allow-list rule", true, allCodesValid());
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static boolean allCodesValid() {
        for (String code : LanguageSelection.WHISPER_CODES) {
            if (!code.equals(LanguageAllowList.normalize(code))) {
                return false;
            }
        }
        return true;
    }

    private static int count(java.util.List<String> list, String code) {
        int found = 0;
        for (String item : list) {
            if (item.equals(code)) {
                found++;
            }
        }
        return found;
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
