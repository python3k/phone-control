package local.pcphone;

public final class HandsLightCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        HandsLight hands = new HandsLight();
        expect("dark at first", false, hands.lit(0));
        expect("nothing to recheck when dark", 0L, hands.recheckInMs(0));
        hands.started(1000);
        expect("lit while a command runs", true, hands.lit(1000));
        expect("still lit after 10 s of running", true, hands.lit(11000));
        hands.finished(11000);
        expect("lit during the hold", true, hands.lit(12999));
        expect("dark after the hold", false, hands.lit(13000));
        expect("recheck at the end of the hold", 2000L, hands.recheckInMs(11000));
        hands.started(20000);
        hands.finished(20050);
        expect("a quick tap stays visible", true, hands.lit(21500));
        expect("dark 2 s after the tap", false, hands.lit(22050));
        hands.started(30000);
        hands.started(30100);
        hands.finished(30200);
        expect("lit while the second still runs", true, hands.lit(40000));
        hands.finished(40000);
        expect("dark 2 s after both finished", false, hands.lit(42000));
        HandsLight stuck = new HandsLight();
        stuck.started(0);
        expect("lit while a lost command is fresh", true, stuck.lit(19999));
        expect("dark once a lost command is stale", false, stuck.lit(20000));
        expect("recheck when it would go stale", 20000L, stuck.recheckInMs(0));
        stuck.started(30000);
        stuck.finished(30010);
        expect("still dark after the hold, despite the lost one", false, stuck.lit(32010));
        HandsLight extra = new HandsLight();
        extra.finished(0);
        expect("a stray finish only holds briefly", false, extra.lit(2000));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAIL " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
