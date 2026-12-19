package local.pcphone;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

final class LanguageAllowList {

    static final String AUTO = "auto";

    private LanguageAllowList() {
    }

    static String normalize(String value) {
        String trimmed = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || trimmed.equals(AUTO)) {
            return AUTO;
        }
        Set<String> codes = new LinkedHashSet<>();
        for (String part : trimmed.split("[,\\s]+")) {
            if (!part.matches("[a-z]{2,3}")) {
                return null;
            }
            codes.add(part);
        }
        return codes.isEmpty() ? AUTO : String.join(",", codes);
    }

    static String forEngine(String normalized) {
        return AUTO.equals(normalized) ? "" : normalized;
    }
}
