package local.pcphone;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

// Which morph target an expression name means: the model's own name, an ARKit blendshape name or one of our own for the
// same shape (eyeBlinkLeft = blink_L, eyeBlinkRight = blink_R, jawOpen = mouth_open, mouthSmile = smile), or what an
// NPC plug-in's shape name file says ({"shapes": {"eyeBlinkLeft": "Fcl_EYE_Close_L", "smile": "Joy"}}), which wins.
// One job: name lookup for morphs. Plain Java, no Android types.
final class NpcMorphNames {

    static final String[][] SAME = {
        {"eyeBlinkLeft", "blink_L", "blink.L", "blinkLeft", "eye_blink_L"},
        {"eyeBlinkRight", "blink_R", "blink.R", "blinkRight", "eye_blink_R"},
        {"jawOpen", "mouth_open", "mouthOpen"},
        {"mouthSmile", "smile"},
    };

    private final GlbRig rig;
    private final Map<String, String> shapes = new LinkedHashMap<>();

    NpcMorphNames(GlbRig rig) {
        this.rig = rig;
    }

    // The plug-in's shape name file's text; IllegalArgumentException when it is not one.
    @SuppressWarnings("unchecked")
    static Map<String, String> parse(String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map) || !(((Map<String, Object>) parsed).get("shapes") instanceof Map)) {
            throw new IllegalArgumentException("not a shape name file ({\"shapes\": {\"eyeBlinkLeft\": \"morph name\", ...}})");
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) ((Map<String, Object>) parsed).get("shapes")).entrySet()) {
            if (e.getValue() instanceof String) {
                out.put(e.getKey().toLowerCase(Locale.ROOT), (String) e.getValue());
            }
        }
        return out;
    }

    void shapes(Map<String, String> names) {
        shapes.clear();
        if (names != null) {
            for (Map.Entry<String, String> e : names.entrySet()) {
                shapes.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
    }

    // The morph's index, -1 when the model has none by any of its names.
    int find(String name) {
        String mapped = shapes.get(name.toLowerCase(Locale.ROOT));
        if (mapped != null && exact(mapped) >= 0) {
            return exact(mapped);
        }
        int own = exact(name);
        if (own >= 0) {
            return own;
        }
        for (String[] group : SAME) {
            if (!contains(group, name)) {
                continue;
            }
            for (String other : group) {
                String viaPlugin = shapes.get(other.toLowerCase(Locale.ROOT));
                int m = viaPlugin != null ? exact(viaPlugin) : exact(other);
                if (m >= 0) {
                    return m;
                }
            }
        }
        return -1;
    }

    private int exact(String name) {
        for (int m = 0; m < rig.morphs.size(); m++) {
            if (rig.morphs.get(m).name.equalsIgnoreCase(name)) {
                return m;
            }
        }
        return -1;
    }

    private static boolean contains(String[] group, String name) {
        for (String g : group) {
            if (g.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }
}
