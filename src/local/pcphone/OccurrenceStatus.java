package local.pcphone;

enum OccurrenceStatus {
    SCHEDULED("scheduled"),
    DUE("due"),
    SNOOZED("snoozed"),
    EXECUTED("executed"),
    DISMISSED("dismissed"),
    MISSED("missed");

    final String code;

    OccurrenceStatus(String code) {
        this.code = code;
    }

    static OccurrenceStatus fromCode(String code) {
        for (OccurrenceStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown occurrence status " + code);
    }

    boolean open() {
        return this == SCHEDULED || this == DUE || this == SNOOZED || this == MISSED;
    }

    boolean waitsForUser() {
        return this == DUE || this == MISSED;
    }

    // Execute, Snooze and Dismiss are the user's acts; they apply to any occurrence still open, also before it is due.
    boolean mayBecome(OccurrenceStatus next) {
        switch (next) {
            case DUE:
            case MISSED:
                return this == SCHEDULED || this == SNOOZED;
            case SNOOZED:
            case EXECUTED:
            case DISMISSED:
                return open();
            default:
                return false;
        }
    }

    String label() {
        switch (this) {
            case DUE:
                return "due \u00B7 waiting for you";
            case MISSED:
                return "missed \u00B7 late";
            default:
                return code;
        }
    }
}
