package local.pcphone;

public final class OutsideTapRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("a tap outside the expanded panel collapses it", true, OutsideTapRule.collapsesPanel(true, true));
        expect("a tap outside the collapsed bubble changes nothing", false, OutsideTapRule.collapsesPanel(true, false));
        expect("a touch on the expanded panel does not collapse it", false, OutsideTapRule.collapsesPanel(false, true));
        expect("a touch on the collapsed bubble does not collapse it", false, OutsideTapRule.collapsesPanel(false, false));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
