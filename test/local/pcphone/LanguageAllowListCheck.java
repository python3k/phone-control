package local.pcphone;

public final class LanguageAllowListCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        expect("empty means auto", "auto", LanguageAllowList.normalize(""));
        expect("null means auto", "auto", LanguageAllowList.normalize(null));
        expect("auto stays auto", "auto", LanguageAllowList.normalize(" AUTO "));
        expect("list is lower case and trimmed", "en,nl,fr", LanguageAllowList.normalize(" EN, nl ,fr"));
        expect("spaces separate too", "en,nl", LanguageAllowList.normalize("en nl"));
        expect("duplicates dropped, order kept", "nl,en", LanguageAllowList.normalize("nl,en,nl"));
        expect("a word is refused", null, LanguageAllowList.normalize("english"));
        expect("a digit is refused", null, LanguageAllowList.normalize("en,n1"));
        expect("auto goes to the engine as empty", "", LanguageAllowList.forEngine("auto"));
        expect("a list goes to the engine as is", "en,nl", LanguageAllowList.forEngine("en,nl"));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, String wanted, String actual) {
        checks++;
        boolean same = wanted == null ? actual == null : wanted.equals(actual);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
