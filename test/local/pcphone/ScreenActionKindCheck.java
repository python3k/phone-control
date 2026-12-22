package local.pcphone;

public final class ScreenActionKindCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        for (String looking : new String[] {"read", "shot", "current", "  read  ", "shot /tmp/x.png"}) {
            expect(looking, ScreenActionKind.LOOKING, ScreenActionKind.of(looking));
        }
        for (String acting : new String[] {"tap 10 20", "swipe 1 2 3 4", "type hello", "click OK", "open Maps", "back", "home",
                "recents", "notifications"}) {
            expect(acting, ScreenActionKind.ACTING, ScreenActionKind.of(acting));
        }
        expect("apps", ScreenActionKind.NEITHER, ScreenActionKind.of("apps"));
        expect("empty", ScreenActionKind.NEITHER, ScreenActionKind.of("   "));
        expect("a word that starts like read", ScreenActionKind.ACTING, ScreenActionKind.of("reader"));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (!wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
