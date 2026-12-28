package local.pcphone;

public final class CarInputRuleCheck {

    private static final long SECOND = 1000;
    private static final long MINUTE = 60 * SECOND;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        CarInputRule rule = new CarInputRule();
        expect("first dead input: restart the recorder once", CarInputRule.Action.RESTART_RECORDER, rule.onDeadInput(0));
        expect("still dead: renegotiate the car link", CarInputRule.Action.RENEGOTIATE, rule.onDeadInput(9 * SECOND));
        expect("one renegotiation counted", 1, rule.renegotiationsInWindow());
        expect("within a minute only the recorder restarts", CarInputRule.Action.RESTART_RECORDER, rule.onDeadInput(30 * SECOND));
        expect("a minute later the second renegotiation", CarInputRule.Action.RENEGOTIATE, rule.onDeadInput(9 * SECOND + MINUTE));
        expect("the third", CarInputRule.Action.RENEGOTIATE, rule.onDeadInput(9 * SECOND + 2 * MINUTE));
        expect("after three in ten minutes: the phone", CarInputRule.Action.FALL_BACK_TO_PHONE, rule.onDeadInput(9 * SECOND + 3 * MINUTE));
        expect("and it stays the phone within the window", CarInputRule.Action.FALL_BACK_TO_PHONE, rule.onDeadInput(5 * MINUTE));
        expect("once the first leaves the ten minutes one more renegotiation is allowed", CarInputRule.Action.RENEGOTIATE,
            rule.onDeadInput(9 * SECOND + 10 * MINUTE));

        CarInputRule cured = new CarInputRule();
        cured.onDeadInput(0);
        cured.onDeadInput(9 * SECOND);
        cured.inputLive();
        expect("real car input resets the count", 0, cured.renegotiationsInWindow());
        expect("and a new silence starts with a recorder restart", CarInputRule.Action.RESTART_RECORDER, cured.onDeadInput(20 * SECOND));
        expect("then renegotiates at once (no gap from before)", CarInputRule.Action.RENEGOTIATE, cured.onDeadInput(29 * SECOND));

        String service = read("src/local/pcphone/VoiceService.java");
        expect("the 3 s check hands a dead car input to the rule", true, service.contains("if (deadCarInput) {\n                handleDeadCarInput(now);"));
        expect("the renegotiation is logged", true, service.contains("AppLog.info(\"route renegotiated reason=dead_car_input attempt=\" + attempt);"));
        expect("the fallback is not saved as the audio setting", false,
            service.substring(service.indexOf("private void fallBackToPhone()"), service.indexOf("private void endCarFallback(")).contains("putBoolean"));
        expect("the fallback keeps the car off in refreshAudioRoute", true, service.contains("boolean routeAuto = audioRouteAuto && !carFallback;"));
        expect("real car input reaches the rule", true, service.contains("if (communicationRouteTaken && routeIsCar) {\n                carInputRule.inputLive();"));

        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static String read(String path) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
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
