package local.pcphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Pose corrective morph targets driven by joint angles every frame (glTF has no drivers), from a driver table (the
// skeleton test's corrective_drivers.json): {drivers: [{morph, input, curve_deg_to_weight [[deg, weight], ...]}]}, the
// curve linear and clamped at its ends. Inputs:
//   swing_about_axis {bone, axis_local [x, y, z], bind_offset_deg}: bind_offset + the twist about the axis of the bone's
//     rotation relative to its rest in its own rest frame (rel = rest^-1 * local, as Blender's pose bones and NpcLimits);
//   angle_between_axes {a: [bone, "+Y"], b: [bone, "-Y"]}: the angle in the model between two bones' own axes.
// Drivers naming a morph or bone the figure does not have are left out (skipped counts them). Plain Java.
final class NpcCorrectives implements NpcPlayer.Driver {

    private static final class Driver {
        final int morph;
        final boolean swing;
        final int bone;
        final double[] axis;
        final double bind;
        final int boneB;
        final double[] axisA;
        final double[] axisB;
        final double[][] curve;

        Driver(int morph, boolean swing, int bone, double[] axis, double bind, int boneB, double[] axisA, double[] axisB, double[][] curve) {
            this.morph = morph;
            this.swing = swing;
            this.bone = bone;
            this.axis = axis;
            this.bind = bind;
            this.boneB = boneB;
            this.axisA = axisA;
            this.axisB = axisB;
            this.curve = curve;
        }
    }

    private final List<Driver> drivers;
    final int skipped;

    private NpcCorrectives(List<Driver> drivers, int skipped) {
        this.drivers = drivers;
        this.skipped = skipped;
    }

    int count() {
        return drivers.size();
    }

    // The morphs these drivers set.
    boolean drives(int morph) {
        for (Driver driver : drivers) {
            if (driver.morph == morph) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    static NpcCorrectives parse(GlbRig rig, String json) {
        Object parsed = JsonText.parse(json.trim());
        if (!(parsed instanceof Map) || !(((Map<String, Object>) parsed).get("drivers") instanceof List)) {
            throw new IllegalArgumentException("not a corrective driver table (no drivers)");
        }
        List<Driver> drivers = new ArrayList<>();
        int skipped = 0;
        for (Object item : (List<Object>) ((Map<String, Object>) parsed).get("drivers")) {
            Driver driver = item instanceof Map ? driver(rig, (Map<String, Object>) item) : null;
            if (driver == null) {
                skipped++;
            } else {
                drivers.add(driver);
            }
        }
        return new NpcCorrectives(drivers, skipped);
    }

    @SuppressWarnings("unchecked")
    private static Driver driver(GlbRig rig, Map<String, Object> item) {
        int morph = morph(rig, String.valueOf(item.get("morph")));
        Object input = item.get("input");
        double[][] curve = curve(item.get("curve_deg_to_weight"));
        if (morph < 0 || !(input instanceof Map) || curve == null) {
            return null;
        }
        Map<String, Object> in = (Map<String, Object>) input;
        String type = String.valueOf(in.get("type"));
        if ("swing_about_axis".equals(type)) {
            int bone = rig.node(String.valueOf(in.get("bone")));
            double[] axis = unit(in.get("axis_local"));
            double bind = in.get("bind_offset_deg") instanceof Double ? (Double) in.get("bind_offset_deg") : 0;
            return bone < 0 || axis == null ? null : new Driver(morph, true, bone, axis, bind, -1, null, null, curve);
        }
        if ("angle_between_axes".equals(type) && in.get("a") instanceof List && in.get("b") instanceof List) {
            List<Object> a = (List<Object>) in.get("a");
            List<Object> b = (List<Object>) in.get("b");
            if (a.size() != 2 || b.size() != 2) {
                return null;
            }
            int boneA = rig.node(String.valueOf(a.get(0)));
            int boneB = rig.node(String.valueOf(b.get(0)));
            double[] axisA = ownAxis(String.valueOf(a.get(1)));
            double[] axisB = ownAxis(String.valueOf(b.get(1)));
            return boneA < 0 || boneB < 0 || axisA == null || axisB == null ? null : new Driver(morph, false, boneA, null, 0, boneB, axisA, axisB, curve);
        }
        return null;
    }

    private static int morph(GlbRig rig, String name) {
        for (int m = 0; m < rig.morphs.size(); m++) {
            if (rig.morphs.get(m).name.equals(name)) {
                return m;
            }
        }
        return -1;
    }

    // "+X", "-Y", ... as a unit vector.
    static double[] ownAxis(String text) {
        String t = text.trim().toUpperCase(Locale.ROOT);
        if (t.length() != 2 || (t.charAt(0) != '+' && t.charAt(0) != '-')) {
            return null;
        }
        double sign = t.charAt(0) == '-' ? -1 : 1;
        switch (t.charAt(1)) {
            case 'X':
                return new double[] {sign, 0, 0};
            case 'Y':
                return new double[] {0, sign, 0};
            case 'Z':
                return new double[] {0, 0, sign};
            default:
                return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static double[][] curve(Object value) {
        if (!(value instanceof List) || ((List<Object>) value).isEmpty()) {
            return null;
        }
        List<Object> points = (List<Object>) value;
        double[][] curve = new double[points.size()][];
        for (int i = 0; i < curve.length; i++) {
            Object point = points.get(i);
            if (!(point instanceof List) || ((List<Object>) point).size() != 2) {
                return null;
            }
            Object x = ((List<Object>) point).get(0);
            Object y = ((List<Object>) point).get(1);
            if (!(x instanceof Double) || !(y instanceof Double)) {
                return null;
            }
            curve[i] = new double[] {(Double) x, (Double) y};
            if (i > 0 && curve[i][0] < curve[i - 1][0]) {
                return null;
            }
        }
        return curve;
    }

    @SuppressWarnings("unchecked")
    private static double[] unit(Object value) {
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
        return NpcTestMotion.unit(v);
    }

    // Linear between the points, held at the ends.
    static double weight(double[][] curve, double degrees) {
        if (degrees <= curve[0][0]) {
            return curve[0][1];
        }
        for (int i = 1; i < curve.length; i++) {
            if (degrees <= curve[i][0]) {
                double span = curve[i][0] - curve[i - 1][0];
                double s = span > 0 ? (degrees - curve[i - 1][0]) / span : 1;
                return curve[i - 1][1] + (curve[i][1] - curve[i - 1][1]) * s;
            }
        }
        return curve[curve.length - 1][1];
    }

    // The input angle of one driver, degrees.
    private static double angle(Driver driver, NpcPose pose, float[] world) {
        if (driver.swing) {
            GlbRig rig = pose.rig;
            int n = driver.bone;
            double[] rest = {rig.restR[n * 4], rig.restR[n * 4 + 1], rig.restR[n * 4 + 2], rig.restR[n * 4 + 3]};
            double[] rel = NpcPose.multiply(NpcPose.conjugate(rest), pose.rotation(n));
            return driver.bind + NpcLimits.twistDegrees(rel, driver.axis);
        }
        double[] a = direction(world, driver.bone, driver.axisA);
        double[] b = direction(world, driver.boneB, driver.axisB);
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
    }

    // A bone's own axis in the model (its world matrix's columns), unit length.
    static double[] direction(float[] world, int node, double[] own) {
        int o = node * 16;
        double[] d = new double[3];
        for (int row = 0; row < 3; row++) {
            d[row] = world[o + row] * own[0] + world[o + 4 + row] * own[1] + world[o + 8 + row] * own[2];
        }
        double[] u = NpcTestMotion.unit(d);
        return u == null ? new double[] {0, 1, 0} : u;
    }

    @Override
    public void drive(NpcPose pose, float[] world) {
        for (Driver driver : drivers) {
            pose.weights[driver.morph] = (float) weight(driver.curve, angle(driver, pose, world));
        }
    }
}
