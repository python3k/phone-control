package local.pcphone;

import java.time.LocalDate;
import java.time.LocalTime;

public final class CronExpressionCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        CronExpression workdays = CronExpression.parse("30 8 * * 1-5");
        expect("weekday range matches a Monday", true, workdays.matches(LocalDate.of(2026, 12, 28)));
        expect("weekday range skips a Sunday", false, workdays.matches(LocalDate.of(2026, 12, 27)));
        expect("one time a day", 1, workdays.times().size());
        expect("the time", LocalTime.of(8, 30), workdays.times().get(0));

        CronExpression office = CronExpression.parse("*/15 9-17 * * 1-5");
        expect("steps times ranges", 4 * 9, office.times().size());
        expect("first office time", LocalTime.of(9, 0), office.times().get(0));
        expect("last office time", LocalTime.of(17, 45), office.times().get(office.times().size() - 1));

        CronExpression lists = CronExpression.parse("0,30 6,18 * * *");
        expect("lists", 4, lists.times().size());

        CronExpression sunday7 = CronExpression.parse("0 20 * * 7");
        expect("7 is Sunday", true, sunday7.matches(LocalDate.of(2026, 12, 27)));
        CronExpression sunday0 = CronExpression.parse("0 20 * * 0");
        expect("0 is Sunday", true, sunday0.matches(LocalDate.of(2026, 12, 27)));
        expect("names for days", true, CronExpression.parse("0 9 * * mon-fri").matches(LocalDate.of(2026, 12, 28)));
        expect("names for months", false, CronExpression.parse("0 9 * jan *").matches(LocalDate.of(2026, 12, 28)));

        CronExpression either = CronExpression.parse("0 9 1 * 1");
        expect("day of month or day of week: the 1st", true, either.matches(LocalDate.of(2027, 1, 1)));
        expect("day of month or day of week: a Monday", true, either.matches(LocalDate.of(2026, 12, 28)));
        expect("day of month or day of week: neither", false, either.matches(LocalDate.of(2026, 12, 29)));
        CronExpression both = CronExpression.parse("0 9 1 * *");
        expect("a star day of week leaves only the day of month", false, both.matches(LocalDate.of(2026, 12, 28)));
        expect("star step day of week still means and", false, CronExpression.parse("0 9 1 * */2").matches(LocalDate.of(2026, 12, 29)));
        expect("value with step runs to the end", 3, CronExpression.parse("0 18/2 * * *").times().size());
        expect("extra spaces are fine", "0 9 * * *", CronExpression.parse("  0  9 * *   * ").text);

        refused("four fields", "0 9 * *", "cron needs 5 fields");
        refused("minute too big", "60 9 * * *", "minute: 60 is outside 0-59");
        refused("hour not a number", "0 x * * *", "hour: 'x' is not a number");
        refused("backwards range", "0 9 * * 5-1", "day of week: range '5-1' runs backwards");
        refused("empty list item", "0 9,,10 * * *", "hour: empty list item");
        refused("day of month zero", "0 9 0 * *", "day of month: 0 is outside 1-31");
        refused("zero step", "*/0 9 * * *", "minute: 0 is outside 1-60");
        refused("nothing", "", "cron needs 5 fields");
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void refused(String what, String text, String messageStart) {
        String message = null;
        try {
            CronExpression.parse(text);
        } catch (IllegalArgumentException e) {
            message = e.getMessage();
        }
        expect(what, true, message != null && message.startsWith(messageStart));
        if (message != null && !message.startsWith(messageStart)) {
            System.out.println("  message was: " + message);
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
