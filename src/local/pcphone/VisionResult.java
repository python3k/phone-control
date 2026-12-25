package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// The AI host's answer for one queue item, checked:
//   {"objects":[{"label":"menu","kind":"text","text":"CARTE DU JOUR","translation":"MENU OF THE DAY",
//                "box":{"x":0.1,"y":0.05,"w":0.8,"h":0.1}},
//               {"label":"coffee cup","kind":"object","detail":"white, half full","box":{...}},
//               {"same_as":3,"detail":"brand: Illy"}]}
// A box (0..1 of the picture) is needed unless same_as names a known object it refines. People are labelled only
// "person"; the app cannot check that, the protocol asks for it.
final class VisionResult {

    static final int MAX_OBJECTS = 40;
    static final int MAX_LABEL = 80;
    static final int MAX_TEXT = 300;
    static final int MAX_LINE = 64 * 1024;
    static final long NO_SAME_AS = 0;
    private static final double EDGE_SLACK = 0.01;
    private static final Set<String> TOP_FIELDS = new HashSet<>(Arrays.asList("objects"));
    private static final Set<String> OBJECT_FIELDS = new HashSet<>(Arrays.asList("label", "kind", "text", "translation", "detail", "box", "same_as"));
    private static final Set<String> BOX_FIELDS = new HashSet<>(Arrays.asList("x", "y", "w", "h"));

    static final class Found {
        final String label;
        final boolean text;
        final String original;
        final String translation;
        final String detail;
        final VisionBox box;
        final long sameAs;

        Found(String label, boolean text, String original, String translation, String detail, VisionBox box, long sameAs) {
            this.label = label;
            this.text = text;
            this.original = original;
            this.translation = translation;
            this.detail = detail;
            this.box = box;
            this.sameAs = sameAs;
        }
    }

    static final class Invalid extends Exception {
        Invalid(String message) {
            super(message);
        }
    }

    private VisionResult() {
    }

    static List<Found> parse(String json) throws Invalid {
        if (json == null || json.trim().isEmpty()) {
            throw new Invalid("give the result as JSON: {\"objects\":[...]}");
        }
        if (json.length() > MAX_LINE) {
            throw new Invalid("the result is longer than " + MAX_LINE + " characters");
        }
        Object parsed;
        try {
            parsed = JsonText.parse(json.trim());
        } catch (IllegalArgumentException e) {
            throw new Invalid("not valid JSON: " + e.getMessage());
        }
        if (!(parsed instanceof Map)) {
            throw new Invalid("the result must be a JSON object with objects");
        }
        Map<?, ?> top = (Map<?, ?>) parsed;
        for (Object name : top.keySet()) {
            if (!TOP_FIELDS.contains(name)) {
                throw new Invalid("unknown field " + name + "; the result has only objects");
            }
        }
        Object list = top.get("objects");
        if (!(list instanceof List)) {
            throw new Invalid("objects must be a list (it may be empty)");
        }
        List<?> items = (List<?>) list;
        if (items.size() > MAX_OBJECTS) {
            throw new Invalid("too many objects (at most " + MAX_OBJECTS + " per picture)");
        }
        List<Found> found = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            found.add(object(items.get(i), "object " + (i + 1)));
        }
        return found;
    }

    private static Found object(Object value, String where) throws Invalid {
        if (!(value instanceof Map)) {
            throw new Invalid(where + " is not an object");
        }
        Map<?, ?> fields = (Map<?, ?>) value;
        for (Object name : fields.keySet()) {
            if (!OBJECT_FIELDS.contains(name)) {
                throw new Invalid(where + ": unknown field " + name + "; fields: label, kind, text, translation, detail, box, same_as");
            }
        }
        long sameAs = sameAs(fields.get("same_as"), where);
        String label = string(fields, "label", MAX_LABEL, where);
        if (label == null && sameAs == NO_SAME_AS) {
            throw new Invalid(where + ": label is missing");
        }
        Object kind = fields.get("kind");
        if (kind != null && !"text".equals(kind) && !"object".equals(kind)) {
            throw new Invalid(where + ": kind must be text or object");
        }
        Object boxValue = fields.get("box");
        VisionBox box = boxValue == null || boxValue == JsonText.NULL ? null : box(boxValue, where);
        if (box == null && sameAs == NO_SAME_AS) {
            throw new Invalid(where + ": box is missing (or give same_as with the id of a known object)");
        }
        String original = string(fields, "text", MAX_TEXT, where);
        boolean text = "text".equals(kind) || (kind == null && original != null);
        return new Found(label, text, original, string(fields, "translation", MAX_TEXT, where), string(fields, "detail", MAX_TEXT, where), box, sameAs);
    }

    private static long sameAs(Object value, String where) throws Invalid {
        if (value == null || value == JsonText.NULL) {
            return NO_SAME_AS;
        }
        if (!(value instanceof Double) || (Double) value < 1 || (Double) value != Math.rint((Double) value)) {
            throw new Invalid(where + ": same_as must be the id of a known object");
        }
        return Math.round((Double) value);
    }

    private static VisionBox box(Object value, String where) throws Invalid {
        if (!(value instanceof Map)) {
            throw new Invalid(where + ": box must be {\"x\":..,\"y\":..,\"w\":..,\"h\":..}");
        }
        Map<?, ?> fields = (Map<?, ?>) value;
        for (Object name : fields.keySet()) {
            if (!BOX_FIELDS.contains(name)) {
                throw new Invalid(where + ": unknown box field " + name + "; box fields: x, y, w, h");
            }
        }
        double x = number(fields.get("x"), "x", where);
        double y = number(fields.get("y"), "y", where);
        double w = number(fields.get("w"), "w", where);
        double h = number(fields.get("h"), "h", where);
        if (x < 0 || y < 0 || x > 1 || y > 1 || w <= 0 || h <= 0 || x + w > 1 + EDGE_SLACK || y + h > 1 + EDGE_SLACK) {
            throw new Invalid(where + ": the box must lie inside the picture (0..1, w and h more than 0)");
        }
        return new VisionBox(x, y, Math.min(w, 1 - x), Math.min(h, 1 - y));
    }

    private static double number(Object value, String name, String where) throws Invalid {
        if (!(value instanceof Double) || ((Double) value).isNaN() || ((Double) value).isInfinite()) {
            throw new Invalid(where + ": box " + name + " must be a number");
        }
        return (Double) value;
    }

    private static String string(Map<?, ?> fields, String name, int longest, String where) throws Invalid {
        Object value = fields.get(name);
        if (value == null || value == JsonText.NULL) {
            return null;
        }
        if (!(value instanceof String)) {
            throw new Invalid(where + ": " + name + " must be a string");
        }
        String text = ((String) value).replaceAll("[\\r\\n\\t]+", " ").trim();
        if (text.length() > longest) {
            throw new Invalid(where + ": " + name + " is longer than " + longest + " characters");
        }
        return text.isEmpty() ? null : text;
    }
}
