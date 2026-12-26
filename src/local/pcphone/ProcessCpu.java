package local.pcphone;

// The process's own CPU time from /proc/self/stat, and the share of one core it used over an interval.
final class ProcessCpu {

    private static final int UTIME_AFTER_NAME = 11;
    private static final int STIME_AFTER_NAME = 12;

    private ProcessCpu() {
    }

    // utime + stime in clock ticks; -1 when the line cannot be read. The name in brackets may hold spaces, so fields
    // are counted from the last ')'.
    static long ticks(String statLine) {
        if (statLine == null) {
            return -1;
        }
        int nameEnd = statLine.lastIndexOf(')');
        if (nameEnd < 0) {
            return -1;
        }
        String[] fields = statLine.substring(nameEnd + 1).trim().split("\\s+");
        if (fields.length <= STIME_AFTER_NAME) {
            return -1;
        }
        try {
            return Long.parseLong(fields[UTIME_AFTER_NAME]) + Long.parseLong(fields[STIME_AFTER_NAME]);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // 100 means one core fully busy; a process on several cores can go above 100.
    static double percentOfOneCore(long ticksUsed, long ticksPerSecond, long wallNanos) {
        if (ticksUsed < 0 || ticksPerSecond <= 0 || wallNanos <= 0) {
            return 0;
        }
        return ticksUsed * 100.0 * 1_000_000_000.0 / ticksPerSecond / wallNanos;
    }

    static double perSecond(int count, long wallNanos) {
        return wallNanos <= 0 ? 0 : count * 1_000_000_000.0 / wallNanos;
    }
}
