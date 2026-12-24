package local.pcphone;

enum ScheduleKind {
    ONCE("once"),
    DAILY("daily"),
    WEEKDAYS("weekdays"),
    MONTHLY("monthly"),
    CRON("cron");

    final String code;

    ScheduleKind(String code) {
        this.code = code;
    }

    static ScheduleKind fromCode(String code) {
        for (ScheduleKind kind : values()) {
            if (kind.code.equalsIgnoreCase(code)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("repeat must be once, daily, weekdays, monthly or cron");
    }
}
