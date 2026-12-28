package local.pcphone;

public final class AlertLimiterCheck {

    private static final long MINUTE = 60 * 1000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        AlertLimiter limiter = new AlertLimiter();
        expect("a first alert is shown", AlertLimiter.Kind.POST, limiter.decide("tab1", "login", "a", false, 0).kind);
        expect("the same content while still shown changes nothing", AlertLimiter.Kind.UNCHANGED,
            limiter.decide("tab1", "login", "a", true, 1000).kind);
        expect("the same content after the user swiped it rings again", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "login", "a", false, 2000).kind);
        expect("new content in the same place replaces it", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "login", "b", true, 3000).kind);
        expect("fourth", AlertLimiter.Kind.POST, limiter.decide("tab1", "fill", "c", false, 4000).kind);
        expect("fifth in ten minutes", AlertLimiter.Kind.POST, limiter.decide("tab1", "fill", "d", false, 5000).kind);
        AlertLimiter.Decision sixth = limiter.decide("tab1", "other", "e", false, 6000);
        expect("a sixth in ten minutes is refused", AlertLimiter.Kind.REFUSED, sixth.kind);
        expect("the refusal says when the next one is possible", true, sixth.problem.contains("in 594 s"));
        expect("an unchanged one is still fine at the limit", AlertLimiter.Kind.UNCHANGED,
            limiter.decide("tab1", "fill", "d", true, 6000).kind);
        expect("another session has its own count", AlertLimiter.Kind.POST, limiter.decide("tab2", "x", "a", false, 6000).kind);
        expect("after the first leaves the window one more is possible", AlertLimiter.Kind.POST,
            limiter.decide("tab1", "other", "e", false, 10 * MINUTE).kind);
        expect("but not two", AlertLimiter.Kind.REFUSED, limiter.decide("tab1", "other2", "f", false, 10 * MINUTE).kind);

        AlertLimiter quick = new AlertLimiter();
        expect("one alert", AlertLimiter.Kind.POST, quick.decide("tab1", "a", "1", false, 0).kind);
        expect("a second a few seconds later is fine (no per-minute limit)", AlertLimiter.Kind.POST,
            quick.decide("tab1", "b", "2", false, 5000).kind);

        AlertLimiter forgetting = new AlertLimiter();
        forgetting.decide("tab1", "login", "a", false, 0);
        forgetting.forget("tab1", "login");
        expect("after a clear the same content shows again", AlertLimiter.Kind.POST,
            forgetting.decide("tab1", "login", "a", true, 1000).kind);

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
