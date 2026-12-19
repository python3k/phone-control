package local.pcphone;

public final class StallDetectorCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        expect("not listening is never a stall", false, StallDetector.captureStalled(false, 100000, 0));
        expect("fresh frame is no stall", false, StallDetector.captureStalled(true, 10000, 9000));
        expect("exactly at the limit is no stall", false, StallDetector.captureStalled(true, 14000, 10000));
        expect("past the limit is a stall", true, StallDetector.captureStalled(true, 14001, 10000));
        expect("no transcription running is not stuck", false, StallDetector.transcribeStuck(500000, 0));
        expect("recent transcription is not stuck", false, StallDetector.transcribeStuck(100000, 90000));
        expect("exactly at the limit is not stuck", false, StallDetector.transcribeStuck(130000, 10000));
        expect("past the limit is stuck", true, StallDetector.transcribeStuck(130001, 10000));
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void expect(String name, boolean expected, boolean actual) {
        checks++;
        if (expected != actual) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
