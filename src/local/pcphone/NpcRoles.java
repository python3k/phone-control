package local.pcphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

// Which node of a rig plays which humanoid role (the VRM humanoid bone list: hips, spine, chest, upper chest, neck,
// head, eyes, jaw, shoulder, upper arm, lower arm, hand, the finger phalanges, upper leg, lower leg, foot, toes), found
// by the names the common rigs use: MakeHuman (spine05, upperarm01.L, lowerleg01.L, finger2-1.L), Mixamo
// (mixamorig:LeftArm, mixamorig:LeftHandIndex1), Rigify (DEF-upper_arm.L), Unreal/Quaternius (upperarm_l, calf_l) and
// VRM (J_Bip_L_UpperArm, leftUpperArm), or by a mapping file for an unknown rig (VRM role name to bone name, which wins
// over the names; registered per rig with map). The spine between the hips and the neck is the chain of nodes between
// them, whatever its length; the nodes between two role bones of a limb are its twist bones, those between the spine
// and the upper arm the shoulder girdle. One job: role lookup; nothing here knows a model. Plain Java, no Android types.
final class NpcRoles {

    static final int LEFT = 0;
    static final int RIGHT = 1;
    static final String[] FINGERS = {"thumb", "index", "middle", "ring", "little"};
    static final String[] PHALANGES = {"proximal", "intermediate", "distal"};
    // VRM's names for the thumb's three bones.
    static final String[] THUMB_PHALANGES = {"metacarpal", "proximal", "distal"};

    private static final Map<GlbRig, Map<String, String>> MAPPINGS = Collections.synchronizedMap(new WeakHashMap<GlbRig, Map<String, String>>());

    final int hips;
    final int neck;
    final int head;
    // The nodes from the hips (exclusive) up to the neck (exclusive), lowest first.
    final int[] spine;
    // The nodes from the neck up to the head (exclusive), lowest first.
    final int[] neckChain;
    final int[] upperArm = new int[2];
    final int[] forearm = new int[2];
    final int[] hand = new int[2];
    final int[] thigh = new int[2];
    final int[] shin = new int[2];
    final int[] foot = new int[2];
    final int[] toes = new int[2];
    final int[] eye = new int[2];
    final int jaw;
    // Per side the nodes between the spine and the upper arm, the spine's side first (clavicle, then shoulder01).
    final int[][] girdle = new int[2][];
    // Per side, finger (FINGERS) and phalanx (proximal first): the node, -1 when the rig has none.
    final int[][][] fingers = new int[2][5][3];

    private final GlbRig rig;
    private final Map<String, String> mapping;

    private NpcRoles(GlbRig rig, Map<String, String> mapping) {
        this.rig = rig;
        this.mapping = mapping;
        head = find("head", "head", "mixamorig:head", "def-head", "j_bip_c_head", "head_jnt");
        neck = find("neck", "neck01", "neck", "mixamorig:neck", "def-neck", "neck_01", "j_bip_c_neck");
        jaw = find("jaw", "jaw", "mixamorig:jaw", "def-jaw", "j_adj_c_jaw", "jaw_jnt");
        for (int s = 0; s < 2; s++) {
            String[] w = s == LEFT ? new String[] {"l", "left", "Left"} : new String[] {"r", "right", "Right"};
            String x = w[0];
            String word = w[1];
            upperArm[s] = find(word + "UpperArm", "upperarm01." + x, "upperarm." + x, "upper_arm." + x, "def-upper_arm." + x, "mixamorig:" + word + "arm",
                "upperarm_" + x, word + "upperarm", "j_bip_" + x + "_upperarm", word + "arm");
            forearm[s] = find(word + "LowerArm", "lowerarm01." + x, "lowerarm." + x, "forearm." + x, "def-forearm." + x, "mixamorig:" + word + "forearm",
                "lowerarm_" + x, word + "lowerarm", "j_bip_" + x + "_lowerarm", word + "forearm");
            hand[s] = find(word + "Hand", "wrist." + x, "hand." + x, "def-hand." + x, "mixamorig:" + word + "hand", "hand_" + x, word + "hand",
                "j_bip_" + x + "_hand");
            thigh[s] = find(word + "UpperLeg", "upperleg01." + x, "upperleg." + x, "thigh." + x, "def-thigh." + x, "mixamorig:" + word + "upleg", "thigh_" + x,
                word + "upperleg", "j_bip_" + x + "_upperleg", word + "upleg");
            shin[s] = find(word + "LowerLeg", "lowerleg01." + x, "lowerleg." + x, "shin." + x, "def-shin." + x, "mixamorig:" + word + "leg", "calf_" + x,
                word + "lowerleg", "j_bip_" + x + "_lowerleg", word + "leg");
            foot[s] = find(word + "Foot", "foot." + x, "def-foot." + x, "mixamorig:" + word + "foot", "foot_" + x, word + "foot", "j_bip_" + x + "_foot");
            toes[s] = find(word + "Toes", "toe." + x, "def-toe." + x, "mixamorig:" + word + "toebase", "ball_" + x, word + "toes", "j_bip_" + x + "_toebase",
                "toe1-1." + x);
            eye[s] = find(word + "Eye", "eye." + x, "def-eye." + x, "mixamorig:" + word + "eye", "eye_" + x, word + "eye", "j_adj_" + x + "_faceeye");
        }
        hips = mapped("hips") >= 0 ? mapped("hips") : commonAncestor(thigh[LEFT], neck);
        spine = between(hips, neck);
        neckChain = neck < 0 || head < 0 ? new int[0] : withLow(neck, between(neck, head));
        int top = spine.length == 0 ? -1 : spine[spine.length - 1];
        for (int s = 0; s < 2; s++) {
            girdle[s] = girdle(upperArm[s], top);
            for (int f = 0; f < 5; f++) {
                fingers[s][f] = finger(s, f);
            }
        }
    }

    static NpcRoles of(GlbRig rig) {
        return new NpcRoles(rig, MAPPINGS.get(rig));
    }

    // From now on this rig's roles come first from the mapping (VRM role name, such as leftUpperArm, to bone name), then
    // from the names. null clears it.
    static void map(GlbRig rig, Map<String, String> mapping) {
        if (mapping == null) {
            MAPPINGS.remove(rig);
        } else {
            MAPPINGS.put(rig, new LinkedHashMap<>(mapping));
        }
    }

    // The mapping file's text ({"roles": {"leftUpperArm": "Bone.012", ...}} or the bare map); IllegalArgumentException
    // when it is not one.
    @SuppressWarnings("unchecked")
    static Map<String, String> mapping(String json) {
        Object parsed = JsonText.parse(json.trim());
        if (parsed instanceof Map && ((Map<String, Object>) parsed).get("roles") instanceof Map) {
            parsed = ((Map<String, Object>) parsed).get("roles");
        }
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("not a role map ({\"roles\": {\"leftUpperArm\": \"bone name\", ...}})");
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) parsed).entrySet()) {
            if (e.getValue() instanceof String) {
                out.put(e.getKey(), (String) e.getValue());
            }
        }
        return out;
    }

    // Enough for a body: hips, a spine, neck, head and both arms and legs down to the feet.
    boolean humanoid() {
        if (hips < 0 || neck < 0 || head < 0 || spine.length == 0) {
            return false;
        }
        for (int s = 0; s < 2; s++) {
            if (upperArm[s] < 0 || forearm[s] < 0 || hand[s] < 0 || thigh[s] < 0 || shin[s] < 0 || foot[s] < 0) {
                return false;
            }
        }
        return true;
    }

    // The node of a VRM role name (hips, spine, chest, upperChest, neck, head, jaw, leftEye, leftShoulder, leftUpperArm,
    // leftLowerArm, leftHand, leftUpperLeg, leftLowerLeg, leftFoot, leftToes, leftIndexProximal, leftThumbMetacarpal...,
    // the same with right), case aside; -1 when the rig has none.
    int node(String role) {
        String r = role.toLowerCase(Locale.ROOT);
        switch (r) {
            case "hips":
                return hips;
            case "spine":
                return spine.length > 0 ? spine[0] : -1;
            case "chest":
                return spine.length > 1 ? spine[spine.length > 2 ? spine.length - 2 : 1] : -1;
            case "upperchest":
                return spine.length > 2 ? spine[spine.length - 1] : -1;
            case "neck":
                return neck;
            case "head":
                return head;
            case "jaw":
                return jaw;
            default:
                break;
        }
        int side = r.startsWith("left") ? LEFT : r.startsWith("right") ? RIGHT : -1;
        if (side < 0) {
            return -1;
        }
        String part = r.substring(side == LEFT ? 4 : 5);
        switch (part) {
            case "eye":
                return eye[side];
            case "shoulder":
                return girdle[side].length > 0 ? girdle[side][0] : -1;
            case "upperarm":
                return upperArm[side];
            case "lowerarm":
                return forearm[side];
            case "hand":
                return hand[side];
            case "upperleg":
                return thigh[side];
            case "lowerleg":
                return shin[side];
            case "foot":
                return foot[side];
            case "toes":
                return toes[side];
            default:
                break;
        }
        for (int f = 0; f < 5; f++) {
            String[] names = f == 0 ? THUMB_PHALANGES : PHALANGES;
            for (int p = 0; p < 3; p++) {
                if (part.equals(FINGERS[f] + names[p])) {
                    return fingers[side][f][p];
                }
            }
        }
        return -1;
    }

    // The nodes strictly between ancestor and node on node's path up, the ancestor's side first: a limb's twist bones
    // (upperarm02 between the upper arm and the forearm); none when node does not hang below ancestor.
    int[] twistBones(int ancestor, int node) {
        return between(ancestor, node);
    }

    // A finger bone (no collision of its own, field practice): it has a finger role, or its name says so.
    boolean finger(int node) {
        for (int s = 0; s < 2; s++) {
            for (int[] f : fingers[s]) {
                for (int n : f) {
                    if (n == node && n >= 0) {
                        return true;
                    }
                }
            }
        }
        String name = rig.names[node].toLowerCase(Locale.ROOT);
        return name.contains("finger") || name.contains("thumb") || name.contains("index") || name.contains("middle") || name.contains("ring")
            || name.contains("pinky") || name.contains("little");
    }

    // node lies below (or is) ancestor.
    boolean descends(int node, int ancestor) {
        for (int n = node; n >= 0; n = rig.parents[n]) {
            if (n == ancestor) {
                return true;
            }
        }
        return false;
    }

    private int mapped(String role) {
        if (mapping == null) {
            return -1;
        }
        for (Map.Entry<String, String> e : mapping.entrySet()) {
            if (e.getKey().equalsIgnoreCase(role)) {
                return rig.node(e.getValue());
            }
        }
        return -1;
    }

    // The mapped node of the VRM role, else the first name found (case aside).
    private int find(String role, String... candidates) {
        int byMap = mapped(role);
        if (byMap >= 0) {
            return byMap;
        }
        for (String candidate : candidates) {
            String c = candidate.toLowerCase(Locale.ROOT);
            for (int n = 0; n < rig.names.length; n++) {
                if (rig.names[n].toLowerCase(Locale.ROOT).equals(c)) {
                    return n;
                }
            }
        }
        return -1;
    }

    // A finger's three bones: mapped by role, else the hand's descendants whose names say which finger (MakeHuman counts
    // them 1 to 5 from the thumb), nearest the hand first, each below the one before.
    private int[] finger(int side, int f) {
        int[] out = {-1, -1, -1};
        String prefix = side == LEFT ? "left" : "right";
        String[] names = f == 0 ? THUMB_PHALANGES : PHALANGES;
        boolean any = false;
        for (int p = 0; p < 3; p++) {
            out[p] = mapped(prefix + FINGERS[f] + names[p]);
            any |= out[p] >= 0;
        }
        if (any || hand[side] < 0) {
            return out;
        }
        String[] words = f == 0 ? new String[] {"thumb", "finger1"} : f == 1 ? new String[] {"index", "finger2"} : f == 2 ? new String[] {"middle", "finger3"}
            : f == 3 ? new String[] {"ring", "finger4"} : new String[] {"pinky", "little", "finger5"};
        List<Integer> found = new ArrayList<>();
        for (int n : rig.order) {
            if (n == hand[side] || !descends(n, hand[side]) || found.size() == 3) {
                continue;
            }
            String name = rig.names[n].toLowerCase(Locale.ROOT);
            boolean match = false;
            for (String word : words) {
                match |= name.contains(word) && !name.contains("metacarpal");
            }
            if (match && (found.isEmpty() || descends(n, found.get(found.size() - 1)))) {
                found.add(n);
            }
        }
        for (int p = 0; p < found.size(); p++) {
            out[p] = found.get(p);
        }
        return out;
    }

    // The nodes from the upper arm's parent up to (not including) the spine's top or anything holding it, the spine's
    // side first.
    private int[] girdle(int upper, int top) {
        if (upper < 0 || top < 0) {
            return new int[0];
        }
        List<Integer> up = new ArrayList<>();
        for (int n = rig.parents[upper]; n >= 0 && !descends(top, n); n = rig.parents[n]) {
            up.add(n);
        }
        int[] out = new int[up.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = up.get(up.size() - 1 - i);
        }
        return out;
    }

    private static int[] withLow(int low, int[] rest) {
        int[] out = new int[rest.length + 1];
        out[0] = low;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    private int commonAncestor(int a, int b) {
        if (a < 0 || b < 0) {
            return -1;
        }
        for (int n = rig.parents[a]; n >= 0; n = rig.parents[n]) {
            if (descends(b, n)) {
                return n;
            }
        }
        return -1;
    }

    // The nodes strictly between low and high on high's path up, low's side first; none when high is not below low.
    private int[] between(int low, int high) {
        if (low < 0 || high < 0 || high == low || !descends(high, low)) {
            return new int[0];
        }
        int count = 0;
        for (int n = rig.parents[high]; n >= 0 && n != low; n = rig.parents[n]) {
            count++;
        }
        int[] out = new int[count];
        int i = count - 1;
        for (int n = rig.parents[high]; n >= 0 && n != low; n = rig.parents[n]) {
            out[i--] = n;
        }
        return out;
    }
}
