package local.pcphone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Which joint table a rig gets, from its sources in priority order: a model's own table (an NPC plug-in's hand-measured
// joint_ranges.json, such as Riley's) over the generic humanoid profile built from the roles (NpcGenericProfile). The
// override wins per bone: a bone any of its rows names takes only the override's rows (and its own long axis from
// them), every other role bone keeps the generic rows (a multi-bone generic row loses only the overridden bones, the
// rest keep their shares); a rule of the override replaces the generic rules of the same name. A rig that is not a
// humanoid and has no table stays free (NpcLimits.none). One job: choosing and merging the table. Plain Java.
final class NpcProfile {

    private NpcProfile() {
    }

    // The limits for this rig: the override's JSON text (may be null) merged over the generic profile.
    // IllegalArgumentException when the override is not a joint range table.
    @SuppressWarnings("unchecked")
    static NpcLimits limits(GlbRig rig, String overrideJson) {
        Map<String, Object> override = null;
        if (overrideJson != null) {
            Object parsed = JsonText.parse(overrideJson.trim());
            if (!(parsed instanceof Map) || !(((Map<String, Object>) parsed).get("rows") instanceof List)) {
                throw new IllegalArgumentException("not a joint range table (no rows)");
            }
            override = (Map<String, Object>) parsed;
        }
        Map<String, Object> generic = NpcGenericProfile.table(rig, NpcRoles.of(rig));
        Map<String, Object> table = merged(override, generic);
        return table == null ? NpcLimits.none(rig) : NpcLimits.of(rig, table);
    }

    // The override over the generic table (either may be null; null when both are).
    @SuppressWarnings("unchecked")
    static Map<String, Object> merged(Map<String, Object> override, Map<String, Object> generic) {
        if (override == null || generic == null) {
            return override != null ? override : generic;
        }
        Set<String> taken = new HashSet<>();
        List<Object> rows = new ArrayList<>();
        for (Object row : (List<Object>) override.get("rows")) {
            rows.add(row);
            if (row instanceof Map && ((Map<String, Object>) row).get("axes") instanceof Map) {
                taken.addAll(((Map<String, Object>) ((Map<String, Object>) row).get("axes")).keySet());
            }
        }
        for (Object item : (List<Object>) generic.get("rows")) {
            Map<String, Object> row = (Map<String, Object>) item;
            Map<String, Object> axes = new LinkedHashMap<>((Map<String, Object>) row.get("axes"));
            axes.keySet().removeAll(taken);
            if (axes.isEmpty()) {
                continue;
            }
            Map<String, Object> kept = new LinkedHashMap<>(row);
            kept.put("axes", axes);
            rows.add(kept);
        }
        Set<String> overridden = new HashSet<>();
        List<Object> rules = new ArrayList<>();
        if (override.get("rules") instanceof List) {
            for (Object rule : (List<Object>) override.get("rules")) {
                rules.add(rule);
                if (rule instanceof Map) {
                    overridden.add(String.valueOf(((Map<String, Object>) rule).get("rule")));
                }
            }
        }
        for (Object rule : (List<Object>) generic.get("rules")) {
            if (!overridden.contains(String.valueOf(((Map<String, Object>) rule).get("rule")))) {
                rules.add(rule);
            }
        }
        Map<String, Object> along = new LinkedHashMap<>((Map<String, Object>) generic.get("along"));
        along.keySet().removeAll(taken);
        if (override.get("along") instanceof Map) {
            along.putAll((Map<String, Object>) override.get("along"));
        }
        Map<String, Object> out = new LinkedHashMap<>(override);
        out.put("rows", rows);
        out.put("rules", rules);
        out.put("along", along);
        return out;
    }
}
