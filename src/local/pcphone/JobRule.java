package local.pcphone;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class JobRule {

    private static final int SEARCH_DAYS = 366 * 8;
    private static final DateTimeFormatter ONCE_DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);

    final ScheduleKind kind;
    final LocalDate atDate;
    final LocalTime atTime;
    final int daysOfWeek;
    final int dayOfMonth;
    final String cron;
    final ZoneId zone;
    private final CronExpression cronExpression;

    JobRule(ScheduleKind kind, LocalDate atDate, LocalTime atTime, int daysOfWeek, int dayOfMonth, String cron, ZoneId zone) {
        this.kind = kind;
        this.atDate = atDate;
        this.atTime = atTime.withSecond(0).withNano(0);
        this.daysOfWeek = daysOfWeek;
        this.dayOfMonth = dayOfMonth;
        this.zone = zone;
        if (kind == ScheduleKind.WEEKDAYS && (daysOfWeek & WeekDays.EVERY_DAY) == 0) {
            throw new IllegalArgumentException("choose at least one day of the week");
        }
        if (kind == ScheduleKind.MONTHLY && (dayOfMonth < 1 || dayOfMonth > 31)) {
            throw new IllegalArgumentException("the day of the month must be 1 to 31");
        }
        cronExpression = kind == ScheduleKind.CRON ? CronExpression.parse(cron) : null;
        this.cron = cronExpression == null ? "" : cronExpression.text;
    }

    static JobRule once(LocalDate date, LocalTime time, ZoneId zone) {
        return new JobRule(ScheduleKind.ONCE, date, time, 0, 0, "", zone);
    }

    // -1 when the rule has no time after afterMs (a once rule in the past).
    long nextDueAfter(long afterMs) {
        LocalDate afterDate = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate().minusDays(1);
        LocalDate date = afterDate.isAfter(atDate) ? afterDate : atDate;
        LocalDate last = kind == ScheduleKind.ONCE ? atDate : date.plusDays(SEARCH_DAYS);
        for (; !date.isAfter(last); date = date.plusDays(1)) {
            if (!matches(date)) {
                continue;
            }
            for (LocalTime time : timesOn()) {
                long at = ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli();
                if (at > afterMs) {
                    return at;
                }
            }
        }
        return -1;
    }

    List<Long> nextDueTimes(long afterMs, int count) {
        List<Long> times = new ArrayList<>();
        long after = afterMs;
        while (times.size() < count) {
            long next = nextDueAfter(after);
            if (next < 0) {
                break;
            }
            times.add(next);
            after = next;
        }
        return times;
    }

    String problemAt(long nowMs) {
        return nextDueAfter(nowMs) < 0 ? "that time has already passed" : null;
    }

    boolean repeats() {
        return kind != ScheduleKind.ONCE;
    }

    String inWords() {
        String at = " at " + JobTimeText.clock(atTime);
        switch (kind) {
            case ONCE:
                return "Once on " + atDate.format(ONCE_DATE) + at;
            case DAILY:
                return "Daily" + at;
            case WEEKDAYS:
                return WeekDays.inWords(daysOfWeek) + at;
            case MONTHLY:
                return "Monthly on day " + dayOfMonth + at;
            default:
                return "cron " + cron;
        }
    }

    private boolean matches(LocalDate date) {
        switch (kind) {
            case ONCE:
                return date.equals(atDate);
            case DAILY:
                return true;
            case WEEKDAYS:
                return WeekDays.has(daysOfWeek, date.getDayOfWeek());
            case MONTHLY:
                return date.getDayOfMonth() == Math.min(dayOfMonth, date.lengthOfMonth());
            default:
                return cronExpression.matches(date);
        }
    }

    private List<LocalTime> timesOn() {
        return kind == ScheduleKind.CRON ? cronExpression.times() : Collections.singletonList(atTime);
    }
}
