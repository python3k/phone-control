package local.pcphone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// A pose timeline the AI writes (user, 2026-12-31: npc sequence, so all fours, sitting or kneeling need no premade clip):
// {"loop": false, "keys": [{"t": 0, "root": {"lower": 0.3, "shift": [x, z], "tilt": [forward, side], "turn": deg},
// "poses": {"JOINT or VRM role": [rx, ry, rz] | null}, "contacts": {"left-hand": [x, y, z] | "plant" | null},
// "hands": {"left": "fist" | ["grip", 0.6] | null}}, {"t": 1.5, ...}]}. A key keeps what the keys before it set unless
// it says otherwise (null lets go). Between two keys everything moves with an ease in and out: root offsets and contact
// points straight, joint turns by slerp, and what one key has and the other not fades in or out. The samples go
// through the same layers as single commands (root, joint poses, contacts, hand poses), so limits, collisions and the
// floor hold. One job: reading and sampling the timeline. Plain Java.
final class NpcSequence {

    static final int MAX_KEYS = 200;

    // One key's full state (what it and the keys before it set).
    static final class Key {
        final double t;
        final double[] root;
        final Map<String, double[]> poses;
        final Map<String, double[]> contacts;
        final Map<String, Object[]> hands;
        final List<String> plants;

        Key(double t, double[] root, Map<String, double[]> poses, Map<String, double[]> contacts, Map<String, Object[]> hands, List<String> plants) {
            this.t = t;
            this.root = root;
            this.poses = poses;
            this.contacts = contacts;
            this.hands = hands;
            this.plants = plants;
        }
    }

    // What the timeline says at one moment: weights 0 to 1 for what fades.
    static final class Frame {
        final double[] root = new double[NpcRootControl.COUNT];
        // joint (as written) -> {rx, ry, rz, weight} at both keys' ends, blended by the animator: here the earlier key's
        // euler, the later key's euler and the share s.
        final Map<String, double[][]> poses = new LinkedHashMap<>();
        // part -> {x, y, z, weight}
        final Map<String, double[]> contacts = new LinkedHashMap<>();
        // side -> {name, weight} pairs (two while blending from one hand pose to another)
        final Map<String, List<Object[]>> hands = new LinkedHashMap<>();
        final List<String> plants = new ArrayList<>();
    }

    final boolean loop;
    final List<Key> keys;

    private NpcSequence(boolean loop, List<Key> keys) {
        this.loop = loop;
        this.keys = keys;
    }

    double duration() {
        return keys.get(keys.size() - 1).t;
    }

    // The timeline's JSON text; IllegalArgumentException with what is wrong.
    @SuppressWarnings("unchecked")
    static NpcSequence parse(String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map) || !(((Map<String, Object>) parsed).get("keys") instanceof List)) {
            throw new IllegalArgumentException("a sequence is {\"keys\": [{\"t\": 0, ...}, ...]}");
        }
        Map<String, Object> top = (Map<String, Object>) parsed;
        List<Object> raw = (List<Object>) top.get("keys");
        if (raw.isEmpty() || raw.size() > MAX_KEYS) {
            throw new IllegalArgumentException("a sequence has 1 to " + MAX_KEYS + " keys");
        }
        List<Key> keys = new ArrayList<>();
        double[] root = new double[NpcRootControl.COUNT];
        Map<String, double[]> poses = new LinkedHashMap<>();
        Map<String, double[]> contacts = new LinkedHashMap<>();
        Map<String, Object[]> hands = new LinkedHashMap<>();
        double last = -1;
        for (Object item : raw) {
            if (!(item instanceof Map) || !(((Map<String, Object>) item).get("t") instanceof Double)) {
                throw new IllegalArgumentException("every key needs \"t\" (seconds)");
            }
            Map<String, Object> key = (Map<String, Object>) item;
            double t = (Double) key.get("t");
            if (t < last || t > 600) {
                throw new IllegalArgumentException("key times must rise, 0 to 600 s");
            }
            last = t;
            root = root(key.get("root"), root);
            poses = merge(poses, key.get("poses"), 3, "poses");
            List<String> plants = new ArrayList<>();
            contacts = contacts(contacts, key.get("contacts"), plants);
            hands = hands(hands, key.get("hands"));
            keys.add(new Key(t, root, poses, contacts, hands, plants));
        }
        return new NpcSequence(Boolean.TRUE.equals(top.get("loop")), keys);
    }

    @SuppressWarnings("unchecked")
    private static double[] root(Object value, double[] before) {
        double[] out = before.clone();
        if (!(value instanceof Map)) {
            return out;
        }
        Map<String, Object> m = (Map<String, Object>) value;
        if (m.get("lower") instanceof Double) {
            out[NpcRootControl.LOWER] = (Double) m.get("lower");
        }
        double[] shift = numbers(m.get("shift"), 2);
        if (shift != null) {
            out[NpcRootControl.SHIFT_X] = shift[0];
            out[NpcRootControl.SHIFT_Z] = shift[1];
        }
        double[] tilt = numbers(m.get("tilt"), 2);
        if (tilt != null) {
            out[NpcRootControl.TILT_FORWARD] = tilt[0];
            out[NpcRootControl.TILT_SIDE] = tilt[1];
        }
        if (m.get("turn") instanceof Double) {
            out[NpcRootControl.TURN] = (Double) m.get("turn");
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, double[]> merge(Map<String, double[]> before, Object value, int size, String what) {
        Map<String, double[]> out = new LinkedHashMap<>(before);
        if (!(value instanceof Map)) {
            return out;
        }
        for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
            if (isNull(e.getValue())) {
                out.remove(e.getKey());
                continue;
            }
            double[] v = numbers(e.getValue(), size);
            if (v == null) {
                throw new IllegalArgumentException(what + " " + e.getKey() + " needs " + size + " numbers or null");
            }
            out.put(e.getKey(), v);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, double[]> contacts(Map<String, double[]> before, Object value, List<String> plants) {
        Map<String, double[]> out = new LinkedHashMap<>(before);
        if (!(value instanceof Map)) {
            return out;
        }
        for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
            if ("plant".equals(e.getValue())) {
                out.remove(e.getKey());
                plants.add(e.getKey());
            } else if (isNull(e.getValue())) {
                out.remove(e.getKey());
            } else {
                double[] v = numbers(e.getValue(), 3);
                if (v == null) {
                    throw new IllegalArgumentException("contacts " + e.getKey() + " needs [x, y, z], \"plant\" or null");
                }
                out.put(e.getKey(), v);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object[]> hands(Map<String, Object[]> before, Object value) {
        Map<String, Object[]> out = new LinkedHashMap<>(before);
        if (!(value instanceof Map)) {
            return out;
        }
        for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
            Object v = e.getValue();
            if (isNull(v)) {
                out.remove(e.getKey());
            } else if (v instanceof String) {
                out.put(e.getKey(), new Object[] {v, 1.0});
            } else if (v instanceof List && ((List<Object>) v).size() == 2 && ((List<Object>) v).get(0) instanceof String
                && ((List<Object>) v).get(1) instanceof Double) {
                out.put(e.getKey(), new Object[] {((List<Object>) v).get(0), ((List<Object>) v).get(1)});
            } else {
                throw new IllegalArgumentException("hands " + e.getKey() + " needs a pose name, [name, weight] or null");
            }
        }
        return out;
    }

    private static boolean isNull(Object value) {
        return value == null || value == JsonText.NULL;
    }

    @SuppressWarnings("unchecked")
    private static double[] numbers(Object value, int size) {
        if (!(value instanceof List) || ((List<Object>) value).size() != size) {
            return null;
        }
        double[] out = new double[size];
        for (int i = 0; i < size; i++) {
            Object x = ((List<Object>) value).get(i);
            if (!(x instanceof Double)) {
                return null;
            }
            out[i] = (Double) x;
        }
        return out;
    }

    // The timeline at a moment (looped or held at its end).
    Frame sample(double seconds) {
        double d = duration();
        double t = loop && d > 0 ? seconds % d : Math.min(seconds, d);
        int i = 0;
        while (i + 1 < keys.size() && keys.get(i + 1).t <= t) {
            i++;
        }
        Key a = keys.get(i);
        Key b = i + 1 < keys.size() ? keys.get(i + 1) : a;
        double span = b.t - a.t;
        double s = span <= 0 ? 0 : ease((t - a.t) / span);
        Frame f = new Frame();
        for (int k = 0; k < f.root.length; k++) {
            f.root[k] = a.root[k] + (b.root[k] - a.root[k]) * s;
        }
        for (String joint : union(a.poses.keySet(), b.poses.keySet())) {
            double[] pa = a.poses.get(joint);
            double[] pb = b.poses.get(joint);
            f.poses.put(joint, new double[][] {pa, pb, {s}});
        }
        for (String part : union(a.contacts.keySet(), b.contacts.keySet())) {
            double[] ca = a.contacts.get(part);
            double[] cb = b.contacts.get(part);
            if (ca != null && cb != null) {
                f.contacts.put(part, new double[] {ca[0] + (cb[0] - ca[0]) * s, ca[1] + (cb[1] - ca[1]) * s, ca[2] + (cb[2] - ca[2]) * s, 1});
            } else if (ca != null) {
                f.contacts.put(part, new double[] {ca[0], ca[1], ca[2], 1 - s});
            } else {
                f.contacts.put(part, new double[] {cb[0], cb[1], cb[2], s});
            }
        }
        for (String side : union(a.hands.keySet(), b.hands.keySet())) {
            List<Object[]> blend = new ArrayList<>();
            Object[] ha = a.hands.get(side);
            Object[] hb = b.hands.get(side);
            if (ha != null) {
                blend.add(new Object[] {ha[0], (Double) ha[1] * (1 - s)});
            }
            if (hb != null) {
                blend.add(new Object[] {hb[0], (Double) hb[1] * s});
            }
            f.hands.put(side, blend);
        }
        f.plants.addAll(a.plants);
        return f;
    }

    // Smooth start and stop (smoothstep).
    static double ease(double x) {
        double c = Math.max(0, Math.min(1, x));
        return c * c * (3 - 2 * c);
    }

    private static List<String> union(java.util.Set<String> a, java.util.Set<String> b) {
        List<String> out = new ArrayList<>(a);
        for (String x : b) {
            if (!out.contains(x)) {
                out.add(x);
            }
        }
        return out;
    }
}
