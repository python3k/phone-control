package local.pcphone;

public final class AlertLimiterCheck {

    private static final long MINUTE = 60 * 1000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        AlertLimiter limiter = new AlertLimiter();
        expect("a first alert is shown", AlertLimiter.Kind.POST, limiter.decide("tab1", "login", "a", false, false, 0).kind);
        expect("the same content while still shown changes nothing", AlertLimiter.Kind.UNCHANGED,
            limiter.decide("tab1", "login", "a", false, true, 1000).kind);
        expect("the same content after the user swiped it rings again", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "login", "a", false, false, 2000).kind);
        expect("new content in the same place replaces it", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "login", "b", false, true, 3000).kind);
        expect("fourth", AlertLimiter.Kind.POST, limiter.decide("tab1", "fill", "c", false, false, 4000).kind);
        expect("fifth in ten minutes", AlertLimiter.Kind.POST, limiter.decide("tab1", "fill", "d", false, false, 5000).kind);
        AlertLimiter.Decision sixth = limiter.decide("tab1", "other", "e", false, false, 6000);
        expect("a sixth in ten minutes is refused", AlertLimiter.Kind.REFUSED, sixth.kind);
        expect("the refusal says when the next one is possible", true, sixth.problem.contains("in 594 s"));
        expect("an unchanged one is still fine at the limit", AlertLimiter.Kind.UNCHANGED,
            limiter.decide("tab1", "fill", "d", false, true, 6000).kind);
        expect("another session has its own count", AlertLimiter.Kind.POST, limiter.decide("tab2", "x", "a", false, false, 6000).kind);
        expect("after the first leaves the window one more is possible", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "other", "e", false, false, 10 * MINUTE).kind);
        expect("but not two", AlertLimiter.Kind.REFUSED, limiter.decide("tab1", "other2", "f", false, false, 10 * MINUTE).kind);

        AlertLimiter high = new AlertLimiter();
        expect("a high alert is shown", AlertLimiter.Kind.POST, high.decide("tab1", "a", "1", true, false, 0).kind);
        AlertLimiter.Decision soon = high.decide("tab1", "b", "2", true, false, 30 * 1000);
        expect("a second high within a minute is refused", AlertLimiter.Kind.REFUSED, soon.kind);
        expect("the refusal suggests a normal one", true, soon.problem.contains("without --priority high"));
        expect("a refused one is not counted", AlertLimiter.Kind.POST, high.decide("tab1", "b", "2", false, false, 30 * 1000).kind);
        expect("a high one a minute later is fine", AlertLimiter.Kind.POST, high.decide("tab1", "c", "3", true, false, MINUTE).kind);
        expect("high in another session is its own", AlertLimiter.Kind.POST, high.decide("tab2", "c", "3", true, false, MINUTE).kind);

        AlertLimiter forgetting = new AlertLimiter();
        forgetting.decide("tab1", "login", "a", false, false, 0);
        forgetting.forget("tab1", "login");
        expect("after a clear the same content shows again", AlertLimiter.Kind.POST,
            forgetting.decide("tab1", "login", "a", false, true, 1000).kind);

        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAIL " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
