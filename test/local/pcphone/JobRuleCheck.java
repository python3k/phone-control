package local.pcphone;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class JobRuleCheck {

    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");
    private static final LocalTime HALF_EIGHT = LocalTime.of(8, 30);
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        long christmasEve = at(2026, 12, 24, 10, 0);
        JobRule once = JobRule.once(LocalDate.of(2026, 12, 28), HALF_EIGHT, BRUSSELS);
        expect("once: its own time", at(2026, 12, 28, 8, 30), once.nextDueAfter(christmasEve));
        expect("once: nothing after it", -1L, once.nextDueAfter(at(2026, 12, 28, 8, 30)));
        expect("once in the past is refused", "that time has already passed", once.problemAt(at(2026, 12, 29, 0, 0)));
        expect("once ahead is fine", null, once.problemAt(christmasEve));
        expect("once in words", "Once on Mon 28 Dec 2026 at 08:30", once.inWords());

        JobRule daily = new JobRule(ScheduleKind.DAILY, LocalDate.of(2026, 12, 24), HALF_EIGHT, 0, 0, "", BRUSSELS);
        expect("daily: today's time passed, so tomorrow", at(2026, 12, 25, 8, 30), daily.nextDueAfter(christmasEve));
        expect("daily: earlier today", at(2026, 12, 24, 8, 30), daily.nextDueAfter(at(2026, 12, 24, 7, 0)));
        expect("daily: not before its start date", at(2026, 12, 24, 8, 30), daily.nextDueAfter(at(2026, 12, 1, 7, 0)));
        expect("daily in words", "Daily at 08:30", daily.inWords());

        JobRule workdays = new JobRule(ScheduleKind.WEEKDAYS, LocalDate.of(2026, 12, 24), HALF_EIGHT, WeekDays.MONDAY_TO_FRIDAY, 0, "", BRUSSELS);
        expect("weekdays: Friday after Thursday", at(2026, 12, 25, 8, 30), workdays.nextDueAfter(christmasEve));
        expect("weekdays: skips the weekend", at(2026, 12, 28, 8, 30), workdays.nextDueAfter(at(2026, 12, 25, 9, 0)));
        expect("weekdays in words", "Weekdays at 08:30", workdays.inWords());
        JobRule chosen = new JobRule(ScheduleKind.WEEKDAYS, LocalDate.of(2026, 12, 24), HALF_EIGHT, WeekDays.parse("mon,wed,fri"), 0, "", BRUSSELS);
        expect("chosen days in words", "Every Mon, Wed, Fri at 08:30", chosen.inWords());
        expect("chosen days: Wednesday after Monday", at(2026, 12, 30, 8, 30), chosen.nextDueAfter(at(2026, 12, 28, 9, 0)));
        refused("no day chosen", () -> new JobRule(ScheduleKind.WEEKDAYS, LocalDate.of(2026, 12, 24), HALF_EIGHT, 0, 0, "", BRUSSELS));
        refused("unknown day name", () -> WeekDays.parse("mon,funday"));

        JobRule monthEnd = new JobRule(ScheduleKind.MONTHLY, LocalDate.of(2027, 1, 1), LocalTime.of(9, 0), 0, 31, "", BRUSSELS);
        expect("monthly 31: January 31", at(2027, 1, 31, 9, 0), monthEnd.nextDueAfter(at(2027, 1, 1, 0, 0)));
        expect("monthly 31 falls back to the last day of February", at(2027, 2, 28, 9, 0), monthEnd.nextDueAfter(at(2027, 2, 1, 0, 0)));
        expect("monthly 31: then March 31", at(2027, 3, 31, 9, 0), monthEnd.nextDueAfter(at(2027, 2, 28, 9, 0)));
        JobRule first = new JobRule(ScheduleKind.MONTHLY, LocalDate.of(2026, 12, 24), LocalTime.of(9, 0), 0, 1, "", BRUSSELS);
        expect("monthly in words", "Monthly on day 1 at 09:00", first.inWords());
        refused("day of month 32", () -> new JobRule(ScheduleKind.MONTHLY, LocalDate.of(2026, 12, 24), HALF_EIGHT, 0, 32, "", BRUSSELS));

        JobRule early = new JobRule(ScheduleKind.DAILY, LocalDate.of(2027, 3, 1), LocalTime.of(2, 30), 0, 0, "", BRUSSELS);
        long springGap = early.nextDueAfter(at(2027, 3, 28, 0, 0));
        expect("a time in the spring gap moves to 03:30 summer time", LocalDateTime.of(2027, 3, 28, 3, 30),
            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(springGap), BRUSSELS).toLocalDateTime());
        expect("and the next day is 02:30 again", at(2027, 3, 29, 2, 30), early.nextDueAfter(springGap));
        long autumn = early.nextDueAfter(at(2027, 10, 31, 0, 0));
        expect("in the autumn overlap it fires once, at the first 02:30", at(2027, 10, 31, 2, 30), autumn);
        expect("then the next day", at(2027, 11, 1, 2, 30), early.nextDueAfter(autumn));
        JobRule morning = new JobRule(ScheduleKind.DAILY, LocalDate.of(2027, 3, 1), HALF_EIGHT, 0, 0, "", BRUSSELS);
        long beforeSwitch = morning.nextDueAfter(at(2027, 3, 26, 9, 0));
        long afterSwitch = morning.nextDueAfter(beforeSwitch);
        expect("08:30 stays 08:30 across the clock change (23 hours apart)", 23 * 3600 * 1000L, afterSwitch - beforeSwitch);

        JobRule cron = new JobRule(ScheduleKind.CRON, LocalDate.of(2026, 12, 24), LocalTime.MIDNIGHT, 0, 0, "30 8 * * 1-5", BRUSSELS);
        List<Long> preview = cron.nextDueTimes(christmasEve, 3);
        expect("cron preview: three times", 3, preview.size());
        expect("cron: Friday", at(2026, 12, 25, 8, 30), preview.get(0));
        expect("cron: Monday", at(2026, 12, 28, 8, 30), preview.get(1));
        expect("cron: Tuesday", at(2026, 12, 29, 8, 30), preview.get(2));
        expect("cron in words", "cron 30 8 * * 1-5", cron.inWords());
        JobRule quarter = new JobRule(ScheduleKind.CRON, LocalDate.of(2026, 12, 24), LocalTime.MIDNIGHT, 0, 0, "*/15 9-17 * * 1-5", BRUSSELS);
        expect("cron: next quarter hour", at(2026, 12, 24, 10, 15), quarter.nextDueAfter(christmasEve));
        JobRule leap = new JobRule(ScheduleKind.CRON, LocalDate.of(2026, 12, 24), LocalTime.MIDNIGHT, 0, 0, "0 12 29 2 *", BRUSSELS);
        expect("cron: 29 February waits for the leap year", at(2028, 2, 29, 12, 0), leap.nextDueAfter(christmasEve));
        JobRule never = new JobRule(ScheduleKind.CRON, LocalDate.of(2026, 12, 24), LocalTime.MIDNIGHT, 0, 0, "0 12 31 2 *", BRUSSELS);
        expect("cron that never fires", -1L, never.nextDueAfter(christmasEve));
        refused("bad cron", () -> new JobRule(ScheduleKind.CRON, LocalDate.of(2026, 12, 24), LocalTime.MIDNIGHT, 0, 0, "61 * * * *", BRUSSELS));

        LocalDate today = LocalDate.of(2026, 12, 24);
        JobRule added = JobRuleInput.build(null, options("at", "2026-12-28 08:30"), BRUSSELS, today);
        expect("input: --at alone is once", ScheduleKind.ONCE, added.kind);
        expect("input: once time", at(2026, 12, 28, 8, 30), added.nextDueAfter(christmasEve));
        JobRule repeated = JobRuleInput.build(null, options("repeat", "weekdays", "time", "8:30", "days", "mon,wed,fri"), BRUSSELS, today);
        expect("input: chosen weekdays", WeekDays.parse("mon,wed,fri"), repeated.daysOfWeek);
        expect("input: H:MM accepted", HALF_EIGHT, repeated.atTime);
        JobRule plainWeekdays = JobRuleInput.build(null, options("repeat", "weekdays", "time", "08:30"), BRUSSELS, today);
        expect("input: weekdays without --days is Monday to Friday", WeekDays.MONDAY_TO_FRIDAY, plainWeekdays.daysOfWeek);
        JobRule monthly = JobRuleInput.build(null, options("repeat", "monthly", "time", "09:00", "day", "1"), BRUSSELS, today);
        expect("input: monthly", "Monthly on day 1 at 09:00", monthly.inWords());
        JobRule cronInput = JobRuleInput.build(null, options("cron", "0 20 * * 0"), BRUSSELS, today);
        expect("input: --cron alone is cron", ScheduleKind.CRON, cronInput.kind);
        JobRule edited = JobRuleInput.build(repeated, options("time", "09:15"), BRUSSELS, today);
        expect("edit: only the time changes", "Every Mon, Wed, Fri at 09:15", edited.inWords());
        expect("edit without schedule options keeps the schedule", false, JobRuleInput.touchesSchedule(options("title", "x")));
        refused("input: once without --at", () -> JobRuleInput.build(null, options("repeat", "once"), BRUSSELS, today));
        refused("input: daily without time", () -> JobRuleInput.build(null, options("repeat", "daily"), BRUSSELS, today));
        refused("input: bad repeat", () -> JobRuleInput.build(null, options("repeat", "hourly", "time", "08:00"), BRUSSELS, today));
        refused("input: bad date", () -> JobRuleInput.build(null, options("at", "28-12-2026 08:30"), BRUSSELS, today));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Map<String, String> options(String... pairs) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, BRUSSELS).toInstant().toEpochMilli();
    }

    private static void refused(String what, Runnable action) {
        boolean thrown = false;
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        expect(what, true, thrown);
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
