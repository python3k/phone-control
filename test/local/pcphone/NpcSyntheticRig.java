package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// A humanoid skeleton made in code for the checks (no downloads): an A-pose figure 1.75 high facing +z (its left +x),
// named as Mixamo names its bones (each bone's own +Y along it, a roll of its own) or as VRM does (every rest rotation
// the identity, so a bone's own axes say nothing about its direction), with a skin of rings round each limb and the
// trunk so the body's capsules can be fitted (NpcBodyFit). Optionally renamed to meaningless names, for the role map.
final class NpcSyntheticRig {

    static final String MIXAMO = "mixamo";
    static final String VRM = "vrm";
    static final String UNKNOWN = "unknown";

    final GlbRig rig;
    final float[] positions;
    final int[][] groups;
    // The style's names by VRM role (for the role map of the unknown style).
    final java.util.Map<String, String> roleNames = new java.util.LinkedHashMap<>();

    private final List<String> names = new ArrayList<>();
    private final List<Integer> parents = new ArrayList<>();
    private final List<double[]> points = new ArrayList<>();
    private final List<Double> radii = new ArrayList<>();
    private final List<Integer> main = new ArrayList<>();
    private final String style;

    private NpcSyntheticRig(String style) {
        this.style = style;
        int root = add("Armature", "", -1, 0, 0, 0, 0);
        int hips = add("Hips", "hips", root, 0, 0.95, 0, 0.13);
        int spine = add("Spine", "spine", hips, 0, 1.05, 0, 0.12);
        int chest = add("Spine1", "chest", spine, 0, 1.18, 0, 0.13);
        int upper = add("Spine2", "upperChest", chest, 0, 1.32, 0.0, 0.13);
        int neck = add("Neck", "neck", upper, 0, 1.48, 0.005, 0.05);
        int head = add("Head", "head", neck, 0, 1.58, 0.01, 0.09);
        add("HeadTop_End", "", head, 0, 1.75, 0.01, 0);
        for (int s = 0; s < 2; s++) {
            double x = s == 0 ? 1 : -1;
            String side = s == 0 ? "Left" : "Right";
            String vrmSide = s == 0 ? "left" : "right";
            int shoulder = add(side + "Shoulder", vrmSide + "Shoulder", upper, 0.03 * x, 1.42, 0, 0.04);
            int arm = add(side + "Arm", vrmSide + "UpperArm", shoulder, 0.17 * x, 1.42, 0, 0.045);
            int fore = add(side + "ForeArm", vrmSide + "LowerArm", arm, 0.368 * x, 1.222, -0.01, 0.035);
            int hand = add(side + "Hand", vrmSide + "Hand", fore, 0.545 * x, 1.045, 0.02, 0.03);
            double[] along = {0.6 * x, -0.8, 0};
            String[] fingers = {"Thumb", "Index", "Middle", "Ring", "Pinky"};
            String[] vrmFingers = {"Thumb", "Index", "Middle", "Ring", "Little"};
            double[] offsets = {0.03, 0.02, 0, -0.015, -0.03};
            for (int f = 0; f < 5; f++) {
                int parent = hand;
                double bx = 0.545 * x + along[0] * (f == 0 ? 0.02 : 0.08);
                double by = 1.045 + along[1] * (f == 0 ? 0.02 : 0.08);
                double bz = 0.02 + offsets[f];
                for (int p = 1; p <= 4; p++) {
                    double k = (p - 1) * 0.03;
                    double fz = f == 0 ? bz + k * 0.6 : bz;
                    String vrmName = p == 4 ? "" : vrmSide + vrmFingers[f] + (f == 0 ? NpcRoles.THUMB_PHALANGES[p - 1] : NpcRoles.PHALANGES[p - 1]);
                    parent = add(side + "Hand" + fingers[f] + p, vrmName, parent, bx + along[0] * k, by + along[1] * k, fz, 0);
                }
            }
            int thigh = add(side + "UpLeg", vrmSide + "UpperLeg", hips, 0.09 * x, 0.92, 0, 0.07);
            int shin = add(side + "Leg", vrmSide + "LowerLeg", thigh, 0.09 * x, 0.50, 0.01, 0.05);
            int foot = add(side + "Foot", vrmSide + "Foot", shin, 0.09 * x, 0.08, -0.01, 0.04);
            int toes = add(side + "ToeBase", vrmSide + "Toes", foot, 0.09 * x, 0.01, 0.13, 0.03);
            add(side + "Toe_End", "", toes, 0.09 * x, 0.01, 0.2, 0);
        }
        rig = build();
        float[][] skin = skin();
        positions = skin[0];
        int vertices = positions.length / 3;
        int[] triangles = new int[(vertices / 3) * 3];
        for (int i = 0; i < triangles.length; i++) {
            triangles[i] = i;
        }
        groups = new int[][] {triangles};
    }

    static NpcSyntheticRig of(String style) {
        return new NpcSyntheticRig(style);
    }

    private String name(String base, String vrmName, int index) {
        switch (style) {
            case MIXAMO:
                return "mixamorig:" + base;
            case VRM:
                return vrmName.isEmpty() ? base + "_end" : vrmName;
            default:
                return "Bone." + String.format(java.util.Locale.ROOT, "%03d", index);
        }
    }

    private int add(String base, String vrmName, int parent, double x, double y, double z, double radius) {
        int index = names.size();
        String name = name(base, vrmName, index);
        names.add(name);
        parents.add(parent);
        main.add(-1);
        if (parent >= 0 && (main.get(parent) < 0 || base.equals("LeftHandMiddle1") || base.equals("RightHandMiddle1"))) {
            main.set(parent, index);
        }
        points.add(new double[] {x, y, z});
        radii.add(radius);
        if (!vrmName.isEmpty()) {
            roleNames.put(vrmName, name);
        }
        return index;
    }

    // The bone's main child: the first one added (the next spine or limb bone), the middle finger for a hand; else -1.
    private int child(int n) {
        return n < main.size() ? main.get(n) : -1;
    }

    private GlbRig build() {
        int count = names.size();
        double[][] world = new double[count][];
        for (int n = 0; n < count; n++) {
            world[n] = new double[] {0, 0, 0, 1};
            if (!style.equals(VRM) && n > 0) {
                int c = child(n);
                double[] d = c < 0 ? null : NpcTestMotion.unit(NpcIk.minus(points.get(c), points.get(n)));
                if (d == null) {
                    world[n] = world[parents.get(n)].clone();
                } else {
                    world[n] = frame(d, n);
                }
            }
        }
        float[] t = new float[count * 3];
        float[] r = new float[count * 4];
        float[] sc = new float[count * 3];
        for (int n = 0; n < count; n++) {
            int p = parents.get(n);
            double[] parentTurn = p < 0 ? new double[] {0, 0, 0, 1} : world[p];
            double[] offset = p < 0 ? points.get(n) : NpcIk.minus(points.get(n), points.get(p));
            double[] localT = NpcPose.rotate(NpcPose.conjugate(parentTurn), offset);
            double[] localR = NpcPose.multiply(NpcPose.conjugate(parentTurn), world[n]);
            for (int i = 0; i < 3; i++) {
                t[n * 3 + i] = (float) localT[i];
                sc[n * 3 + i] = 1;
            }
            for (int i = 0; i < 4; i++) {
                r[n * 4 + i] = (float) localR[i];
            }
        }
        int[] parentArray = new int[count];
        int[] palette = new int[count];
        for (int n = 0; n < count; n++) {
            parentArray[n] = parents.get(n);
            palette[n] = n;
        }
        int[] none = new int[count];
        Arrays.fill(none, -1);
        float[] identity = new float[count * 16];
        for (int n = 0; n < count; n++) {
            for (int i = 0; i < 16; i += 5) {
                identity[n * 16 + i] = 1;
            }
        }
        String[] nameArray = names.toArray(new String[0]);
        GlbRig first = new GlbRig(nameArray, parentArray, t, r, sc, new float[count][], palette, identity, null, count, new short[4], new float[] {1, 0, 0, 0},
            null, Collections.<GlbRig.Morph>emptyList(), new float[0], none, new int[count], Collections.<GlbClip>emptyList());
        float[] rest = first.worlds(new NpcPose(first), new float[count * 16]);
        float[] inverse = new float[count * 16];
        for (int n = 0; n < count; n++) {
            System.arraycopy(GlbRig.invert(rest, n * 16), 0, inverse, n * 16, 16);
        }
        float[][] skin = skinWeights();
        return new GlbRig(nameArray, parentArray, t, r, sc, new float[count][], palette, inverse, null, count, toShorts(skin[1]), skin[2], null,
            Collections.<GlbRig.Morph>emptyList(), new float[0], none, new int[count], Collections.<GlbClip>emptyList());
    }

    // A turn whose +Y is d, with a roll of its own per bone (so no two bones share their side axes).
    private static double[] frame(double[] d, int n) {
        double[] ref = Math.abs(d[2]) < 0.9 ? new double[] {0, 0, 1} : new double[] {1, 0, 0};
        double[] x = NpcTestMotion.unit(NpcTestMotion.cross(d, ref));
        double roll = Math.toRadians((n * 37) % 90 - 45);
        double[] z = NpcTestMotion.cross(x, d);
        double[] x2 = {x[0] * Math.cos(roll) + z[0] * Math.sin(roll), x[1] * Math.cos(roll) + z[1] * Math.sin(roll), x[2] * Math.cos(roll) + z[2] * Math.sin(roll)};
        double[] z2 = NpcTestMotion.cross(x2, d);
        return fromAxes(x2, d, z2);
    }

    private static double[] fromAxes(double[] x, double[] y, double[] z) {
        double m00 = x[0], m01 = y[0], m02 = z[0];
        double m10 = x[1], m11 = y[1], m12 = z[1];
        double m20 = x[2], m21 = y[2], m22 = z[2];
        double trace = m00 + m11 + m22;
        double qx, qy, qz, qw;
        if (trace > 0) {
            double s = Math.sqrt(trace + 1) * 2;
            qw = s / 4;
            qx = (m21 - m12) / s;
            qy = (m02 - m20) / s;
            qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1 + m00 - m11 - m22) * 2;
            qw = (m21 - m12) / s;
            qx = s / 4;
            qy = (m01 + m10) / s;
            qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1 + m11 - m00 - m22) * 2;
            qw = (m02 - m20) / s;
            qx = (m01 + m10) / s;
            qy = s / 4;
            qz = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1 + m22 - m00 - m11) * 2;
            qw = (m10 - m01) / s;
            qx = (m02 + m20) / s;
            qy = (m12 + m21) / s;
            qz = s / 4;
        }
        double l = Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        return new double[] {qx / l, qy / l, qz / l, qw / l};
    }

    private float[][] skinCache;

    // {positions, joints, weights}: rings of 10 points at 6 heights along each bone with a radius, all on that bone; the
    // trunk's rings wider across than deep.
    private float[][] skinWeights() {
        if (skinCache != null) {
            return skinCache;
        }
        List<float[]> pos = new ArrayList<>();
        List<Integer> joint = new ArrayList<>();
        for (int n = 0; n < names.size(); n++) {
            int c = child(n);
            double radius = radii.get(n);
            if (c < 0 || radius <= 0) {
                continue;
            }
            double[] a = points.get(n);
            double[] b = points.get(c);
            double[] d = NpcTestMotion.unit(NpcIk.minus(b, a));
            double[] ref = Math.abs(d[2]) < 0.9 ? new double[] {0, 0, 1} : new double[] {1, 0, 0};
            double[] u = NpcTestMotion.unit(NpcTestMotion.cross(d, ref));
            double[] v = NpcTestMotion.cross(d, u);
            boolean trunk = n <= 4;
            for (int k = 0; k < 6; k++) {
                double f = (k + 0.5) / 6;
                for (int i = 0; i < 10; i++) {
                    double ang = 2 * Math.PI * i / 10;
                    double cu = Math.cos(ang) * radius * (trunk ? 1.3 : 1);
                    double cv = Math.sin(ang) * radius * (trunk ? 0.8 : 1);
                    pos.add(new float[] {(float) (a[0] + (b[0] - a[0]) * f + u[0] * cu + v[0] * cv), (float) (a[1] + (b[1] - a[1]) * f + u[1] * cu + v[1] * cv),
                        (float) (a[2] + (b[2] - a[2]) * f + u[2] * cu + v[2] * cv)});
                    joint.add(n);
                }
            }
        }
        float[] positionsOut = new float[pos.size() * 3];
        float[] joints = new float[pos.size() * 4];
        float[] weights = new float[pos.size() * 4];
        for (int i = 0; i < pos.size(); i++) {
            System.arraycopy(pos.get(i), 0, positionsOut, i * 3, 3);
            joints[i * 4] = joint.get(i);
            weights[i * 4] = 1;
        }
        skinCache = new float[][] {positionsOut, joints, weights};
        return skinCache;
    }

    private float[][] skin() {
        return skinWeights();
    }

    private static short[] toShorts(float[] values) {
        short[] out = new short[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (short) values[i];
        }
        return out;
    }
}
