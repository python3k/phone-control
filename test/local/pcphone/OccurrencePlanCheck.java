package local.pcphone;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class OccurrencePlanCheck {

    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");
    private static final long MINUTE = 60 * 1000L;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        long due = at(2026, 12, 28, 8, 30);
        Occurrence scheduled = new Occurrence(1, 7, due, OccurrenceStatus.SCHEDULED, 0, 0);
        expect("not yet", null, OccurrencePlan.arrival(scheduled, due - 1));
        expect("on time it is due", OccurrenceStatus.DUE, OccurrencePlan.arrival(scheduled, due));
        expect("a few minutes late is still due", OccurrenceStatus.DUE, OccurrencePlan.arrival(scheduled, due + 10 * MINUTE));
        expect("noticed much later (phone off) it is missed", OccurrenceStatus.MISSED, OccurrencePlan.arrival(scheduled, due + 10 * MINUTE + 1));
        Occurrence snoozed = scheduled.with(OccurrenceStatus.SNOOZED, due + 10 * MINUTE, due + MINUTE);
        expect("snoozed comes back at its snooze time", OccurrenceStatus.DUE, OccurrencePlan.arrival(snoozed, due + 10 * MINUTE));
        expect("snoozed not before", null, OccurrencePlan.arrival(snoozed, due + 9 * MINUTE));
        expect("a due occurrence does not arrive again", null, OccurrencePlan.arrival(scheduled.with(OccurrenceStatus.DUE, 0, 0), due + 60 * MINUTE));
        expect("executed never arrives", null, OccurrencePlan.arrival(scheduled.with(OccurrenceStatus.EXECUTED, 0, due), due + 60 * MINUTE));

        expect("scheduled may become due", true, OccurrenceStatus.SCHEDULED.mayBecome(OccurrenceStatus.DUE));
        expect("due may be executed", true, OccurrenceStatus.DUE.mayBecome(OccurrenceStatus.EXECUTED));
        expect("missed may be executed", true, OccurrenceStatus.MISSED.mayBecome(OccurrenceStatus.EXECUTED));
        expect("scheduled may be executed early", true, OccurrenceStatus.SCHEDULED.mayBecome(OccurrenceStatus.EXECUTED));
        expect("snoozed may be dismissed", true, OccurrenceStatus.SNOOZED.mayBecome(OccurrenceStatus.DISMISSED));
        expect("executed is final", false, OccurrenceStatus.EXECUTED.mayBecome(OccurrenceStatus.SNOOZED));
        expect("dismissed is final", false, OccurrenceStatus.DISMISSED.mayBecome(OccurrenceStatus.EXECUTED));
        expect("due does not become scheduled", false, OccurrenceStatus.DUE.mayBecome(OccurrenceStatus.SCHEDULED));
        expect("due cannot become due again", false, OccurrenceStatus.DUE.mayBecome(OccurrenceStatus.DUE));
        expect("missed waits for the user", true, OccurrenceStatus.MISSED.waitsForUser());
        expect("missed is shown late", "missed \u00B7 late", OccurrenceStatus.MISSED.label());
        expect("codes read back", OccurrenceStatus.SNOOZED, OccurrenceStatus.fromCode("snoozed"));

        JobRule daily = new JobRule(ScheduleKind.DAILY, LocalDate.of(2026, 12, 24), LocalTime.of(8, 30), 0, 0, "", BRUSSELS);
        ScheduledJob job = new ScheduledJob(7, "Briefing", "PCPHONE", "Tell me the weather", true, 0, 0, daily);
        long now = at(2026, 12, 24, 10, 0);
        expect("first plan: tomorrow", at(2026, 12, 25, 8, 30), OccurrencePlan.nextToPlan(job, Collections.<Occurrence>emptyList(), now));
        expect("one scheduled ahead is enough", -1L, OccurrencePlan.nextToPlan(job, Collections.singletonList(scheduled), now));
        Occurrence fired = new Occurrence(2, 7, at(2026, 12, 25, 8, 30), OccurrenceStatus.DUE, 0, 0);
        expect("after a firing the next day is planned", at(2026, 12, 26, 8, 30),
            OccurrencePlan.nextToPlan(job, Collections.singletonList(fired), at(2026, 12, 25, 8, 30)));
        expect("three days off: one missed, then the next ahead, no replay", at(2026, 12, 29, 8, 30),
            OccurrencePlan.nextToPlan(job, Collections.singletonList(fired.with(OccurrenceStatus.MISSED, 0, 0)), at(2026, 12, 28, 12, 0)));
        ScheduledJob off = new ScheduledJob(7, "Briefing", "PCPHONE", "x", false, 0, 0, daily);
        expect("a job switched off plans nothing", -1L, OccurrencePlan.nextToPlan(off, Collections.<Occurrence>emptyList(), now));
        ScheduledJob once = new ScheduledJob(8, "Once", "PCPHONE", "x", true, 0, 0, JobRule.once(LocalDate.of(2026, 12, 28), LocalTime.of(8, 30), BRUSSELS));
        expect("a once job fired is not planned again", -1L,
            OccurrencePlan.nextToPlan(once, Collections.singletonList(new Occurrence(3, 8, due, OccurrenceStatus.EXECUTED, 0, due)), due + MINUTE));

        expect("next wake: the earliest snooze or scheduled time", due - 5 * MINUTE, OccurrencePlan.nextWake(Arrays.asList(
            scheduled, new Occurrence(4, 9, due - 60 * MINUTE, OccurrenceStatus.SNOOZED, due - 5 * MINUTE, 0),
            new Occurrence(5, 9, due - 90 * MINUTE, OccurrenceStatus.DUE, 0, 0))));
        expect("nothing to wake for", -1L, OccurrencePlan.nextWake(Collections.singletonList(fired)));

        List<Occurrence> newestFirst = new ArrayList<>(Arrays.asList(
            new Occurrence(6, 7, at(2026, 12, 26, 8, 30), OccurrenceStatus.SCHEDULED, 0, 0),
            fired,
            new Occurrence(1, 7, at(2026, 12, 24, 8, 30), OccurrenceStatus.EXECUTED, 0, 0)));
        expect("the list shows the one waiting for the user", 2L, OccurrencePlan.current(newestFirst).id);
        newestFirst.remove(1);
        expect("else the next scheduled", 6L, OccurrencePlan.current(newestFirst).id);
        newestFirst.remove(0);
        expect("else the latest", 1L, OccurrencePlan.current(newestFirst).id);
        expect("no occurrence at all", null, OccurrencePlan.current(Collections.<Occurrence>emptyList()));

        long nowSnooze = due + 2 * MINUTE;
        expect("snooze 10 minutes from now", nowSnooze + 10 * MINUTE, SnoozeChoice.TEN_MINUTES.until(nowSnooze, due, BRUSSELS));
        expect("snooze 1 hour from now", nowSnooze + 60 * MINUTE, SnoozeChoice.ONE_HOUR.until(nowSnooze, due, BRUSSELS));
        expect("snooze to tomorrow at the due time", at(2026, 12, 29, 8, 30), SnoozeChoice.TOMORROW_SAME_TIME.until(nowSnooze, due, BRUSSELS));

        expect("delivered text is marked", "[scheduled job] Tell me the weather", job.delivered());
        expect("first line of the prompt", "Line one", new ScheduledJob(1, "t", "s", "  Line one\nline two", true, 0, 0, daily).firstLineOfPrompt());
        expect("a job needs a title", "give the job a title", ScheduledJob.problem(" ", "PCPHONE", "x"));
        expect("a job needs a session", "name the target session", ScheduledJob.problem("t", "", "x"));
        expect("a job needs a prompt", "write the prompt", ScheduledJob.problem("t", "PCPHONE", "\n"));
        expect("a full job is fine", null, ScheduledJob.problem("t", "PCPHONE", "x"));
        expect("shown time this year", "Mon 28 Dec 08:30", JobTimeText.shown(due, BRUSSELS, now));
        expect("shown time another year", "Fri 1 Jan 2027 09:00", JobTimeText.shown(at(2027, 1, 1, 9, 0), BRUSSELS, now));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, BRUSSELS).toInstant().toEpochMilli();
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
