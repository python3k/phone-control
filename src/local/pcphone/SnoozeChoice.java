package local.pcphone;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

enum SnoozeChoice {
    TEN_MINUTES("10 minutes"),
    ONE_HOUR("1 hour"),
    TOMORROW_SAME_TIME("Tomorrow, same time");

    final String label;

    SnoozeChoice(String label) {
        this.label = label;
    }

    long until(long nowMs, long dueAtMs, ZoneId zone) {
        switch (this) {
            case TEN_MINUTES:
                return nowMs + 10 * 60 * 1000L;
            case ONE_HOUR:
                return nowMs + 60 * 60 * 1000L;
            default:
                LocalTime time = Instant.ofEpochMilli(dueAtMs).atZone(zone).toLocalTime();
                return ZonedDateTime.of(Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(1), time, zone)
                    .toInstant().toEpochMilli();
        }
    }
}
