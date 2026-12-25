package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// One "draw" line of the protocol, checked: either "draw {json}" with a scene, or "draw clear [target]".
//   draw {"target":"screen","mode":"replace","ttl_ms":10000,"shapes":[{"type":"rect","x":0.1,"y":0.2,"w":0.3,"h":0.2,"label":"cup"}]}
//   draw clear camera-chat
final class DrawRequest {

    static final String COMMAND = "draw";
    static final long DEFAULT_TTL_MS = 10000;
    static final long HAND_TTL_MS = 4000;
    static final long MAX_TTL_MS = 60 * 60 * 1000;
    static final int MAX_SHAPES = 50;
    static final int MAX_LINE = 64 * 1024;

    private static final Set<String> FIELDS = new HashSet<>(Arrays.asList("target", "mode", "ttl_ms", "fade_ms", "units", "shapes"));

    final boolean clear;
    // null with clear: every target
    final DrawTarget target;
    final boolean add;
    // DrawShape.UNSET: each shape's own value or its default
    final long ttlMs;
    final long fadeMs;
    final List<DrawShape> shapes;

    private DrawRequest(boolean clear, DrawTarget target, boolean add, long ttlMs, long fadeMs, List<DrawShape> shapes) {
        this.clear = clear;
        this.target = target;
        this.add = add;
        this.ttlMs = ttlMs;
        this.fadeMs = fadeMs;
        this.shapes = shapes;
    }

    static boolean handles(String line) {
        return line.equals(COMMAND) || line.startsWith(COMMAND + " ");
    }

    // Shape value first, then the request's, then the default: 4 s for a hand stroke (pointing), 10 s otherwise.
    long ttlOf(DrawShape shape) {
        return shape.ttlMs != DrawShape.UNSET ? shape.ttlMs : ttlMs != DrawShape.UNSET ? ttlMs : shape.hand ? HAND_TTL_MS : DEFAULT_TTL_MS;
    }

    long fadeOf(DrawShape shape) {
        return shape.fadeMs != DrawShape.UNSET ? shape.fadeMs : fadeMs != DrawShape.UNSET ? fadeMs : shape.hand ? DrawShape.HAND_FADE_MS : 0;
    }

    static DrawRequest fromLine(String line) throws Invalid {
        if (line.length() > MAX_LINE) {
            throw new Invalid("the draw line is longer than " + MAX_LINE + " characters");
        }
        String rest = line.trim().substring(COMMAND.length()).trim();
        if (rest.equals("clear") || rest.startsWith("clear ")) {
            String name = rest.substring("clear".length()).trim();
            DrawTarget target = name.isEmpty() || name.equals("all") ? null : target(name);
            return new DrawRequest(true, target, false, 0, 0, Collections.<DrawShape>emptyList());
        }
        if (!rest.startsWith("{")) {
            throw new Invalid("say draw {json} or draw clear [target]");
        }
        Object parsed;
        try {
            parsed = JsonText.parse(rest);
        } catch (IllegalArgumentException e) {
            throw new Invalid(e.getMessage());
        }
        if (!(parsed instanceof Map)) {
            throw new Invalid("the scene must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> scene = (Map<String, Object>) parsed;
        for (String name : scene.keySet()) {
            if (!FIELDS.contains(name)) {
                throw new Invalid("unknown field " + name + "; fields: target, mode, ttl_ms, fade_ms, units, shapes");
            }
        }
        Object targetName = scene.get("target");
        DrawTarget target = targetName == null ? DrawTarget.SCREEN : targetName instanceof String ? target((String) targetName) : null;
        if (target == null) {
            throw new Invalid("target must be one of " + DrawTarget.names());
        }
        Object mode = scene.get("mode");
        if (mode != null && !"replace".equals(mode) && !"add".equals(mode)) {
            throw new Invalid("mode must be replace or add");
        }
        Object units = scene.get("units");
        if (units != null && !"norm".equals(units) && !"px".equals(units)) {
            throw new Invalid("units must be norm (0..1, the default) or px");
        }
        boolean pixels = "px".equals(units);
        if (pixels && target != DrawTarget.SCREEN) {
            throw new Invalid("units px is only for the screen target (the pixels of pcphone read bounds)");
        }
        long ttl = millis(scene.get("ttl_ms"), MAX_TTL_MS, "ttl_ms must be from 0 (until cleared) to " + MAX_TTL_MS);
        long fade = millis(scene.get("fade_ms"), DrawShape.MAX_ANIMATION_MS, "fade_ms must be from 0 to " + DrawShape.MAX_ANIMATION_MS);
        Object shapeList = scene.get("shapes");
        if (!(shapeList instanceof List)) {
            throw new Invalid("shapes must be a list");
        }
        List<?> items = (List<?>) shapeList;
        if (items.size() > MAX_SHAPES) {
            throw new Invalid("too many shapes (at most " + MAX_SHAPES + ")");
        }
        List<DrawShape> shapes = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            shapes.add(DrawShape.from(items.get(i), i, pixels));
        }
        return new DrawRequest(false, target, "add".equals(mode), ttl, fade, shapes);
    }

    private static long millis(Object value, long most, String rule) throws Invalid {
        if (value == null) {
            return DrawShape.UNSET;
        }
        if (!(value instanceof Double) || (Double) value < 0 || (Double) value > most) {
            throw new Invalid(rule);
        }
        return Math.round((Double) value);
    }

    private static DrawTarget target(String name) throws Invalid {
        DrawTarget target = DrawTarget.named(name);
        if (target == null) {
            throw new Invalid("unknown target " + name + "; targets: " + DrawTarget.names());
        }
        return target;
    }

    static final class Invalid extends Exception {
        Invalid(String message) {
            super(message);
        }
    }
}
