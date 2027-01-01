package local.pcphone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The joint table of any humanoid rig, made from its roles (NpcRoles) and rest pose (NpcRestFrame) with the generic
// ranges (NpcJointRanges), in the schema of the skeleton test's joint_ranges.json that NpcLimits reads: rows of {side,
// joint, motion, range_deg, bind_offset_deg, axes {bone: axis in its own rest frame}, shares {bone: share}, second,
// twist} plus "along" (each role bone's long axis in its own frame, the twist axis) and the "rules" (hamstring
// coupling, arm-raise split, cross-body arm). Axes come from the motion: a bone pointing along ref whose far end moves
// towards m turns about ref x m (hinges: the plane the limb bends in at rest; twists: the bone itself, signed so +
// is internal rotation, pronation, toes out); bind offsets are the rest pose's own anatomical angles measured at the
// joint centres (arm and leg raise, elbow and knee bend; the trunk, wrist, ankle, fingers and toes count as neutral).
// Bones without a role get no row (NpcLimits locks them: the pelvis, helper and face bones), twist bones only their
// share of their limb's twist. One job: build the table. Plain Java, no Android types.
final class NpcGenericProfile {

    static final double BENT_DEG = 10;

    private final GlbRig rig;
    private final NpcRoles roles;
    private final NpcRestFrame frame;
    private final NpcHandFrame[] hands = new NpcHandFrame[2];
    private final List<Object> rows = new ArrayList<>();
    private final List<Object> rules = new ArrayList<>();
    private final Map<String, Object> along = new LinkedHashMap<>();

    private NpcGenericProfile(GlbRig rig, NpcRoles roles) {
        this.rig = rig;
        this.roles = roles;
        this.frame = new NpcRestFrame(rig, roles);
    }

    // The table for a humanoid rig, null when the rig is not one (NpcRoles.humanoid).
    static Map<String, Object> table(GlbRig rig, NpcRoles roles) {
        if (!roles.humanoid()) {
            return null;
        }
        return new NpcGenericProfile(rig, roles).build();
    }

    private Map<String, Object> build() {
        trunk();
        for (int s = 0; s < 2; s++) {
            arm(s);
            hand(s);
            leg(s);
        }
        jaw();
        rules.add(rule("hamstring_coupling", "hip_max_deg", map("formula", "min(" + NpcJointRanges.HAMSTRING_CAP + ", " + NpcJointRanges.HAMSTRING_BASE
            + " + " + NpcJointRanges.HAMSTRING_PER_KNEE + " * knee_flexion_deg)")));
        Map<String, Object> cross = rule("shoulder_cross_body", null, null);
        cross.put("from_deg", NpcLimits.CROSS_FROM_DEG);
        cross.put("full_deg", NpcLimits.CROSS_FULL_DEG);
        rules.add(cross);
        Map<String, Object> table = new LinkedHashMap<>();
        table.put("rig", "generic humanoid profile (by role)");
        table.put("rows", rows);
        table.put("rules", rules);
        table.put("along", along);
        return table;
    }

    // ---- the parts ----

    private void trunk() {
        int[] spine = roles.spine;
        for (int i = 0; i < spine.length; i++) {
            longAxis(spine[i], i + 1 < spine.length ? spine[i + 1] : roles.neck, frame.up);
        }
        double[] bendForward = frame.left;
        double[] bendSide = NpcRestFrame.scale(frame.front, -1);
        swing("C", "spine", "flexion", NpcJointRanges.SPINE_FLEXION, 0, spine, bendForward, null, false);
        swing("C", "spine", "lateral_bend", NpcJointRanges.SPINE_LATERAL, 0, spine, bendSide, null, false);
        twist("C", "spine", "rotation", NpcJointRanges.SPINE_ROTATION, spine, worldTwist(spine, frame.up), null);
        int[] neck = new int[roles.neckChain.length + 1];
        System.arraycopy(roles.neckChain, 0, neck, 0, roles.neckChain.length);
        neck[neck.length - 1] = roles.head;
        for (int i = 0; i < neck.length; i++) {
            longAxis(neck[i], i + 1 < neck.length ? neck[i + 1] : -1, frame.up);
        }
        swing("C", "neck", "flexion", NpcJointRanges.NECK_FLEXION, 0, neck, bendForward, null, false);
        swing("C", "neck", "lateral_tilt", NpcJointRanges.NECK_LATERAL, 0, neck, bendSide, null, false);
        twist("C", "neck", "rotation", NpcJointRanges.NECK_ROTATION, neck, worldTwist(neck, frame.up), null);
    }

    private void arm(int s) {
        String side = side(s);
        double sign = s == NpcRoles.LEFT ? 1 : -1;
        double[] down = NpcRestFrame.scale(frame.up, -1);
        double[] lateral = frame.lateral(s);
        int upper = roles.upperArm[s];
        int fore = roles.forearm[s];
        int hand = roles.hand[s];
        int[] girdle = roles.girdle[s];
        if (girdle.length > 0) {
            int clavicle = girdle[0];
            double[] d = frame.direction(clavicle, girdle.length > 1 ? girdle[1] : upper);
            for (int i = 0; i < girdle.length; i++) {
                longAxis(girdle[i], i + 1 < girdle.length ? girdle[i + 1] : upper, lateral);
            }
            if (d != null) {
                swing(side, "clavicle", "elevation", NpcJointRanges.GIRDLE_ELEVATION, 0, new int[] {clavicle}, cross(d, frame.up), null, false);
                swing(side, "clavicle", "protraction", NpcJointRanges.GIRDLE_PROTRACTION, 0, new int[] {clavicle}, cross(d, frame.front), null, false);
            }
        }
        int[] upperTwist = roles.twistBones(upper, fore);
        longAxis(upper, upperTwist.length > 0 ? upperTwist[0] : fore, down);
        chainAxes(upperTwist, fore);
        double[] arm = frame.direction(upper, fore);
        int[] raise = append(girdle, upper);
        Map<Integer, Double> raiseShares = raiseShares(girdle, upper);
        double flexionBind = angle(arm, frame.front, down);
        double abductionBind = angle(arm, lateral, down);
        double[] flex = cross(down, frame.front);
        double[] abduct = cross(down, lateral);
        swing(side, "shoulder", "flexion", NpcJointRanges.SHOULDER_FLEXION, flexionBind, raise, flex, raiseShares, false);
        swing(side, "shoulder", "extension", NpcJointRanges.SHOULDER_FLEXION, flexionBind, new int[] {upper}, NpcRestFrame.scale(flex, -1), null, true);
        swing(side, "shoulder", "abduction", NpcJointRanges.SHOULDER_ABDUCTION, abductionBind, raise, abduct, raiseShares, false);
        swing(side, "shoulder", "adduction", NpcJointRanges.SHOULDER_ABDUCTION, abductionBind, new int[] {upper}, NpcRestFrame.scale(abduct, -1), null, true);
        int[] rotating = append(new int[] {upper}, upperTwist);
        twist(side, "shoulder", "internal_rotation", NpcJointRanges.SHOULDER_ROTATION, rotating, ownTwist(rotating, sign), null);
        Map<String, Object> split = rule("arm_raise_split", null, null);
        Map<String, Object> bones = new LinkedHashMap<>();
        for (int n : raise) {
            bones.put(rig.names[n], raiseShares.get(n));
        }
        split.put("bones", bones);
        rules.add(split);
        double[] lower = frame.direction(fore, hand);
        int[] foreTwist = roles.twistBones(fore, hand);
        longAxis(fore, foreTwist.length > 0 ? foreTwist[0] : hand, lower == null ? down : lower);
        chainAxes(foreTwist, hand);
        double[][] hinge = elbow(arm, lower);
        if (hinge != null) {
            swing(side, "elbow", "flexion", NpcJointRanges.ELBOW_FLEXION, hinge[1][0], new int[] {fore}, hinge[0], null, false);
        }
        hands[s] = new NpcHandFrame(roles, frame, s);
        longAxisWorld(hand, hands[s].along);
        int[] pronating = append(append(new int[] {fore}, foreTwist), hand);
        Map<Integer, Double> shares = new LinkedHashMap<>();
        double ends = foreTwist.length == 0 ? 0.5 : NpcJointRanges.TWIST_FOREARM;
        shares.put(fore, ends);
        for (int n : foreTwist) {
            shares.put(n, NpcJointRanges.TWIST_FOREARM_HELPERS / foreTwist.length);
        }
        shares.put(hand, foreTwist.length == 0 ? 0.5 : NpcJointRanges.TWIST_HAND);
        twist(side, "forearm", "pronation", NpcJointRanges.FOREARM_PRONATION, pronating, ownTwist(pronating, sign), shares);
    }

    private void hand(int s) {
        String side = side(s);
        int hand = roles.hand[s];
        int[][] fingers = roles.fingers[s];
        NpcHandFrame shape = hands[s];
        swing(side, "wrist", "flexion", NpcJointRanges.WRIST_FLEXION, 0, new int[] {hand}, cross(shape.along, shape.palm), null, false);
        swing(side, "wrist", "radial_deviation", NpcJointRanges.WRIST_RADIAL, 0, new int[] {hand}, cross(shape.along, shape.thumbSide), null, false);
        for (int f = 0; f < 5; f++) {
            for (int p = 0; p < 3; p++) {
                int n = fingers[f][p];
                if (n < 0) {
                    break;
                }
                longAxisWorld(n, shape.direction[f][p]);
                double[][] range = f == 0 ? NpcJointRanges.THUMB_FLEXION : NpcJointRanges.FINGER_FLEXION;
                if (shape.curl[f][p] != null) {
                    swing(side, f == 0 ? "thumb" : "fingers", "flexion_" + p, range[p], 0, new int[] {n}, shape.curl[f][p], null, false);
                }
                if (p == 0 && shape.spread[f] != null) {
                    if (f == 0) {
                        swing(side, "thumb", "abduction", NpcJointRanges.THUMB_ABDUCTION, 0, new int[] {n}, shape.spread[f], null, false);
                    } else {
                        swing(side, "fingers", "abduction", NpcJointRanges.FINGER_SPREAD, 0, new int[] {n}, shape.spread[f], null, false);
                    }
                }
            }
        }
    }

    private void leg(int s) {
        String side = side(s);
        double sign = s == NpcRoles.LEFT ? 1 : -1;
        double[] down = NpcRestFrame.scale(frame.up, -1);
        double[] lateral = frame.lateral(s);
        int thigh = roles.thigh[s];
        int shin = roles.shin[s];
        int foot = roles.foot[s];
        int toes = roles.toes[s];
        int[] thighTwist = roles.twistBones(thigh, shin);
        longAxis(thigh, thighTwist.length > 0 ? thighTwist[0] : shin, down);
        chainAxes(thighTwist, shin);
        double[] leg = frame.direction(thigh, shin);
        double[] flex = cross(down, frame.front);
        double[] abduct = cross(down, lateral);
        double flexionBind = angle(leg, frame.front, down);
        double abductionBind = angle(leg, lateral, down);
        swing(side, "hip", "flexion", NpcJointRanges.HIP_FLEXION, flexionBind, new int[] {thigh}, flex, null, false);
        swing(side, "hip", "extension", NpcJointRanges.HIP_FLEXION, flexionBind, new int[] {thigh}, NpcRestFrame.scale(flex, -1), null, true);
        swing(side, "hip", "abduction", NpcJointRanges.HIP_ABDUCTION, abductionBind, new int[] {thigh}, abduct, null, false);
        swing(side, "hip", "adduction", NpcJointRanges.HIP_ABDUCTION, abductionBind, new int[] {thigh}, NpcRestFrame.scale(abduct, -1), null, true);
        int[] rotating = append(new int[] {thigh}, thighTwist);
        twist(side, "hip", "rotation", NpcJointRanges.HIP_ROTATION, rotating, ownTwist(rotating, sign), null);
        double[] lower = frame.direction(shin, foot);
        int[] shinTwist = roles.twistBones(shin, foot);
        longAxis(shin, shinTwist.length > 0 ? shinTwist[0] : foot, lower == null ? down : lower);
        double[][] hinge = hinge(leg, lower, lower == null ? null : cross(lower, NpcRestFrame.scale(frame.front, -1)));
        if (hinge != null) {
            swing(side, "knee", "flexion", NpcJointRanges.KNEE_FLEXION, hinge[1][0], new int[] {shin}, hinge[0], null, false);
        }
        double[] forward = toes >= 0 ? frame.direction(foot, toes) : null;
        if (forward == null) {
            forward = frame.front;
        }
        longAxisWorld(foot, forward);
        double[] dorsi = cross(forward, frame.up);
        if (dorsi != null) {
            swing(side, "ankle", "dorsiflexion", NpcJointRanges.ANKLE_DORSIFLEXION, 0, new int[] {foot}, dorsi, null, false);
        }
        swing(side, "ankle", "inversion", NpcJointRanges.ANKLE_INVERSION, 0, new int[] {foot}, cross(frame.up, lateral), null, false);
        double[] shinUp = frame.direction(foot, shin);
        double[] toesOut = NpcTestMotion.cross(frame.front, lateral);
        if (shinUp != null) {
            double[] axis = NpcIk.dot(shinUp, toesOut) >= 0 ? shinUp : NpcRestFrame.scale(shinUp, -1);
            Map<String, Object> axes = new LinkedHashMap<>();
            axes.put(rig.names[foot], list(frame.local(foot, axis)));
            Map<String, Object> row = row(side, "ankle", "abduction", NpcJointRanges.ANKLE_ABDUCTION, 0, axes, null, false);
            row.put("twist", true);
            rows.add(row);
        }
        if (toes >= 0) {
            // The toes' role and, on rigs with one bone per toe, its siblings on the foot (as NpcToeGroup finds them): each
            // a hinge about its own bend-up axis with the whole range (share 1: the toes sit side by side, not in a chain),
            // so no toe is locked at rest.
            List<Integer> group = new ArrayList<>();
            group.add(toes);
            for (int n = 0; n < rig.nodeCount(); n++) {
                if (n != toes && rig.parents[n] == foot && rig.parents[toes] == foot
                        && rig.names[n].toLowerCase(java.util.Locale.ROOT).contains("toe")) {
                    group.add(n);
                }
            }
            Map<String, Object> axes = new LinkedHashMap<>();
            Map<String, Object> shares = new LinkedHashMap<>();
            for (int n : group) {
                int tip = child(n);
                double[] d = tip >= 0 ? frame.direction(n, tip) : null;
                d = d == null ? forward : d;
                longAxisWorld(n, d);
                double[] up = cross(d, frame.up);
                if (up != null) {
                    axes.put(rig.names[n], list(frame.local(n, up)));
                    shares.put(rig.names[n], 1.0);
                }
            }
            if (!axes.isEmpty()) {
                rows.add(row(side, "toes", "extension", NpcJointRanges.TOES_EXTENSION, 0, axes, shares, false));
            }
        }
    }

    private void jaw() {
        if (roles.jaw < 0) {
            return;
        }
        swing("C", "jaw", "open", NpcJointRanges.JAW_OPEN, 0, new int[] {roles.jaw}, frame.left, null, false);
        swing("C", "jaw", "lateral", NpcJointRanges.JAW_LATERAL, 0, new int[] {roles.jaw}, frame.up, null, false);
    }

    // ---- geometry ----

    // {axis, {bind}} of an elbow: it folds the forearm forward. An arm at rest points a little outwards below the elbow (the
    // carrying angle, 5 to 15 degrees); taken for the bend it made the elbow fold sideways (user, 2027-01-01). Only an arm
    // modelled clearly bent shows its own hinge.
    private double[][] elbow(double[] arm, double[] lower) {
        if (arm == null || lower == null) {
            return null;
        }
        double[] forward = cross(lower, frame.front);
        if (forward == null || Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(arm, lower))))) > CARRYING_DEG) {
            return hinge(arm, lower, forward);
        }
        double off = NpcIk.dot(arm, forward);
        double[] inPlane = NpcTestMotion.unit(new double[] {arm[0] - forward[0] * off, arm[1] - forward[1] * off, arm[2] - forward[2] * off});
        double bend = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, NpcIk.dot(NpcTestMotion.cross(inPlane, lower), forward)))));
        return new double[][] {forward, {bend}};
    }

    static final double CARRYING_DEG = 20;

    // {axis, {bind}} of a hinge between an upper and a lower segment: the plane they bend in at rest when bent more than
    // BENT_DEG (signed by fallback, the way the joint bends when straight), else fallback; null without directions.
    private static double[][] hinge(double[] upper, double[] lower, double[] fallback) {
        if (upper == null || lower == null || fallback == null) {
            return null;
        }
        double bend = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, NpcIk.dot(upper, lower)))));
        double[] plane = NpcTestMotion.unit(NpcTestMotion.cross(upper, lower));
        if (plane == null) {
            return new double[][] {fallback, {0}};
        }
        double way = NpcIk.dot(plane, fallback) >= 0 ? 1 : -1;
        return new double[][] {bend > BENT_DEG ? NpcRestFrame.scale(plane, way) : fallback, {way * bend}};
    }

    // The anatomical angle (degrees) of direction d from the neutral (down) towards the motion's direction.
    private static double angle(double[] d, double[] towards, double[] neutral) {
        return d == null ? 0 : Math.toDegrees(Math.atan2(NpcIk.dot(d, towards), NpcIk.dot(d, neutral)));
    }

    private static double[] cross(double[] a, double[] b) {
        return NpcTestMotion.unit(NpcTestMotion.cross(a, b));
    }

    // Each bone's long axis in its own frame (towards the next joint), the bone's twist axis signed by sign.
    private Map<Integer, double[]> ownTwist(int[] bones, double sign) {
        Map<Integer, double[]> out = new LinkedHashMap<>();
        for (int n : bones) {
            double[] a = vector(along.get(rig.names[n]));
            out.put(n, NpcRestFrame.scale(a == null ? new double[] {0, 1, 0} : a, sign));
        }
        return out;
    }

    // A world axis in each bone's own frame.
    private Map<Integer, double[]> worldTwist(int[] bones, double[] axis) {
        Map<Integer, double[]> out = new LinkedHashMap<>();
        for (int n : bones) {
            out.put(n, frame.local(n, axis));
        }
        return out;
    }

    // The long axis of a bone: towards the next joint, else the given world direction.
    private void longAxis(int node, int next, double[] fallback) {
        double[] d = frame.direction(node, next);
        longAxisWorld(node, d == null ? fallback : d);
    }

    private void longAxisWorld(int node, double[] worldDirection) {
        if (node >= 0 && worldDirection != null) {
            along.put(rig.names[node], list(frame.local(node, worldDirection)));
        }
    }

    // The twist bones of a limb segment, each pointing to the next, the last to end.
    private void chainAxes(int[] bones, int end) {
        for (int i = 0; i < bones.length; i++) {
            longAxis(bones[i], i + 1 < bones.length ? bones[i + 1] : end, null);
        }
    }

    // ---- rows ----

    // A swing row: every bone turns about the same world axis (in its own frame), each its share (evenly without).
    private void swing(String side, String joint, String motion, double[] range, double bind, int[] bones, double[] worldAxis, Map<Integer, Double> shares,
                       boolean second) {
        if (worldAxis == null || bones.length == 0) {
            return;
        }
        Map<String, Object> axes = new LinkedHashMap<>();
        for (int n : bones) {
            axes.put(rig.names[n], list(frame.local(n, worldAxis)));
        }
        rows.add(row(side, joint, motion, range, bind, axes, shareMap(bones, shares), second));
    }

    // A twist row: each bone about its own axis, each its share (evenly without).
    private void twist(String side, String joint, String motion, double[] range, int[] bones, Map<Integer, double[]> axesByNode, Map<Integer, Double> shares) {
        Map<String, Object> axes = new LinkedHashMap<>();
        for (int n : bones) {
            axes.put(rig.names[n], list(axesByNode.get(n)));
        }
        Map<String, Object> row = row(side, joint, motion, range, 0, axes, shareMap(bones, shares), false);
        row.put("twist", true);
        rows.add(row);
    }

    private Map<String, Object> shareMap(int[] bones, Map<Integer, Double> shares) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int n : bones) {
            out.put(rig.names[n], shares != null && shares.containsKey(n) ? shares.get(n) : 1.0 / bones.length);
        }
        return out;
    }

    private static Map<String, Object> row(String side, String joint, String motion, double[] range, double bind, Map<String, Object> axes,
                                           Map<String, Object> shares, boolean second) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("side", side);
        row.put("joint", joint);
        row.put("motion", motion);
        List<Object> r = new ArrayList<>();
        r.add(range[0]);
        r.add(range[1]);
        row.put("range_deg", r);
        row.put("bind_offset_deg", bind);
        row.put("axes", axes);
        if (shares != null) {
            row.put("shares", shares);
        }
        row.put("second", second);
        return row;
    }

    private Map<Integer, Double> raiseShares(int[] girdle, int upper) {
        Map<Integer, Double> out = new LinkedHashMap<>();
        if (girdle.length == 0) {
            out.put(upper, 1.0);
            return out;
        }
        if (girdle.length == 1) {
            out.put(girdle[0], NpcJointRanges.RAISE_CLAVICLE + NpcJointRanges.RAISE_GIRDLE_REST);
        } else {
            out.put(girdle[0], NpcJointRanges.RAISE_CLAVICLE);
            for (int i = 1; i < girdle.length; i++) {
                out.put(girdle[i], NpcJointRanges.RAISE_GIRDLE_REST / (girdle.length - 1));
            }
        }
        out.put(upper, NpcJointRanges.RAISE_UPPER_ARM);
        return out;
    }

    private static Map<String, Object> rule(String name, String key, Object value) {
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("rule", name);
        if (key != null) {
            rule.put(key, value);
        }
        return rule;
    }

    private static Map<String, Object> map(String key, Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(key, value);
        return out;
    }

    private static String side(int s) {
        return s == NpcRoles.LEFT ? "L" : "R";
    }

    private int child(int node) {
        for (int n = 0; n < rig.nodeCount(); n++) {
            if (rig.parents[n] == node) {
                return n;
            }
        }
        return -1;
    }

    private static int[] append(int[] a, int... b) {
        int[] out = new int[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static List<Object> list(double[] v) {
        List<Object> out = new ArrayList<>();
        for (double x : v) {
            out.add(x);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static double[] vector(Object value) {
        if (!(value instanceof List)) {
            return null;
        }
        List<Object> l = (List<Object>) value;
        return new double[] {(Double) l.get(0), (Double) l.get(1), (Double) l.get(2)};
    }
}
