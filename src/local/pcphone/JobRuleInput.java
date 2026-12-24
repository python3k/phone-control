package local.pcphone;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;

final class JobRuleInput {

    static final String REPEAT = "repeat";
    static final String AT = "at";
    static final String TIME = "time";
    static final String DAYS = "days";
    static final String DAY = "day";
    static final String CRON = "cron";
    private static final String[] SCHEDULE_OPTIONS = {REPEAT, AT, TIME, DAYS, DAY, CRON};

    private JobRuleInput() {
    }

    static boolean touchesSchedule(Map<String, String> options) {
        for (String name : SCHEDULE_OPTIONS) {
            if (options.containsKey(name)) {
                return true;
            }
        }
        return false;
    }

    // The options of pcphone job add or edit; for an edit, base gives every value not named.
    static JobRule build(JobRule base, Map<String, String> options, ZoneId zone, LocalDate today) {
        ScheduleKind kind = kindOf(base, options);
        LocalDateTime at = options.containsKey(AT) ? JobTimeText.parseDateTime(options.get(AT)) : null;
        LocalDate date = at != null ? at.toLocalDate() : base != null ? base.atDate : today;
        LocalTime time = options.containsKey(TIME) ? JobTimeText.parseClock(options.get(TIME))
            : at != null ? at.toLocalTime() : base != null ? base.atTime : null;
        if (kind == ScheduleKind.ONCE && at == null && base == null) {
            throw new IllegalArgumentException("a once job needs --at \"YYYY-MM-DD HH:MM\"");
        }
        if (time == null && kind != ScheduleKind.CRON) {
            throw new IllegalArgumentException("give the time with --time HH:MM");
        }
        int days = options.containsKey(DAYS) ? WeekDays.parse(options.get(DAYS))
            : base != null && base.daysOfWeek != 0 ? base.daysOfWeek : WeekDays.MONDAY_TO_FRIDAY;
        int day = options.containsKey(DAY) ? dayNumber(options.get(DAY))
            : base != null && base.dayOfMonth != 0 ? base.dayOfMonth : date.getDayOfMonth();
        String cron = options.containsKey(CRON) ? options.get(CRON) : base != null ? base.cron : "";
        if (kind == ScheduleKind.CRON && !options.containsKey(AT) && (base == null || base.kind != ScheduleKind.CRON)) {
            date = today;
        }
        return new JobRule(kind, date, time == null ? LocalTime.MIDNIGHT : time, kind == ScheduleKind.WEEKDAYS ? days : 0,
            kind == ScheduleKind.MONTHLY ? day : 0, cron, zone);
    }

    private static ScheduleKind kindOf(JobRule base, Map<String, String> options) {
        if (options.containsKey(REPEAT)) {
            return ScheduleKind.fromCode(options.get(REPEAT));
        }
        if (options.containsKey(CRON)) {
            return ScheduleKind.CRON;
        }
        return base != null ? base.kind : ScheduleKind.ONCE;
    }

    private static int dayNumber(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--day must be a number from 1 to 31");
        }
    }
}
