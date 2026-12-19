package local.pcphone;

public final class TranscriptionLightCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        TranscriptionLight light = new TranscriptionLight();
        expect("grey before anything is dispatched", false, light.busy());
        light.dispatched();
        expect("brown after a dispatch", true, light.busy());
        light.dispatched();
        light.finished();
        expect("still brown while a second phrase is in flight", true, light.busy());
        light.finished();
        expect("grey when every dispatch has finished", false, light.busy());
        light.finished();
        expect("a finish without a dispatch keeps it grey", false, light.busy());
        light.dispatched();
        expect("a dispatch after an unmatched finish turns it brown", true, light.busy());
        light.reset();
        expect("grey after a reset", false, light.busy());
        expect("nothing in flight after a reset", 0, light.inFlight());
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
