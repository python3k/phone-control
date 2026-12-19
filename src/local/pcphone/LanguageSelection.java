package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class LanguageSelection {

    static final List<String> WHISPER_CODES = Collections.unmodifiableList(Arrays.asList(
        "en", "zh", "de", "es", "ru", "ko", "fr", "ja", "pt", "tr", "pl", "ca", "nl", "ar", "sv", "it", "id", "hi",
        "fi", "vi", "he", "uk", "el", "ms", "cs", "ro", "da", "hu", "ta", "no", "th", "ur", "hr", "bg", "lt", "la",
        "mi", "ml", "cy", "sk", "te", "fa", "lv", "bn", "sr", "az", "sl", "kn", "et", "mk", "br", "eu", "is", "hy",
        "ne", "mn", "bs", "kk", "sq", "sw", "gl", "mr", "pa", "si", "km", "sn", "yo", "so", "af", "oc", "ka", "be",
        "tg", "sd", "gu", "am", "yi", "lo", "uz", "fo", "ht", "ps", "tk", "nn", "mt", "sa", "lb", "my", "bo", "tl",
        "mg", "as", "tt", "haw", "ln", "ha", "ba", "jw", "su", "yue"));
    static final List<String> SHORT_LIST = Collections.unmodifiableList(Arrays.asList(
        "en", "nl", "fr", "de", "es", "it", "pt", "zh", "ar", "tr", "pl"));

    private LanguageSelection() {
    }

    static Set<String> ticked(String value) {
        Set<String> codes = new LinkedHashSet<>();
        if (value == null || value.equals(LanguageAllowList.AUTO)) {
            return codes;
        }
        codes.addAll(Arrays.asList(value.split(",")));
        return codes;
    }

    static String toggle(String value, String code) {
        Set<String> codes = ticked(value);
        if (!codes.remove(code)) {
            codes.add(code);
        }
        return codes.isEmpty() ? LanguageAllowList.AUTO : String.join(",", codes);
    }

    static List<String> shown(String value, boolean all) {
        Set<String> codes = ticked(value);
        List<String> order = new ArrayList<>(codes);
        for (String code : all ? WHISPER_CODES : SHORT_LIST) {
            if (!codes.contains(code)) {
                order.add(code);
            }
        }
        return order;
    }
}
