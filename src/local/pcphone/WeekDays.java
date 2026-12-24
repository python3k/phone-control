package local.pcphone;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;

final class WeekDays {

    static final int MONDAY_TO_FRIDAY = 0x1F;
    static final int EVERY_DAY = 0x7F;
    private static final String[] SHORT = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    static final String[] LETTERS = {"M", "T", "W", "T", "F", "S", "S"};

    private WeekDays() {
    }

    static int bit(DayOfWeek day) {
        return 1 << (day.getValue() - 1);
    }

    static boolean has(int mask, DayOfWeek day) {
        return (mask & bit(day)) != 0;
    }

    static int parse(String list) {
        int mask = 0;
        for (String part : list.split(",")) {
            String name = part.trim().toLowerCase();
            int index = -1;
            for (int i = 0; i < SHORT.length; i++) {
                if (SHORT[i].toLowerCase().equals(name.length() > 3 ? name.substring(0, 3) : name)) {
                    index = i;
                }
            }
            if (index < 0) {
                throw new IllegalArgumentException("unknown day '" + part.trim() + "', use mon,tue,wed,thu,fri,sat,sun");
            }
            mask |= 1 << index;
        }
        return mask;
    }

    static String inWords(int mask) {
        if (mask == EVERY_DAY) {
            return "Every day";
        }
        if (mask == MONDAY_TO_FRIDAY) {
            return "Weekdays";
        }
        if (mask == 0x60) {
            return "Weekends";
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < SHORT.length; i++) {
            if ((mask & (1 << i)) != 0) {
                names.add(SHORT[i]);
            }
        }
        return "Every " + String.join(", ", names);
    }
}
