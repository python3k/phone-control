package local.pcphone;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// One shape of a drawing. Coordinates are 0..1 of the target surface, or screen pixels when the request says
// "units":"px" (screen only). A circle's radius is a share of the surface's shorter side, so it stays round. The
// "hand" style draws rect, circle and ellipse as a pen stroke that is traced on over draw_ms; any shape can fade out
// over the last fade_ms of its life. "anchor" is reserved for following an on-screen element and is ignored for now.
final class DrawShape {

    enum Kind { RECT, ELLIPSE, CIRCLE, LINE, TEXT }

    static final int DEFAULT_COLOR = 0xFFFFEB3B;
    static final float DEFAULT_WIDTH_DP = 3f;
    static final float DEFAULT_SIZE_SP = 16f;
    static final long HAND_DRAW_MS = 500;
    static final long HAND_FADE_MS = 600;
    static final long MAX_ANIMATION_MS = 10000;
    static final int MAX_LABEL = 80;
    static final int MAX_TEXT = 200;
    static final int MAX_ID = 40;
    static final long UNSET = -1;

    private static final Set<String> COMMON = new HashSet<>(Arrays.asList(
        "type", "id", "color", "label", "width_dp", "anchor", "style", "draw_ms", "fade_ms", "ttl_ms"));

    final Kind kind;
    final String id;
    final float[] numbers;
    final boolean pixels;
    final boolean hand;
    final String text;
    final String label;
    final int color;
    final float widthDp;
    final float sizeSp;
    final long drawMs;
    // UNSET: the request's value applies
    final long fadeMs;
    final long ttlMs;
    final long startsAtMs;
    final long expiresAtMs;

    private DrawShape(Kind kind, String id, float[] numbers, boolean pixels, boolean hand, String text, String label, int color,
                      float widthDp, float sizeSp, long drawMs, long fadeMs, long ttlMs, long startsAtMs, long expiresAtMs) {
        this.kind = kind;
        this.id = id;
        this.numbers = numbers;
        this.pixels = pixels;
        this.hand = hand;
        this.text = text;
        this.label = label;
        this.color = color;
        this.widthDp = widthDp;
        this.sizeSp = sizeSp;
        this.drawMs = drawMs;
        this.fadeMs = fadeMs;
        this.ttlMs = ttlMs;
        this.startsAtMs = startsAtMs;
        this.expiresAtMs = expiresAtMs;
    }

    DrawShape timed(long startsAt, long fade, long expiresAt) {
        return new DrawShape(kind, id, numbers, pixels, hand, text, label, color, widthDp, sizeSp, drawMs, fade, ttlMs, startsAt, expiresAt);
    }

    boolean expiredAt(long nowMs) {
        return nowMs >= expiresAtMs;
    }

    // How much of the stroke is drawn on, 0..1.
    float progressAt(long nowMs) {
        if (drawMs <= 0) {
            return 1f;
        }
        return clamp((nowMs - startsAtMs) / (float) drawMs);
    }

    // 1 while shown, falling to 0 over the last fadeMs before the end.
    float alphaAt(long nowMs) {
        if (expiresAtMs == Long.MAX_VALUE || fadeMs <= 0) {
            return nowMs >= expiresAtMs ? 0f : 1f;
        }
        return clamp((expiresAtMs - nowMs) / (float) fadeMs);
    }

    boolean animatingAt(long nowMs) {
        if (nowMs >= expiresAtMs) {
            return false;
        }
        return progressAt(nowMs) < 1f || (fadeMs > 0 && expiresAtMs != Long.MAX_VALUE && nowMs >= expiresAtMs - fadeMs);
    }

    // Same shape, same wobble: the stroke never jitters between frames or redraws.
    long seed() {
        return 31L * Arrays.hashCode(numbers) + kind.ordinal() * 7L + (id == null ? 0 : id.hashCode());
    }

    static DrawShape from(Object value, int index, boolean pixels) throws DrawRequest.Invalid {
        String where = "shape " + (index + 1);
        if (!(value instanceof Map)) {
            throw new DrawRequest.Invalid(where + " is not an object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) value;
        Object type = fields.get("type");
        Kind kind = type instanceof String ? kindNamed((String) type) : null;
        if (kind == null) {
            throw new DrawRequest.Invalid(where + ": type must be rect, ellipse, circle, line or text");
        }
        where = where + " (" + kind.name().toLowerCase(Locale.ROOT) + ")";
        String[] names = numberNames(kind);
        Set<String> allowed = new HashSet<>(COMMON);
        allowed.addAll(Arrays.asList(names));
        if (kind == Kind.TEXT) {
            allowed.add("text");
            allowed.add("size_sp");
        }
        for (String name : fields.keySet()) {
            if (!allowed.contains(name)) {
                throw new DrawRequest.Invalid(where + ": unknown field " + name + "; fields: " + String.join(", ", names)
                    + (kind == Kind.TEXT ? ", text, size_sp" : "") + ", id, color, label, width_dp, style, draw_ms, fade_ms, ttl_ms");
            }
        }
        float[] numbers = new float[names.length];
        for (int i = 0; i < names.length; i++) {
            numbers[i] = number(fields, names[i], where);
        }
        checkRanges(kind, numbers, pixels, where);
        Object style = fields.get("style");
        if (style != null && !"plain".equals(style) && !"hand".equals(style)) {
            throw new DrawRequest.Invalid(where + ": style must be plain or hand");
        }
        boolean hand = "hand".equals(style);
        if (hand && (kind == Kind.LINE || kind == Kind.TEXT)) {
            throw new DrawRequest.Invalid(where + ": style hand is for rect, ellipse and circle");
        }
        String text = kind == Kind.TEXT ? string(fields, "text", where, MAX_TEXT, true) : null;
        String label = string(fields, "label", where, MAX_LABEL, false);
        String id = string(fields, "id", where, MAX_ID, false);
        Object color = fields.get("color");
        int argb = DEFAULT_COLOR;
        if (color != null) {
            Integer parsed = color instanceof String ? colorNamed((String) color) : null;
            if (parsed == null) {
                throw new DrawRequest.Invalid(where + ": color must be #RRGGBB, #AARRGGBB or a name (yellow, red, green, blue, white, black, cyan, magenta, orange)");
            }
            argb = parsed;
        }
        float width = optionalNumber(fields, "width_dp", DEFAULT_WIDTH_DP, 0.5f, 20f, where);
        float size = optionalNumber(fields, "size_sp", DEFAULT_SIZE_SP, 8f, 48f, where);
        long drawMs = Math.round(optionalNumber(fields, "draw_ms", hand ? HAND_DRAW_MS : 0, 0, MAX_ANIMATION_MS, where));
        long fadeMs = Math.round(optionalNumber(fields, "fade_ms", UNSET, 0, MAX_ANIMATION_MS, where));
        long ttlMs = Math.round(optionalNumber(fields, "ttl_ms", UNSET, 0, DrawRequest.MAX_TTL_MS, where));
        return new DrawShape(kind, id, numbers, pixels, hand, text, label, argb, width, size, drawMs, fadeMs, ttlMs, 0, Long.MAX_VALUE);
    }

    private static Kind kindNamed(String name) {
        switch (name) {
            case "rect": return Kind.RECT;
            case "ellipse":
            case "oval": return Kind.ELLIPSE;
            case "circle": return Kind.CIRCLE;
            case "line": return Kind.LINE;
            case "text": return Kind.TEXT;
            default: return null;
        }
    }

    private static String[] numberNames(Kind kind) {
        switch (kind) {
            case RECT:
            case ELLIPSE: return new String[] {"x", "y", "w", "h"};
            case CIRCLE: return new String[] {"cx", "cy", "r"};
            case LINE: return new String[] {"x1", "y1", "x2", "y2"};
            default: return new String[] {"x", "y"};
        }
    }

    private static void checkRanges(Kind kind, float[] numbers, boolean pixels, String where) throws DrawRequest.Invalid {
        int positions = kind == Kind.RECT || kind == Kind.ELLIPSE || kind == Kind.CIRCLE ? 2 : numbers.length;
        float most = pixels ? 100000f : 1f;
        for (int i = 0; i < positions; i++) {
            if (numbers[i] < 0 || numbers[i] > most) {
                throw new DrawRequest.Invalid(where + (pixels ? ": pixel coordinates must not be negative"
                    : ": coordinates must be between 0 and 1 (share of the target's width or height)"));
            }
        }
        for (int i = positions; i < numbers.length; i++) {
            if (numbers[i] <= 0 || numbers[i] > most) {
                throw new DrawRequest.Invalid(where + (pixels ? ": sizes must be more than 0 pixels" : ": sizes must be more than 0 and at most 1"));
            }
        }
    }

    private static float number(Map<String, Object> fields, String name, String where) throws DrawRequest.Invalid {
        Object value = fields.get(name);
        if (!(value instanceof Double) || ((Double) value).isNaN() || ((Double) value).isInfinite()) {
            throw new DrawRequest.Invalid(where + ": " + name + " must be a number");
        }
        return ((Double) value).floatValue();
    }

    private static float optionalNumber(Map<String, Object> fields, String name, float fallback, float least, float most, String where) throws DrawRequest.Invalid {
        if (!fields.containsKey(name)) {
            return fallback;
        }
        float value = number(fields, name, where);
        if (value < least || value > most) {
            throw new DrawRequest.Invalid(where + ": " + name + " must be from " + plain(least) + " to " + plain(most));
        }
        return value;
    }

    private static String plain(float value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static String string(Map<String, Object> fields, String name, String where, int longest, boolean required) throws DrawRequest.Invalid {
        Object value = fields.get(name);
        if (value == null) {
            if (required) {
                throw new DrawRequest.Invalid(where + ": " + name + " is missing");
            }
            return null;
        }
        if (!(value instanceof String) || ((String) value).isEmpty()) {
            throw new DrawRequest.Invalid(where + ": " + name + " must be a non-empty string");
        }
        String text = ((String) value).replaceAll("[\\r\\n\\t]+", " ");
        if (text.length() > longest) {
            throw new DrawRequest.Invalid(where + ": " + name + " is longer than " + longest + " characters");
        }
        return text;
    }

    static Integer colorNamed(String name) {
        String lower = name.trim().toLowerCase(Locale.ROOT);
        switch (lower) {
            case "yellow": return DEFAULT_COLOR;
            case "red": return 0xFFF44336;
            case "green": return 0xFF4CAF50;
            case "blue": return 0xFF2196F3;
            case "white": return 0xFFFFFFFF;
            case "black": return 0xFF000000;
            case "cyan": return 0xFF00BCD4;
            case "magenta": return 0xFFE91E63;
            case "orange": return 0xFFFF9800;
            default: break;
        }
        if (!lower.matches("#([0-9a-f]{6}|[0-9a-f]{8})")) {
            return null;
        }
        long value = Long.parseLong(lower.substring(1), 16);
        return (int) (lower.length() == 7 ? 0xFF000000L | value : value);
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
