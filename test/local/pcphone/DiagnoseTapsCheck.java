package local.pcphone;

public final class DiagnoseTapsCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        long window = DiagnoseTaps.FIX_WINDOW_MS;
        DiagnoseTaps taps = new DiagnoseTaps();
        expect("nothing armed before a tap", false, taps.fixArmed(0));
        expect("first tap diagnoses", DiagnoseTaps.DIAGNOSE, taps.tap(1000));
        expect("armed right after the first tap", true, taps.fixArmed(1000));
        expect("armed at the end of the window", true, taps.fixArmed(1000 + window));
        expect("second tap in the window fixes", DiagnoseTaps.DIAGNOSE_AND_FIX, taps.tap(1000 + window));
        expect("not armed after the fix", false, taps.fixArmed(1000 + window));
        expect("third tap diagnoses again", DiagnoseTaps.DIAGNOSE, taps.tap(2000 + window));
        DiagnoseTaps late = new DiagnoseTaps();
        late.tap(0);
        expect("not armed past the window", false, late.fixArmed(window + 1));
        expect("second tap past the window diagnoses", DiagnoseTaps.DIAGNOSE, late.tap(window + 1));
        expect("a late tap starts a new window", true, late.fixArmed(2 * window + 1));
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
