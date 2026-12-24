package local.pcphone;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

final class JobTimeText {

    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter SHOWN_WITH_YEAR = DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter ENTERED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ENGLISH);

    private JobTimeText() {
    }

    static String shown(long atMs, ZoneId zone, long nowMs) {
        LocalDateTime at = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDateTime();
        int thisYear = Instant.ofEpochMilli(nowMs).atZone(zone).getYear();
        return at.format(at.getYear() == thisYear ? SHOWN : SHOWN_WITH_YEAR);
    }

    static String clock(LocalTime time) {
        return time.format(CLOCK);
    }

    static String entered(long atMs, ZoneId zone) {
        return Instant.ofEpochMilli(atMs).atZone(zone).toLocalDateTime().format(ENTERED);
    }

    static LocalDateTime parseDateTime(String text) {
        try {
            return LocalDateTime.parse(text.trim().replace('T', ' '), ENTERED);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("give the time as YYYY-MM-DD HH:MM");
        }
    }

    static LocalTime parseClock(String text) {
        try {
            return LocalTime.parse(text.trim().length() == 4 ? "0" + text.trim() : text.trim(), CLOCK);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("give the time as HH:MM");
        }
    }

    static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("give the date as YYYY-MM-DD");
        }
    }
}
