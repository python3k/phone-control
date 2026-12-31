package local.pcphone;

import java.util.Locale;

// Which node of a rig plays which humanoid role (the VRM humanoid bone list: hips, spine, chest, neck, head, upper arm,
// forearm, hand, thigh, shin, foot, toes), found by the names the common rigs use: MakeHuman (spine05, upperarm01.L,
// lowerleg01.L), Mixamo (mixamorig:LeftArm), Rigify (DEF-upper_arm.L), Unreal/Quaternius (upperarm_l, calf_l) and VRM
// (J_Bip_L_UpperArm, leftUpperArm). The spine between the hips and the neck is the chain of nodes between them, whatever
// its length. One job: name lookup by role; nothing here knows a model. Plain Java, no Android types.
final class NpcRoles {

    static final int LEFT = 0;
    static final int RIGHT = 1;

    final int hips;
    final int neck;
    final int head;
    // The nodes from the hips (exclusive) up to the neck (exclusive), lowest first.
    final int[] spine;
    final int[] upperArm = new int[2];
    final int[] forearm = new int[2];
    final int[] hand = new int[2];
    final int[] thigh = new int[2];
    final int[] shin = new int[2];
    final int[] foot = new int[2];
    final int[] toes = new int[2];

    private final GlbRig rig;

    private NpcRoles(GlbRig rig) {
        this.rig = rig;
        head = find("head", "mixamorig:head", "def-head", "j_bip_c_head", "head_jnt");
        neck = find("neck01", "neck", "mixamorig:neck", "def-neck", "neck_01", "j_bip_c_neck");
        for (int s = 0; s < 2; s++) {
            String[] w = s == LEFT ? new String[] {"l", "left", "Left"} : new String[] {"r", "right", "Right"};
            String x = w[0];
            String word = w[1];
            upperArm[s] = find("upperarm01." + x, "upperarm." + x, "upper_arm." + x, "def-upper_arm." + x, "mixamorig:" + word + "arm",
                "upperarm_" + x, word + "upperarm", "j_bip_" + x + "_upperarm", word + "arm");
            forearm[s] = find("lowerarm01." + x, "lowerarm." + x, "forearm." + x, "def-forearm." + x, "mixamorig:" + word + "forearm",
                "lowerarm_" + x, word + "lowerarm", "j_bip_" + x + "_lowerarm", word + "forearm");
            hand[s] = find("wrist." + x, "hand." + x, "def-hand." + x, "mixamorig:" + word + "hand", "hand_" + x, word + "hand", "j_bip_" + x + "_hand");
            thigh[s] = find("upperleg01." + x, "upperleg." + x, "thigh." + x, "def-thigh." + x, "mixamorig:" + word + "upleg", "thigh_" + x,
                word + "upperleg", "j_bip_" + x + "_upperleg", word + "upleg");
            shin[s] = find("lowerleg01." + x, "lowerleg." + x, "shin." + x, "def-shin." + x, "mixamorig:" + word + "leg", "calf_" + x,
                word + "lowerleg", "j_bip_" + x + "_lowerleg", word + "leg");
            foot[s] = find("foot." + x, "def-foot." + x, "mixamorig:" + word + "foot", "foot_" + x, word + "foot", "j_bip_" + x + "_foot");
            toes[s] = find("toe." + x, "def-toe." + x, "mixamorig:" + word + "toebase", "ball_" + x, word + "toes", "j_bip_" + x + "_toebase",
                "toe1-1." + x);
        }
        hips = commonAncestor(thigh[LEFT], neck);
        spine = between(hips, neck);
    }

    static NpcRoles of(GlbRig rig) {
        return new NpcRoles(rig);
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

    // A finger bone (no collision of its own, field practice): its name says so.
    boolean finger(int node) {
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

    private int find(String... candidates) {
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

    private int[] between(int low, int high) {
        if (low < 0 || high < 0) {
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
