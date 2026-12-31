package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// What a human body allows, per joint, for the poses the AI or the user set and for look-at and reach (not for clips,
// which are trusted): limits read from a joint range table (the skeleton test's joint_ranges.json) as rows of
// {side, joint, motion, range_deg [min, max], bind_offset_deg, axes {bone: [x, y, z]}, note}. A row's angle is
// bind_offset + the turn of the bone about its axis, taken from its rotation relative to the rest pose by swing-twist
// (rel = local * rest^-1, axis in the parent's frame, as the table's convention says; a row whose axis is the bone's own
// +Y and whose note says so is a twist, rel = rest^-1 * local). A row spread over several bones ("spread", "split
// 50/50") gives each bone its share of the range; a row over several bones without that (the shoulder's swing shared
// with the clavicle) limits only its last bone, with the whole range. Of two rows with opposite axes (flexion and
// extension) the first is kept: their range covers both directions. Rows with more than one range (fingers) are left
// out. clamp turns a bone back into its range about each axis. Plain Java, no Android types.
final class NpcLimits {

    static final class Limit {
        final double[] axis;
        final double min;
        final double max;
        final double bind;
        final boolean own;

        Limit(double[] axis, double min, double max, double bind, boolean own) {
            this.axis = axis;
            this.min = min;
            this.max = max;
            this.bind = bind;
            this.own = own;
        }
    }

    private final List<List<Limit>> byNode;
    final int rows;

    private NpcLimits(List<List<Limit>> byNode, int rows) {
        this.byNode = byNode;
        this.rows = rows;
    }

    static NpcLimits none(GlbRig rig) {
        List<List<Limit>> empty = new ArrayList<>();
        for (int n = 0; n < rig.nodeCount(); n++) {
            empty.add(new ArrayList<>());
        }
        return new NpcLimits(empty, 0);
    }

    // The table's JSON text for this rig; IllegalArgumentException when it is not a joint range table.
    @SuppressWarnings("unchecked")
    static NpcLimits parse(GlbRig rig, String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map) || !(((Map<String, Object>) parsed).get("rows") instanceof List)) {
            throw new IllegalArgumentException("not a joint range table (no rows)");
        }
        NpcLimits limits = none(rig);
        int used = 0;
        for (Object item : (List<Object>) ((Map<String, Object>) parsed).get("rows")) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, Object> row = (Map<String, Object>) item;
            Object range = row.get("range_deg");
            Object axes = row.get("axes");
            if (!(range instanceof List) || ((List<Object>) range).size() != 2 || !(((List<Object>) range).get(0) instanceof Double)
                || !(((List<Object>) range).get(1) instanceof Double) || !(axes instanceof Map)) {
                continue;
            }
            double min = (Double) ((List<Object>) range).get(0);
            double max = (Double) ((List<Object>) range).get(1);
            double bind = row.get("bind_offset_deg") instanceof Double ? (Double) row.get("bind_offset_deg") : 0;
            String note = row.get("note") == null ? "" : String.valueOf(row.get("note")).toLowerCase(Locale.ROOT);
            Map<String, Object> bones = (Map<String, Object>) axes;
            boolean spread = note.contains("spread") || note.contains("split 50/50");
            List<String> names = new ArrayList<>(bones.keySet());
            if (!spread && names.size() > 1) {
                names = names.subList(names.size() - 1, names.size());
            }
            double share = spread ? 1.0 / names.size() : 1;
            boolean any = false;
            for (String name : names) {
                int node = rig.node(name);
                double[] axis = vector(bones.get(name));
                if (node < 0 || axis == null) {
                    continue;
                }
                boolean own = note.contains("own y") && Math.abs(axis[1]) > 0.999;
                if (limits.add(node, new Limit(axis, min * share, max * share, bind * share, own))) {
                    any = true;
                }
            }
            if (any) {
                used++;
            }
        }
        return new NpcLimits(limits.byNode, used);
    }

    private boolean add(int node, Limit limit) {
        for (Limit known : byNode.get(node)) {
            double dot = known.axis[0] * limit.axis[0] + known.axis[1] * limit.axis[1] + known.axis[2] * limit.axis[2];
            if (known.own == limit.own && (dot < -0.6 || dot > 0.999)) {
                return false;
            }
        }
        byNode.get(node).add(limit);
        return true;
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

    boolean limits(int node) {
        return node >= 0 && node < byNode.size() && !byNode.get(node).isEmpty();
    }

    List<Limit> of(int node) {
        return byNode.get(node);
    }

    static final int PASSES = 4;
    static final double TOLERANCE_DEG = 0.05;

    // The bone turned back into its range about each of its axes, a few passes (a turn about one axis can move the angle
    // about another). True when it had to be moved.
    boolean clamp(NpcPose pose, int node) {
        if (!limits(node)) {
            return false;
        }
        boolean moved = false;
        for (int pass = 0; pass < PASSES; pass++) {
            if (!clampOnce(pose, node)) {
                break;
            }
            moved = true;
        }
        return moved;
    }

    private boolean clampOnce(NpcPose pose, int node) {
        boolean moved = false;
        double[] rest = {pose.rig.restR[node * 4], pose.rig.restR[node * 4 + 1], pose.rig.restR[node * 4 + 2], pose.rig.restR[node * 4 + 3]};
        for (Limit limit : byNode.get(node)) {
            double[] q = pose.rotation(node);
            double[] rel = limit.own ? NpcPose.multiply(NpcPose.conjugate(rest), q) : NpcPose.multiply(q, NpcPose.conjugate(rest));
            double angle = limit.bind + twistDegrees(rel, limit.axis);
            double wanted = Math.max(limit.min, Math.min(limit.max, angle));
            if (Math.abs(wanted - angle) < TOLERANCE_DEG) {
                continue;
            }
            double[] fix = NpcPose.axisAngle(limit.axis, Math.toRadians(wanted - angle));
            double[] turned = limit.own ? NpcPose.multiply(q, fix) : NpcPose.multiply(fix, q);
            for (int i = 0; i < 4; i++) {
                pose.r[node * 4 + i] = (float) turned[i];
            }
            NpcPose.normalize(pose.r, node * 4);
            moved = true;
        }
        return moved;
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
