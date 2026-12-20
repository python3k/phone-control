package local.pcphone;

import java.util.HashMap;
import java.util.Map;

final class StateChanges {

    private final Map<String, String> known = new HashMap<>();

    synchronized String change(String name, Object value) {
        String now = String.valueOf(value);
        String before = known.put(name, now);
        if (now.equals(before)) {
            return null;
        }
        return "state " + name + ": " + (before == null ? "unset" : before) + " -> " + now;
    }
}
