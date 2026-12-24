package local.pcphone;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

final class CronExpression {

    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};
    private static final String[] DAYS = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};

    final String text;
    private final BitSet minutes;
    private final BitSet hours;
    private final BitSet daysOfMonth;
    private final BitSet months;
    private final BitSet daysOfWeek;
    private final boolean dayOfMonthRestricted;
    private final boolean dayOfWeekRestricted;

    private CronExpression(String text, String[] fields) {
        this.text = text;
        minutes = field("minute", fields[0], 0, 59, null);
        hours = field("hour", fields[1], 0, 23, null);
        daysOfMonth = field("day of month", fields[2], 1, 31, null);
        months = field("month", fields[3], 1, 12, MONTHS);
        BitSet week = field("day of week", fields[4], 0, 7, DAYS);
        if (week.get(7)) {
            week.set(0);
        }
        daysOfWeek = week;
        dayOfMonthRestricted = !fields[2].startsWith("*");
        dayOfWeekRestricted = !fields[4].startsWith("*");
    }

    static CronExpression parse(String text) {
        String trimmed = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        String[] fields = trimmed.isEmpty() ? new String[0] : trimmed.split(" ");
        if (fields.length != 5) {
            throw new IllegalArgumentException("cron needs 5 fields: minute hour day-of-month month day-of-week");
        }
        return new CronExpression(trimmed, fields);
    }

    // Like Vixie cron: when both day fields are restricted a day matches either of them, otherwise both must match.
    boolean matches(LocalDate date) {
        if (!months.get(date.getMonthValue())) {
            return false;
        }
        boolean byMonthDay = daysOfMonth.get(date.getDayOfMonth());
        boolean byWeekDay = daysOfWeek.get(date.getDayOfWeek().getValue() % 7);
        if (dayOfMonthRestricted && dayOfWeekRestricted) {
            return byMonthDay || byWeekDay;
        }
        return byMonthDay && byWeekDay;
    }

    List<LocalTime> times() {
        List<LocalTime> times = new ArrayList<>();
        for (int hour = hours.nextSetBit(0); hour >= 0; hour = hours.nextSetBit(hour + 1)) {
            for (int minute = minutes.nextSetBit(0); minute >= 0; minute = minutes.nextSetBit(minute + 1)) {
                times.add(LocalTime.of(hour, minute));
            }
        }
        return times;
    }

    private static BitSet field(String name, String value, int low, int high, String[] names) {
        BitSet set = new BitSet(high + 1);
        for (String part : value.split(",", -1)) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException(name + ": empty list item in '" + value + "'");
            }
            int step = 1;
            String range = part;
            int slash = part.indexOf('/');
            if (slash >= 0) {
                step = number(name, part.substring(slash + 1), 1, high - low + 1, null);
                range = part.substring(0, slash);
            }
            int from;
            int to;
            if (range.equals("*")) {
                from = low;
                to = high;
            } else if (range.contains("-")) {
                String[] ends = range.split("-", -1);
                if (ends.length != 2) {
                    throw new IllegalArgumentException(name + ": bad range '" + range + "'");
                }
                from = number(name, ends[0], low, high, names);
                to = number(name, ends[1], low, high, names);
                if (from > to) {
                    throw new IllegalArgumentException(name + ": range '" + range + "' runs backwards");
                }
            } else {
                from = number(name, range, low, high, names);
                to = slash >= 0 ? high : from;
            }
            for (int i = from; i <= to; i += step) {
                set.set(i);
            }
        }
        return set;
    }

    private static int number(String name, String text, int low, int high, String[] names) {
        if (names != null) {
            for (int i = 0; i < names.length; i++) {
                if (names[i].equalsIgnoreCase(text)) {
                    return names == MONTHS ? i + 1 : i;
                }
            }
        }
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + ": '" + text + "' is not a number");
        }
        if (value < low || value > high) {
            throw new IllegalArgumentException(name + ": " + value + " is outside " + low + "-" + high);
        }
        return value;
    }
}
