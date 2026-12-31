package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// What a human body allows, per joint, for the poses the AI or the user set and for drags, look-at and reach (not for
// clips, which are trusted): limits read from a joint range table (the skeleton test's joint_ranges.json) as rows of
// {side, joint, motion, range_deg [min, max], bind_offset_deg, axes {bone: [x, y, z]}, note} plus its "rules".
// The table's axes are in each bone's own rest frame (Blender's pose-bone rotation, which the skeleton test turned:
// rom_pose.py), so a bone's turn from rest is rel = rest^-1 * local. That turn is split by swing-twist about the bone's
// twist axis (the axis of its twist or rotation row, such as the forearm's own +Y or the tilted spine's rotation axis;
// a row marked "twist": true names it whatever its direction, such as the foot's abduction about the shin; its own +Y
// without one) into a twist and a swing (the foot thus a ball joint: a cone of four rows and a twist):
//  - twist: rows along the twist axis give one signed range (none: no twist);
//  - swing: each other row gives directions across the twist axis with how far the bone may swing that way from rest
//    (max - bind along the row's axis; for the second row of a pair, such as extension after flexion, bind - min along
//    its own axis; a single row both ways). Between two neighbouring directions the limit is an ellipse through both,
//    so combined extremes (forward and out at once) are cut back as a whole; where neighbouring directions are
//    RAYS_ONLY_DEG or more apart (a hinge: only bend and straighten) the bone may only swing along them.
// A row over several bones gives each its share: the percentages in the note, else the table's split rule for exactly
// those bones (forearm 30/40/30, upper arm and thigh 50/50, spine and neck evenly), else evenly; the spine's and neck's
// per-bone shares together keep the whole chain within the row's range. A bone with single-bone rows of its own joint
// (the clavicle) takes no swing share of another joint's rows (the arm raise). Rows with one range per bone (fingers)
// give each bone its range; the index, ring and little finger, when the table lists the middle finger only, borrow its
// rows (by role). Once a table is read, a bone without any row is locked at its rest rotation (helper bones such as
// lowerleg02, the pelvis bones); without a table (none) every bone is free. The table may be a model's own (Riley's
// hand-measured one) or the generic humanoid profile built from the roles (NpcGenericProfile; NpcProfile merges them). The hamstring rule lowers the hip's flexion limit while the
// knee is straight; the arm-raise rule names how a raise of the upper arm is shared with the shoulder girdle (split).
// A bone that is already outside its limits when something takes it over (soften) is not snapped back: it keeps that
// excess, never more, shrinking as it comes back in (NpcSoftBounds). Plain Java, no Android types.
final class NpcLimits {

    static final double SWING_EPS_DEG = 1e-3;
    static final double RAYS_ONLY_DEG = 170;
    static final double SAME_WAY_DEG = 1;
    static final double TOLERANCE_DEG = 0.05;
    // A row whose axis is at least this close to the bone's own +Y (cosine) is its twist.
    static final double TWIST_AXIS_MIN = 0.8;

    // One direction a bone may swing, in its own rest frame, across its twist axis, and how far (degrees from rest).
    static final class Direction {
        final double[] axis;
        final double max;
        final double angle;

        Direction(double[] axis, double max, double angle) {
            this.axis = axis;
            this.max = max;
            this.angle = angle;
        }
    }

    // A bone's limits: free (no table), locked (no rows), or swing directions and a twist range.
    static final class Joint {
        final boolean free;
        final double[] along;
        final double[] e1;
        final double[] e2;
        final List<Direction> directions = new ArrayList<>();
        double twistMin;
        double twistMax;
        // The hamstring rule on a hip: the knee and its bend direction, the flexion direction here, the anatomical offsets.
        int knee = -1;
        double[] kneeAxis;
        double kneeBind;
        int flexion = -1;
        double flexionBind;
        double base = 80;
        double perKnee = 0.4;
        double cap = 125;
        // The cross-body rule on a shoulder (armSide: +1 the arm hangs to +x, -1 to -x, 0 no rule): how far (degrees) the
        // humerus may point past the trunk line towards the middle when flexed or extended enough, its direction in its own
        // frame, and its parent's rest turn in the world.
        int armSide;
        double crossMax;
        double[] bone;
        double[] parentRest;

        Joint(boolean free, double[] along) {
            this.free = free;
            this.along = along;
            double[] helper = Math.abs(along[0]) < 0.9 ? new double[] {1, 0, 0} : new double[] {0, 0, 1};
            this.e1 = NpcTestMotion.unit(NpcTestMotion.cross(helper, along));
            this.e2 = NpcTestMotion.cross(along, e1);
        }

        boolean locked() {
            return !free && directions.isEmpty() && twistMin == 0 && twistMax == 0;
        }
    }

    // A raw entry while reading: a swing direction (axis, hi = how far) or a twist range about the bone (lo, hi).
    private static final class Entry {
        final double[] axis;
        final double lo;
        final double hi;
        final boolean twist;

        Entry(double[] axis, double lo, double hi, boolean twist) {
            this.axis = axis;
            this.lo = lo;
            this.hi = hi;
            this.twist = twist;
        }
    }

    private final GlbRig rig;
    private final Joint[] joints;
    private final int[] hipOfKnee;
    private final int[] splitLead;
    private final Map<Integer, int[]> splitNodes = new LinkedHashMap<>();
    private final Map<Integer, double[]> splitShares = new LinkedHashMap<>();
    private final NpcSoftBounds soft;
    final int rows;

    private NpcLimits(GlbRig rig, Joint[] joints, int rows) {
        this.rig = rig;
        this.joints = joints;
        this.rows = rows;
        this.hipOfKnee = new int[joints.length];
        this.splitLead = new int[joints.length];
        this.soft = new NpcSoftBounds(joints.length);
        Arrays.fill(hipOfKnee, -1);
        Arrays.fill(splitLead, -1);
    }

    static NpcLimits none(GlbRig rig) {
        Joint[] joints = new Joint[rig.nodeCount()];
        for (int n = 0; n < joints.length; n++) {
            joints[n] = new Joint(true, new double[] {0, 1, 0});
        }
        return new NpcLimits(rig, joints, 0);
    }

    private static String stem(String bone) {
        String lower = bone.toLowerCase(Locale.ROOT);
        return lower.endsWith(".l") || lower.endsWith(".r") ? lower.substring(0, lower.length() - 2) : lower;
    }

    // The table's JSON text for this rig; IllegalArgumentException when it is not a joint range table.
    @SuppressWarnings("unchecked")
    static NpcLimits parse(GlbRig rig, String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("not a joint range table (no rows)");
        }
        return of(rig, (Map<String, Object>) parsed);
    }

    // A table already read (the generic profile builds one: NpcGenericProfile, NpcProfile); IllegalArgumentException
    // when it is not a joint range table. Besides the skeleton test's fields a table may give each bone's long axis in
    // its own frame ("along": {bone: [x, y, z]}, the twist axis unless a twist row names one), each row's shares per bone
    // ("shares": {bone: share}) and whether a row is the second of a pair ("second": true or false).
    @SuppressWarnings("unchecked")
    static NpcLimits of(GlbRig rig, Map<String, Object> table) {
        if (!(table.get("rows") instanceof List)) {
            throw new IllegalArgumentException("not a joint range table (no rows)");
        }
        List<Map<String, Object>> rules = new ArrayList<>();
        if (table.get("rules") instanceof List) {
            for (Object rule : (List<Object>) table.get("rules")) {
                if (rule instanceof Map) {
                    rules.add((Map<String, Object>) rule);
                }
            }
        }
        List<Map<String, Object>> rowList = new ArrayList<>();
        for (Object item : (List<Object>) table.get("rows")) {
            if (item instanceof Map && ((Map<String, Object>) item).get("axes") instanceof Map) {
                rowList.add((Map<String, Object>) item);
            }
        }
        int count = rig.nodeCount();
        double[][] along = new double[count][];
        double[] best = new double[count];
        for (int n = 0; n < count; n++) {
            along[n] = new double[] {0, 1, 0};
            best[n] = TWIST_AXIS_MIN;
        }
        if (table.get("along") instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) table.get("along")).entrySet()) {
                int node = rig.node(e.getKey());
                double[] axis = vector(e.getValue());
                if (node >= 0 && axis != null) {
                    along[node] = axis;
                }
            }
        }
        for (Map<String, Object> row : rowList) {
            if (!twistRow(row)) {
                continue;
            }
            for (Map.Entry<String, Object> e : ((Map<String, Object>) row.get("axes")).entrySet()) {
                int node = rig.node(e.getKey());
                double[] axis = vector(e.getValue());
                if (node >= 0 && axis != null && namedTwist(row)) {
                    best[node] = Double.MAX_VALUE;
                    along[node] = axis;
                } else if (node >= 0 && axis != null && Math.abs(axis[1]) > best[node]) {
                    best[node] = Math.abs(axis[1]);
                    along[node] = axis[1] > 0 ? axis : negate(axis);
                }
            }
        }
        Map<Integer, String> ownJoint = new LinkedHashMap<>();
        for (Map<String, Object> row : rowList) {
            Map<String, Object> axes = (Map<String, Object>) row.get("axes");
            if (axes.size() == 1) {
                int node = rig.node(axes.keySet().iterator().next());
                if (node >= 0) {
                    ownJoint.put(node, String.valueOf(row.get("joint")));
                }
            }
        }
        List<List<Entry>> entries = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            entries.add(new ArrayList<>());
        }
        int used = 0;
        boolean[] second = new boolean[rowList.size()];
        for (int r = 0; r < rowList.size(); r++) {
            Object marked = rowList.get(r).get("second");
            second[r] = marked instanceof Boolean ? (Boolean) marked : r > 0 && !second[r - 1] && pairs(rowList.get(r - 1), rowList.get(r));
        }
        for (int r = 0; r < rowList.size(); r++) {
            Map<String, Object> row = rowList.get(r);
            Object range = row.get("range_deg");
            if (!(range instanceof List) || ((List<Object>) range).isEmpty()) {
                continue;
            }
            Map<String, Object> firstRow = second[r] ? rowList.get(r - 1) : null;
            Map<String, Object> secondRow = r + 1 < rowList.size() && second[r + 1] ? rowList.get(r + 1) : null;
            List<Object> ranges = (List<Object>) range;
            boolean perBone = ranges.get(0) instanceof List;
            double bind = row.get("bind_offset_deg") instanceof Double ? (Double) row.get("bind_offset_deg") : 0;
            String note = row.get("note") == null ? "" : String.valueOf(row.get("note"));
            String joint = String.valueOf(row.get("joint"));
            Map<String, Object> bones = (Map<String, Object>) row.get("axes");
            List<String> names = new ArrayList<>(bones.keySet());
            Map<String, Double> shares = row.get("shares") instanceof Map ? given((Map<String, Object>) row.get("shares"), names) : shares(names, note, rules);
            boolean any = false;
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                int node = rig.node(name);
                double[] axis = vector(bones.get(name));
                double[] r2 = pair(perBone ? (i < ranges.size() ? ranges.get(i) : null) : range);
                if (node < 0 || axis == null || r2 == null) {
                    continue;
                }
                double min = r2[0];
                double max = r2[1];
                double share = perBone ? 1 : shares.containsKey(name) ? shares.get(name) : 1.0 / names.size();
                double alongDot = NpcIk.dot(axis, along[node]);
                if (twistRow(row) && Math.abs(alongDot) > 0.95) {
                    // A twist: the first row's signed range covers both ways; its pair's second adds nothing.
                    if (!second[r]) {
                        double lo = (min - bind) * share;
                        double hi = (max - bind) * share;
                        entries.get(node).add(alongDot > 0 ? new Entry(along[node], lo, hi, true) : new Entry(along[node], -hi, -lo, true));
                    }
                    any = true;
                    continue;
                }
                if (names.size() > 1 && ownJoint.containsKey(node) && !ownJoint.get(node).equals(joint)) {
                    continue;
                }
                if (second[r]) {
                    double[] firstAxis = vector(((Map<String, Object>) firstRow.get("axes")).get(name));
                    if (firstAxis == null || NpcIk.dot(firstAxis, axis) <= 0.999) {
                        entries.get(node).add(new Entry(axis, 0, (bind - min) * share, false));
                    }
                } else {
                    entries.get(node).add(new Entry(axis, 0, (max - bind) * share, false));
                    double[] otherAxis = secondRow == null ? null : vector(((Map<String, Object>) secondRow.get("axes")).get(name));
                    if (otherAxis == null || NpcIk.dot(otherAxis, axis) > 0.999) {
                        entries.get(node).add(new Entry(negate(axis), 0, (bind - min) * share, false));
                    }
                }
                any = true;
            }
            if (any) {
                used++;
            }
        }
        borrowFingers(rig, entries);
        Joint[] joints = new Joint[count];
        for (int n = 0; n < count; n++) {
            joints[n] = build(along[n], entries.get(n));
        }
        NpcLimits limits = new NpcLimits(rig, joints, used);
        limits.rules(rowList, rules);
        return limits;
    }

    // A row that turns bones about their length: a twist about the own +Y, a rotation (hip, shoulder, spine, neck) or
    // pronation, or a row marked "twist": true (the foot's abduction); not the ankle's inversion, which the table gives as
    // a single-bone swing about an oblique axis.
    private static boolean twistRow(Map<String, Object> row) {
        if (namedTwist(row)) {
            return true;
        }
        String motion = String.valueOf(row.get("motion")).toLowerCase(Locale.ROOT);
        String note = String.valueOf(row.get("note")).toLowerCase(Locale.ROOT);
        return note.contains("own y") || motion.contains("rotation") || motion.contains("pronation") || motion.contains("supination");
    }

    // The row names the bone's twist axis itself ("twist": true), whatever its direction.
    private static boolean namedTwist(Map<String, Object> row) {
        return Boolean.TRUE.equals(row.get("twist"));
    }

    // b is the second row of a pair started by a: same side, joint and range (flexion, then extension).
    private static boolean pairs(Map<String, Object> a, Map<String, Object> b) {
        return same(a.get("side"), b.get("side")) && same(a.get("joint"), b.get("joint")) && same(a.get("range_deg"), b.get("range_deg"));
    }

    private static final Pattern PERCENT = Pattern.compile("([A-Za-z0-9_.:-]+)\\s+(\\d+(?:\\.\\d+)?)%");

    // Each bone's share of a row: the note's percentages, else a split rule over exactly these bones, else evenly.
    @SuppressWarnings("unchecked")
    private static Map<String, Double> shares(List<String> names, String note, List<Map<String, Object>> rules) {
        Map<String, Double> out = new LinkedHashMap<>();
        Matcher m = PERCENT.matcher(note);
        Map<String, Double> percent = new LinkedHashMap<>();
        while (m.find()) {
            percent.put(m.group(1), Double.parseDouble(m.group(2)) / 100);
        }
        if (percent.keySet().containsAll(names)) {
            for (String name : names) {
                out.put(name, percent.get(name));
            }
            return out;
        }
        if (names.size() > 1) {
            for (Map<String, Object> rule : rules) {
                if (!(rule.get("bones") instanceof Map) || ((Map<String, Object>) rule.get("bones")).size() != names.size()) {
                    continue;
                }
                Map<String, Object> bones = (Map<String, Object>) rule.get("bones");
                boolean all = true;
                for (String name : names) {
                    all &= bones.get(stem(name)) instanceof Double;
                }
                if (all) {
                    for (String name : names) {
                        out.put(name, (Double) bones.get(stem(name)));
                    }
                    return out;
                }
            }
        }
        for (String name : names) {
            out.put(name, 1.0 / names.size());
        }
        return out;
    }

    // A row's own shares per bone (numbers only); bones it leaves out get none here (evenly, later).
    private static Map<String, Double> given(Map<String, Object> shares, List<String> names) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (String name : names) {
            if (shares.get(name) instanceof Double) {
                out.put(name, (Double) shares.get(name));
            }
        }
        return out;
    }

    // The index, ring and little finger's phalanges (by role, NpcRoles) without swing rows of their own borrow the
    // middle finger's (a table may list the middle finger only), carried from its rest frame into their own through the
    // rest pose's world turns (each phalanx sits turned differently, so the same numbers would bend the index finger
    // sideways).
    private static void borrowFingers(GlbRig rig, List<List<Entry>> entries) {
        NpcRoles roles = NpcRoles.of(rig);
        NpcPose rest = new NpcPose(rig);
        for (int s = 0; s < 2; s++) {
            for (int f : new int[] {1, 3, 4}) {
                for (int p = 0; p < 3; p++) {
                    borrow(rest, entries, roles.fingers[s][f][p], roles.fingers[s][2][p]);
                }
            }
        }
    }

    private static void borrow(NpcPose rest, List<List<Entry>> entries, int n, int model) {
        if (n < 0 || model < 0) {
            return;
        }
        // model frame -> world -> this finger's frame
        double[] carry = NpcPose.multiply(NpcPose.conjugate(rest.worldRotation(n)), rest.worldRotation(model));
        boolean hinged = false;
        for (Entry e : entries.get(n)) {
            hinged |= !e.twist && NpcIk.dot(e.axis, entries.get(model).isEmpty() ? e.axis : NpcPose.rotate(carry, entries.get(model).get(0).axis)) > 0.5;
        }
        if (hinged) {
            return;
        }
        for (Entry e : entries.get(model)) {
            if (!e.twist) {
                entries.get(n).add(new Entry(NpcPose.rotate(carry, e.axis), e.lo, e.hi, false));
            }
        }
    }

    private static Joint build(double[] along, List<Entry> list) {
        Joint joint = new Joint(false, along);
        List<Direction> directions = new ArrayList<>();
        for (Entry e : list) {
            if (e.twist) {
                joint.twistMin = Math.min(joint.twistMin, e.lo);
                joint.twistMax = Math.max(joint.twistMax, e.hi);
                continue;
            }
            double[] unit = NpcTestMotion.unit(NpcIk.minus(e.axis, scale(along, NpcIk.dot(e.axis, along))));
            if (unit == null) {
                continue;
            }
            double angle = Math.toDegrees(Math.atan2(NpcIk.dot(unit, joint.e2), NpcIk.dot(unit, joint.e1)));
            directions.add(new Direction(unit, Math.max(0, e.hi), angle < 0 ? angle + 360 : angle));
        }
        directions.sort((a, b) -> Double.compare(a.angle, b.angle));
        // Two rows the same way (a single row's other side and another row): the farther reach counts.
        for (Direction d : directions) {
            Direction last = joint.directions.isEmpty() ? null : joint.directions.get(joint.directions.size() - 1);
            if (last != null && d.angle - last.angle < SAME_WAY_DEG) {
                if (d.max > last.max) {
                    joint.directions.set(joint.directions.size() - 1, d);
                }
            } else {
                joint.directions.add(d);
            }
        }
        if (joint.directions.size() > 1) {
            Direction first = joint.directions.get(0);
            Direction last = joint.directions.get(joint.directions.size() - 1);
            if (first.angle + 360 - last.angle < SAME_WAY_DEG) {
                joint.directions.remove(joint.directions.size() - 1);
                if (last.max > first.max) {
                    joint.directions.set(0, last);
                }
            }
        }
        return joint;
    }

    // The cross-body rule (by role, from the table's shoulder rows; user-approved 2026-12-31): the humerus may point past
    // the trunk line towards the middle (anatomical adduction beyond 0) only when the arm is flexed forward (or extended
    // back) at least CROSS_FROM_DEG, fully from CROSS_FULL_DEG on, like the hamstring rule; hanging down it stops at the
    // trunk line, so it cannot swing straight into the ribs. Measured with the parent at rest (glTF: +y up, +z front),
    // as far as the adduction row's own range allows past the line. A table rule "shoulder_cross_body" may set from_deg
    // and full_deg.
    static final double CROSS_FROM_DEG = 25;
    static final double CROSS_FULL_DEG = 45;
    private double crossFrom = CROSS_FROM_DEG;
    private double crossFull = CROSS_FULL_DEG;

    @SuppressWarnings("unchecked")
    private void crossBody(List<Map<String, Object>> rowList, List<Map<String, Object>> rules) {
        for (Map<String, Object> rule : rules) {
            if ("shoulder_cross_body".equals(rule.get("rule"))) {
                crossFrom = rule.get("from_deg") instanceof Double ? (Double) rule.get("from_deg") : crossFrom;
                crossFull = rule.get("full_deg") instanceof Double ? (Double) rule.get("full_deg") : crossFull;
            }
        }
        NpcPose rest = new NpcPose(rig);
        float[] world = rig.worlds(rest, new float[rig.nodeCount() * 16]);
        for (Map<String, Object> row : rowList) {
            Map<String, Object> axes = (Map<String, Object>) row.get("axes");
            double[] range = pair(row.get("range_deg"));
            if (!"shoulder".equals(row.get("joint")) || !"adduction".equals(row.get("motion")) || axes.size() != 1 || range == null) {
                continue;
            }
            int node = rig.node(axes.keySet().iterator().next());
            int parent = node < 0 ? -1 : rig.parents[node];
            int child = -1;
            for (int n = 0; n < rig.nodeCount() && node >= 0; n++) {
                if (rig.parents[n] == node) {
                    child = n;
                    break;
                }
            }
            if (parent < 0 || child < 0 || joints[node].free) {
                continue;
            }
            double[] bone = NpcTestMotion.unit(new double[] {rig.restT[child * 3], rig.restT[child * 3 + 1], rig.restT[child * 3 + 2]});
            double x = NpcIk.position(world, child)[0] - NpcIk.position(world, node)[0];
            if (bone == null || Math.abs(x) < 1e-6) {
                continue;
            }
            Joint j = joints[node];
            j.armSide = x > 0 ? 1 : -1;
            j.crossMax = Math.max(0, -range[0]);
            j.bone = bone;
            j.parentRest = rest.worldRotation(parent);
        }
    }

    // The cross-body rule's share of crossMax allowed at this flexion (degrees, either way): 0 up to crossFrom, 1 from
    // crossFull, straight between.
    double crossShare(double flexion) {
        double f = Math.abs(flexion);
        return f <= crossFrom ? 0 : f >= crossFull ? 1 : (f - crossFrom) / (crossFull - crossFrom);
    }

    // The arm's direction with its parent at rest (world axes).
    private static double[] armDirection(Joint j, double[] q) {
        return NpcPose.rotate(j.parentRest, NpcPose.rotate(q, j.bone));
    }

    // {flexion forward from hanging down, degrees past the trunk line towards the middle} of a shoulder with the rule.
    double[] crossBody(NpcPose pose, int node) {
        Joint j = joints[node];
        double[] d = armDirection(j, pose.rotation(node));
        return new double[] {Math.toDegrees(Math.atan2(d[2], -d[1])), Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -j.armSide * d[0]))))};
    }

    // The degrees the shoulder lies past what the cross-body rule allows now (0 when within or no rule).
    private double crossBeyond(Joint j, double[] q) {
        if (j.armSide == 0) {
            return 0;
        }
        double[] d = armDirection(j, q);
        double flexion = Math.toDegrees(Math.atan2(d[2], -d[1]));
        double across = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -j.armSide * d[0]))));
        return Math.max(0, across - j.crossMax * crossShare(flexion));
    }

    // q turned outwards (about the axis across the arm and the side) by degrees, in the parent's rest frame.
    private static double[] crossTurn(Joint j, double[] q, double degrees) {
        double[] d = armDirection(j, q);
        double[] axis = NpcTestMotion.unit(NpcTestMotion.cross(d, new double[] {j.armSide, 0, 0}));
        if (axis == null) {
            return q;
        }
        double[] world = NpcPose.axisAngle(axis, Math.toRadians(degrees));
        double[] local = NpcPose.multiply(NpcPose.multiply(NpcPose.conjugate(j.parentRest), world), j.parentRest);
        return NpcPose.multiply(local, q);
    }

    // The hamstring coupling (per side: the hip's flexion row and the knee's row) and the arm-raise split.
    @SuppressWarnings("unchecked")
    private void rules(List<Map<String, Object>> rowList, List<Map<String, Object>> rules) {
        crossBody(rowList, rules);
        for (Map<String, Object> rule : rules) {
            String name = String.valueOf(rule.get("rule"));
            if (name.equals("hamstring_coupling")) {
                String formula = rule.get("hip_max_deg") instanceof Map ? String.valueOf(((Map<String, Object>) rule.get("hip_max_deg")).get("formula")) : "";
                Matcher m = Pattern.compile("min\\(\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*\\+\\s*([0-9.]+)").matcher(formula);
                double cap = 125;
                double base = 80;
                double perKnee = 0.4;
                if (m.find()) {
                    cap = Double.parseDouble(m.group(1));
                    base = Double.parseDouble(m.group(2));
                    perKnee = Double.parseDouble(m.group(3));
                }
                for (Map<String, Object> hipRow : rowList) {
                    Map<String, Object> hipAxes = (Map<String, Object>) hipRow.get("axes");
                    if (!"hip".equals(hipRow.get("joint")) || !"flexion".equals(hipRow.get("motion")) || hipAxes.size() != 1) {
                        continue;
                    }
                    String hipName = hipAxes.keySet().iterator().next();
                    int hip = rig.node(hipName);
                    for (Map<String, Object> kneeRow : rowList) {
                        Map<String, Object> kneeAxes = (Map<String, Object>) kneeRow.get("axes");
                        if (!"knee".equals(kneeRow.get("joint")) || !same(kneeRow.get("side"), hipRow.get("side")) || kneeAxes.size() != 1) {
                            continue;
                        }
                        String kneeName = kneeAxes.keySet().iterator().next();
                        int knee = rig.node(kneeName);
                        double[] flexAxis = vector(hipAxes.get(hipName));
                        double[] kneeAxis = vector(kneeAxes.get(kneeName));
                        if (hip < 0 || knee < 0 || flexAxis == null || kneeAxis == null) {
                            continue;
                        }
                        Joint j = joints[hip];
                        double[] flexAcross = NpcTestMotion.unit(NpcIk.minus(flexAxis, scale(j.along, NpcIk.dot(flexAxis, j.along))));
                        int best = -1;
                        double bestDot = 0.9;
                        for (int d = 0; flexAcross != null && d < j.directions.size(); d++) {
                            double dot = NpcIk.dot(j.directions.get(d).axis, flexAcross);
                            if (dot > bestDot) {
                                bestDot = dot;
                                best = d;
                            }
                        }
                        double[] kneeAcross = NpcTestMotion.unit(NpcIk.minus(kneeAxis, scale(joints[knee].along, NpcIk.dot(kneeAxis, joints[knee].along))));
                        if (best < 0 || kneeAcross == null) {
                            continue;
                        }
                        j.knee = knee;
                        j.kneeAxis = kneeAcross;
                        j.kneeBind = kneeRow.get("bind_offset_deg") instanceof Double ? (Double) kneeRow.get("bind_offset_deg") : 0;
                        j.flexion = best;
                        j.flexionBind = hipRow.get("bind_offset_deg") instanceof Double ? (Double) hipRow.get("bind_offset_deg") : 0;
                        j.base = base;
                        j.perKnee = perKnee;
                        j.cap = cap;
                        hipOfKnee[knee] = hip;
                        break;
                    }
                }
            } else if (name.equals("arm_raise_split") && rule.get("bones") instanceof Map) {
                Map<String, Object> bones = (Map<String, Object>) rule.get("bones");
                for (String side : new String[] {".L", ".R", ""}) {
                    List<Integer> nodes = new ArrayList<>();
                    List<Double> shares = new ArrayList<>();
                    int lead = -1;
                    double leadShare = -1;
                    for (Map.Entry<String, Object> e : bones.entrySet()) {
                        int node = rig.node(e.getKey() + side);
                        if (node < 0 || !(e.getValue() instanceof Double)) {
                            continue;
                        }
                        nodes.add(node);
                        shares.add((Double) e.getValue());
                        if ((Double) e.getValue() > leadShare) {
                            leadShare = (Double) e.getValue();
                            lead = node;
                        }
                    }
                    if (nodes.size() < 2) {
                        continue;
                    }
                    int[] n = new int[nodes.size()];
                    double[] s = new double[nodes.size()];
                    for (int i = 0; i < n.length; i++) {
                        n[i] = nodes.get(i);
                        s[i] = shares.get(i);
                        splitLead[n[i]] = lead;
                    }
                    splitNodes.put(lead, n);
                    splitShares.put(lead, s);
                }
            }
        }
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    @SuppressWarnings("unchecked")
    private static double[] pair(Object value) {
        if (!(value instanceof List) || ((List<Object>) value).size() != 2 || !(((List<Object>) value).get(0) instanceof Double)
            || !(((List<Object>) value).get(1) instanceof Double)) {
            return null;
        }
        return new double[] {(Double) ((List<Object>) value).get(0), (Double) ((List<Object>) value).get(1)};
    }

    @SuppressWarnings("unchecked")
    private static double[] vector(Object value) {
        if (!(value instanceof List) || ((List<Object>) value).size() != 3) {
            return null;
        }
        double[] v = new double[3];
        for (int i = 0; i < 3; i++) {
            Object x = ((List<Object>) value).get(i);
            if (!(x instanceof Double)) {
                return null;
            }
            v[i] = (Double) x;
        }
        double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (length < 1e-9) {
            return null;
        }
        return new double[] {v[0] / length, v[1] / length, v[2] / length};
    }

    private static double[] negate(double[] v) {
        return new double[] {-v[0], -v[1], -v[2]};
    }

    private static double[] add(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] scale(double[] v, double k) {
        return new double[] {v[0] * k, v[1] * k, v[2] * k};
    }

    // ---- questions ----

    // The bone is limited (a table is read; locked bones count too).
    boolean limits(int node) {
        return node >= 0 && node < joints.length && !joints[node].free;
    }

    // The bone may not turn at all (a table is read and it has no row).
    boolean fixed(int node) {
        return node >= 0 && node < joints.length && joints[node].locked();
    }

    // The bone may only twist about its own long axis (helper bones such as upperarm02).
    boolean twistOnly(int node) {
        return limits(node) && !fixed(node) && joints[node].directions.isEmpty();
    }

    Joint joint(int node) {
        return joints[node];
    }

    // The bone's joint type as its rows make it: free (no table), fixed, twist (only about its length), hinge (one bend
    // plane), ball (swing directions round, with or without a twist).
    String type(int node) {
        if (!limits(node)) {
            return "free";
        }
        if (fixed(node)) {
            return "fixed";
        }
        if (twistOnly(node)) {
            return "twist";
        }
        List<Direction> ds = joints[node].directions;
        boolean hinge = ds.size() <= 2;
        for (int i = 0; i < ds.size() && hinge; i++) {
            double gap = ds.size() == 1 ? 360 : (ds.get((i + 1) % ds.size()).angle - ds.get(i).angle + 360) % 360;
            hinge = gap >= RAYS_ONLY_DEG;
        }
        return hinge ? "hinge" : "ball";
    }

    // The arm-raise split: for its lead bone (the upper arm) the bones that share a raise and their shares; else null.
    int[] splitNodes(int lead) {
        return splitNodes.get(lead);
    }

    double[] splitShares(int lead) {
        return splitShares.get(lead);
    }

    // The lead bone whose raise this bone shares (the lead itself too), or -1.
    int splitLead(int node) {
        return node >= 0 && node < splitLead.length ? splitLead[node] : -1;
    }

    // {sx, sy, sz, twist}: the bone's swing from rest as a rotation vector in degrees (its own rest frame), its twist in degrees.
    double[] swingTwist(NpcPose pose, int node) {
        return swingTwist(pose.rotation(node), rest(node), joints[node].along);
    }

    private double[] rest(int node) {
        return new double[] {rig.restR[node * 4], rig.restR[node * 4 + 1], rig.restR[node * 4 + 2], rig.restR[node * 4 + 3]};
    }

    // rel = rest^-1 * q = swing * twist(along), in the bone's own rest frame.
    static double[] swingTwist(double[] q, double[] rest, double[] along) {
        double[] rel = NpcPose.multiply(NpcPose.conjugate(rest), q);
        if (rel[3] < 0) {
            rel = new double[] {-rel[0], -rel[1], -rel[2], -rel[3]};
        }
        double a = rel[0] * along[0] + rel[1] * along[1] + rel[2] * along[2];
        double tl = Math.sqrt(a * a + rel[3] * rel[3]);
        double[] twist = tl < 1e-9 ? new double[] {0, 0, 0, 1} : new double[] {along[0] * a / tl, along[1] * a / tl, along[2] * a / tl, rel[3] / tl};
        double twistDeg = twistDegrees(rel, along);
        double[] swing = NpcPose.multiply(rel, NpcPose.conjugate(twist));
        if (swing[3] < 0) {
            swing = new double[] {-swing[0], -swing[1], -swing[2], -swing[3]};
        }
        double sl = Math.sqrt(swing[0] * swing[0] + swing[1] * swing[1] + swing[2] * swing[2]);
        if (sl < 1e-12) {
            return new double[] {0, 0, 0, twistDeg};
        }
        double deg = Math.toDegrees(2 * Math.atan2(sl, swing[3]));
        return new double[] {swing[0] / sl * deg, swing[1] / sl * deg, swing[2] / sl * deg, twistDeg};
    }

    // The anatomical knee flexion (degrees) of a hip's knee, for the hamstring rule.
    double kneeFlexion(NpcPose pose, int hip) {
        Joint j = joints[hip];
        double[] st = swingTwist(pose, j.knee);
        return j.kneeBind + st[0] * j.kneeAxis[0] + st[1] * j.kneeAxis[1] + st[2] * j.kneeAxis[2];
    }

    // The knee of a hip with the hamstring rule, else -1.
    int kneeOf(int hip) {
        return hip >= 0 && hip < joints.length ? joints[hip].knee : -1;
    }

    // The hip's anatomical flexion in this pose (degrees, along its flexion row), whatever its limits; NaN without the rule.
    double hipFlexion(NpcPose pose, int hip) {
        Joint j = joints[hip];
        if (j.knee < 0) {
            return Double.NaN;
        }
        double[] st = swingTwist(pose, hip);
        double[] axis = j.directions.get(j.flexion).axis;
        return j.flexionBind + st[0] * axis[0] + st[1] * axis[1] + st[2] * axis[2];
    }

    // The knee flexion (anatomical degrees) the hamstring rule needs for this hip flexion: none below its base, up to
    // where the hip reaches its cap.
    double kneeNeeded(int hip, double hipFlexion) {
        Joint j = joints[hip];
        double hip2 = Math.min(j.cap, hipFlexion);
        return j.perKnee <= 0 ? 0 : Math.max(0, (hip2 - j.base) / j.perKnee);
    }

    // Bends the hip's knee further by degrees (about its flexion axis, in its rest frame), kept within its limits.
    void bendKnee(NpcPose pose, int hip, double degrees) {
        Joint j = joints[hip];
        if (j.knee < 0 || degrees <= 0) {
            return;
        }
        double[] rest = rest(j.knee);
        double[] turn = NpcPose.multiply(NpcPose.multiply(rest, NpcPose.axisAngle(j.kneeAxis, Math.toRadians(degrees))), NpcPose.conjugate(rest));
        write(pose, j.knee, NpcPose.multiply(turn, pose.rotation(j.knee)));
        clampOne(pose, j.knee, false);
    }

    // How far the bone may swing towards direction d now (the hamstring rule lowers a hip's flexion).
    private double maxOf(NpcPose pose, Joint joint, int node, int d) {
        double max = joint.directions.get(d).max;
        if (d == joint.flexion && joint.knee >= 0) {
            double allowed = Math.min(joint.cap, joint.base + joint.perKnee * kneeFlexion(pose, node)) - joint.flexionBind;
            max = Math.max(0, Math.min(max, allowed));
        }
        return max;
    }

    // The swing vector s (degrees, across the bone) brought within the directions' limits.
    private double[] limitSwing(NpcPose pose, int node, double[] s) {
        Joint joint = joints[node];
        double[] flat = NpcIk.minus(s, scale(joint.along, NpcIk.dot(s, joint.along)));
        List<Direction> ds = joint.directions;
        if (ds.isEmpty()) {
            return new double[] {0, 0, 0};
        }
        if (NpcIk.length(flat) < SWING_EPS_DEG) {
            return flat;
        }
        double sx = NpcIk.dot(flat, joint.e1);
        double sy = NpcIk.dot(flat, joint.e2);
        double phi = Math.toDegrees(Math.atan2(sy, sx));
        if (phi < 0) {
            phi += 360;
        }
        int b = 0;
        while (b < ds.size() && ds.get(b).angle <= phi) {
            b++;
        }
        int ia = (b - 1 + ds.size()) % ds.size();
        int ib = b % ds.size();
        Direction da = ds.get(ia);
        Direction db = ds.get(ib);
        double gap = ds.size() == 1 ? 360 : db.angle - da.angle;
        if (gap <= 0) {
            gap += 360;
        }
        double ma = maxOf(pose, joint, node, ia);
        double mb = maxOf(pose, joint, node, ib);
        if (gap < RAYS_ONLY_DEG && ma > 1e-6 && mb > 1e-6) {
            double ax = NpcIk.dot(da.axis, joint.e1);
            double ay = NpcIk.dot(da.axis, joint.e2);
            double bx = NpcIk.dot(db.axis, joint.e1);
            double by = NpcIk.dot(db.axis, joint.e2);
            double det = ax * by - ay * bx;
            if (Math.abs(det) > 1e-9) {
                double alpha = (sx * by - sy * bx) / det;
                double beta = (ax * sy - ay * sx) / det;
                double f = Math.sqrt((alpha / ma) * (alpha / ma) + (beta / mb) * (beta / mb));
                return f <= 1 ? flat : scale(flat, 1 / f);
            }
        }
        double pa = NpcIk.dot(flat, da.axis);
        double pb = NpcIk.dot(flat, db.axis);
        if (pa <= 0 && pb <= 0) {
            return new double[] {0, 0, 0};
        }
        return pa >= pb ? scale(da.axis, Math.min(pa, ma)) : scale(db.axis, Math.min(pb, mb));
    }

    // The bone turned back within its limits (a locked bone back to rest), or within the excess it was allowed when it
    // was taken over (soften), which shrinks as it comes back in. True when it had to be moved. A knee's hip is checked
    // again too (the hamstring rule depends on the knee).
    boolean clamp(NpcPose pose, int node) {
        if (!limits(node)) {
            return false;
        }
        boolean moved = clampOne(pose, node, false);
        if (hipOfKnee[node] >= 0) {
            clampOne(pose, hipOfKnee[node], false);
        }
        return moved;
    }

    // The bone turned back within the table's limits themselves, whatever it was allowed (soften), and without changing
    // those allowances: for a lock or a saved pose taken from a clip that lies outside (they last, so they keep only
    // what a body can do). True when it had to be moved.
    boolean clampStrict(NpcPose pose, int node) {
        if (!limits(node)) {
            return false;
        }
        boolean moved = clampOne(pose, node, true);
        if (hipOfKnee[node] >= 0) {
            clampOne(pose, hipOfKnee[node], true);
        }
        return moved;
    }

    // Something (a grab, pose, reach or look-at) takes the bone over in this pose: whatever it lies beyond its limits now
    // stays allowed, no more, and only shrinks from here (NpcSoftBounds); the same for the bones that share its limits
    // (the shoulder girdle of an upper arm, the hip of a knee).
    void soften(NpcPose pose, int node) {
        if (!limits(node)) {
            return;
        }
        int[] group = splitNodes(node);
        if (group == null) {
            group = new int[] {node};
        }
        for (int n : group) {
            softenOne(pose, n);
        }
        if (hipOfKnee[node] >= 0) {
            softenOne(pose, hipOfKnee[node]);
        }
    }

    private void softenOne(NpcPose pose, int node) {
        Joint joint = joints[node];
        double[] rest = rest(node);
        double[] q = pose.rotation(node);
        if (joint.locked()) {
            soft.start(node, fromRest(rest, q), 0, 0);
            return;
        }
        double[] st = swingTwist(q, rest, joint.along);
        double[] s = {st[0], st[1], st[2]};
        soft.start(node, NpcIk.length(NpcIk.minus(s, limitSwing(pose, node, s))), joint.twistMin - st[3], st[3] - joint.twistMax);
        soft.startRule(node, crossBeyond(joint, q));
    }

    // Degrees q is turned from rest.
    private static double fromRest(double[] rest, double[] q) {
        double[] off = NpcPose.multiply(NpcPose.conjugate(rest), q);
        double sin = Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]);
        return Math.toDegrees(2 * Math.atan2(sin, Math.abs(off[3])));
    }

    private boolean clampOne(NpcPose pose, int node, boolean strict) {
        Joint joint = joints[node];
        double[] rest = rest(node);
        double[] q = pose.rotation(node);
        if (joint.locked()) {
            double off = fromRest(rest, q);
            double allowed = strict ? 0 : soft.allowed(node, NpcSoftBounds.SWING);
            if (!strict) {
                soft.settle(node, NpcSoftBounds.SWING, off);
            }
            if (off < allowed + TOLERANCE_DEG) {
                return false;
            }
            double[] rel = NpcPose.multiply(NpcPose.conjugate(rest), q);
            double[] axis = NpcTestMotion.unit(new double[] {rel[0], rel[1], rel[2]});
            write(pose, node, axis == null || allowed <= 0 ? rest
                : NpcPose.multiply(rest, NpcPose.axisAngle(rel[3] < 0 ? negate(axis) : axis, Math.toRadians(allowed))));
            return true;
        }
        double[] st = swingTwist(q, rest, joint.along);
        double[] s = {st[0], st[1], st[2]};
        double low = joint.twistMin - (strict ? 0 : soft.allowed(node, NpcSoftBounds.TWIST_LOW));
        double high = joint.twistMax + (strict ? 0 : soft.allowed(node, NpcSoftBounds.TWIST_HIGH));
        double twist = Math.max(low, Math.min(high, st[3]));
        double[] within = limitSwing(pose, node, s);
        double[] out = NpcIk.minus(s, within);
        double beyond = NpcIk.length(out);
        double allowed = strict ? 0 : soft.allowed(node, NpcSoftBounds.SWING);
        double[] limited = beyond <= allowed ? s : add(within, scale(out, allowed / beyond));
        if (!strict) {
            soft.settle(node, NpcSoftBounds.TWIST_LOW, joint.twistMin - twist);
            soft.settle(node, NpcSoftBounds.TWIST_HIGH, twist - joint.twistMax);
            soft.settle(node, NpcSoftBounds.SWING, Math.min(beyond, allowed));
        }
        boolean moved = false;
        if (Math.abs(twist - st[3]) >= TOLERANCE_DEG || NpcIk.length(NpcIk.minus(limited, s)) >= TOLERANCE_DEG) {
            double size = NpcIk.length(limited);
            double[] swing = size < 1e-9 ? new double[] {0, 0, 0, 1} : NpcPose.axisAngle(scale(limited, 1 / size), Math.toRadians(size));
            write(pose, node, NpcPose.multiply(rest, NpcPose.multiply(swing, NpcPose.axisAngle(joint.along, Math.toRadians(twist)))));
            moved = true;
        }
        return clampCross(pose, node, strict) || moved;
    }

    // The cross-body rule on a shoulder, within what it was allowed when taken over (soften) unless strict.
    private boolean clampCross(NpcPose pose, int node, boolean strict) {
        Joint joint = joints[node];
        if (joint.armSide == 0) {
            return false;
        }
        double[] q = pose.rotation(node);
        double beyond = crossBeyond(joint, q);
        double allowed = strict ? 0 : soft.allowed(node, NpcSoftBounds.RULE);
        if (!strict) {
            soft.settle(node, NpcSoftBounds.RULE, beyond);
        }
        if (beyond <= allowed + TOLERANCE_DEG) {
            return false;
        }
        write(pose, node, crossTurn(joint, q, beyond - allowed));
        return true;
    }

    private static void write(NpcPose pose, int node, double[] q) {
        for (int i = 0; i < 4; i++) {
            pose.r[node * 4 + i] = (float) q[i];
        }
        NpcPose.normalize(pose.r, node * 4);
    }

    // The angle (degrees, -180 to 180) of the twist of q about a unit axis (swing-twist decomposition).
    static double twistDegrees(double[] q, double[] axis) {
        double along = q[0] * axis[0] + q[1] * axis[1] + q[2] * axis[2];
        double degrees = Math.toDegrees(2 * Math.atan2(along, q[3]));
        while (degrees > 180) {
            degrees -= 360;
        }
        while (degrees < -180) {
            degrees += 360;
        }
        return degrees;
    }
}
