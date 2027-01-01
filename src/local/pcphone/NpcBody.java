package local.pcphone;

import java.util.ArrayList;
import java.util.List;

// The room a humanoid body takes, as capsules (a segment with a radius) per role: pelvis, abdomen, chest, neck, head,
// and per side upper arm, forearm, hand, thigh, shin and foot; a wide part (the trunk, a flat hand or foot) is two
// capsules side by side. Each end of a capsule rides on one node (a point in that node's own frame), so the capsules
// follow any pose. The sizes come from the model's skin (NpcBodyFit), slightly inside it, so parts can touch. Which
// capsules may collide (pairs): not those of neighbouring parts (a joint joins them: the trunk's parts among
// themselves, pelvis and thigh, thigh and shin, upper arm and forearm, and so on); a pair that overlaps in the rest
// pose near a joint (the upper arm against the chest at the shoulder) checks the part below from where it is clear
// (trim). One job: where the capsules are; the pushing apart is NpcCollisions'. Plain Java, no Android types.
final class NpcBody {

    static final int PELVIS = 0;
    static final int ABDOMEN = 1;
    static final int CHEST = 2;
    static final int NECK = 3;
    static final int HEAD = 4;
    static final int UPPER_ARM = 5;
    static final int FOREARM = 6;
    static final int HAND = 7;
    static final int THIGH = 8;
    static final int SHIN = 9;
    static final int FOOT = 10;
    static final String[] ROLE_NAMES = {"pelvis", "abdomen", "chest", "neck", "head", "upper arm", "forearm", "hand", "thigh", "shin", "foot"};

    // One capsule: role, side (NpcRoles.LEFT, RIGHT, or -1 in the middle), its ends (node and point in that node's frame)
    // and radius (glTF units).
    static final class Capsule {
        final int role;
        final int side;
        final int nodeA;
        final double[] localA;
        final int nodeB;
        final double[] localB;
        final double radius;

        Capsule(int role, int side, int nodeA, double[] localA, int nodeB, double[] localB, double radius) {
            this.role = role;
            this.side = side;
            this.nodeA = nodeA;
            this.localA = localA;
            this.nodeB = nodeB;
            this.localB = localB;
            this.radius = radius;
        }

        String name() {
            return ROLE_NAMES[role] + (side == NpcRoles.LEFT ? ".L" : side == NpcRoles.RIGHT ? ".R" : "");
        }

        boolean trunk() {
            return role == PELVIS || role == ABDOMEN || role == CHEST;
        }
    }

    // Two capsules that may collide; each may be checked from a share of its length on (0: from its first end).
    static final class Pair {
        final int a;
        final int b;
        final double trimA;
        final double trimB;

        Pair(int a, int b, double trimA, double trimB) {
            this.a = a;
            this.b = b;
            this.trimA = trimA;
            this.trimB = trimB;
        }
    }

    final List<Capsule> capsules;
    // The head's outline for touches only (NpcPoseGestures), measured on all its skin and hair; it never collides.
    List<Capsule> touchHead = new java.util.ArrayList<>();
    final List<Pair> pairs;
    // Scratch for overlap (one thread: the animator's).
    private final double[] st = new double[2];

    NpcBody(List<Capsule> capsules, List<Pair> pairs) {
        this.capsules = capsules;
        this.pairs = pairs;
    }

    // No body known (a rig that is not a humanoid, or no skin): nothing collides.
    static NpcBody none() {
        return new NpcBody(new ArrayList<Capsule>(), new ArrayList<Pair>());
    }

    boolean empty() {
        return capsules.isEmpty();
    }

    // Parts joined by one joint (or both in the trunk): never a pair.
    static boolean neighbours(Capsule x, Capsule y) {
        if (x.role == y.role && x.side == y.side) {
            return true;
        }
        boolean xt = x.trunk() || x.role == NECK;
        boolean yt = y.trunk() || y.role == NECK;
        if (xt && yt) {
            return true;
        }
        return joined(x, y) || joined(y, x);
    }

    // child hangs from parent by one joint.
    private static boolean joined(Capsule child, Capsule parent) {
        boolean sameSide = child.side == parent.side;
        switch (child.role) {
            case HEAD:
                return parent.role == NECK;
            case FOREARM:
                return sameSide && parent.role == UPPER_ARM;
            case HAND:
                return sameSide && parent.role == FOREARM;
            case THIGH:
                return parent.role == PELVIS;
            case SHIN:
                return sameSide && parent.role == THIGH;
            case FOOT:
                return sameSide && parent.role == SHIN;
            default:
                return false;
        }
    }

    // Every capsule's ends in the world for these node matrices (16 per node, column-major): 6 numbers per capsule.
    void place(float[] world, double[] ends) {
        for (int i = 0; i < capsules.size(); i++) {
            Capsule c = capsules.get(i);
            point(world, c.nodeA, c.localA, ends, i * 6);
            point(world, c.nodeB, c.localB, ends, i * 6 + 3);
        }
    }

    static void point(float[] world, int node, double[] local, double[] out, int at) {
        int m = node * 16;
        double x = local[0];
        double y = local[1];
        double z = local[2];
        out[at] = world[m] * x + world[m + 4] * y + world[m + 8] * z + world[m + 12];
        out[at + 1] = world[m + 1] * x + world[m + 5] * y + world[m + 9] * z + world[m + 13];
        out[at + 2] = world[m + 2] * x + world[m + 6] * y + world[m + 10] * z + world[m + 14];
    }

    // How deep the pair's capsules overlap (glTF units, negative: the gap), with their closest points into contact
    // (6 numbers: on a, then on b) when given.
    double overlap(Pair p, double[] ends, double[] contact) {
        Capsule ca = capsules.get(p.a);
        Capsule cb = capsules.get(p.b);
        double[] st = this.st;
        int a = p.a * 6;
        int b = p.b * 6;
        double ax = ends[a] + (ends[a + 3] - ends[a]) * p.trimA;
        double ay = ends[a + 1] + (ends[a + 4] - ends[a + 1]) * p.trimA;
        double az = ends[a + 2] + (ends[a + 5] - ends[a + 2]) * p.trimA;
        double bx = ends[b] + (ends[b + 3] - ends[b]) * p.trimB;
        double by = ends[b + 1] + (ends[b + 4] - ends[b + 1]) * p.trimB;
        double bz = ends[b + 2] + (ends[b + 5] - ends[b + 2]) * p.trimB;
        double d = closest(ax, ay, az, ends[a + 3], ends[a + 4], ends[a + 5], bx, by, bz, ends[b + 3], ends[b + 4], ends[b + 5], st);
        if (contact != null) {
            contact[0] = ax + (ends[a + 3] - ax) * st[0];
            contact[1] = ay + (ends[a + 4] - ay) * st[0];
            contact[2] = az + (ends[a + 5] - az) * st[0];
            contact[3] = bx + (ends[b + 3] - bx) * st[1];
            contact[4] = by + (ends[b + 4] - by) * st[1];
            contact[5] = bz + (ends[b + 5] - bz) * st[1];
        }
        return ca.radius + cb.radius - d;
    }

    // The distance between segments p0-p1 and q0-q1, and in st the closest points' shares along each.
    static double closest(double p0x, double p0y, double p0z, double p1x, double p1y, double p1z, double q0x, double q0y, double q0z,
                          double q1x, double q1y, double q1z, double[] st) {
        double d1x = p1x - p0x;
        double d1y = p1y - p0y;
        double d1z = p1z - p0z;
        double d2x = q1x - q0x;
        double d2y = q1y - q0y;
        double d2z = q1z - q0z;
        double rx = p0x - q0x;
        double ry = p0y - q0y;
        double rz = p0z - q0z;
        double a = d1x * d1x + d1y * d1y + d1z * d1z;
        double e = d2x * d2x + d2y * d2y + d2z * d2z;
        double f = d2x * rx + d2y * ry + d2z * rz;
        double s;
        double t;
        if (a <= 1e-12 && e <= 1e-12) {
            s = 0;
            t = 0;
        } else if (a <= 1e-12) {
            s = 0;
            t = clamp01(f / e);
        } else {
            double c = d1x * rx + d1y * ry + d1z * rz;
            if (e <= 1e-12) {
                t = 0;
                s = clamp01(-c / a);
            } else {
                double b = d1x * d2x + d1y * d2y + d1z * d2z;
                double den = a * e - b * b;
                s = den > 1e-12 ? clamp01((b * f - c * e) / den) : 0;
                t = (b * s + f) / e;
                if (t < 0) {
                    t = 0;
                    s = clamp01(-c / a);
                } else if (t > 1) {
                    t = 1;
                    s = clamp01((b - c) / a);
                }
            }
        }
        st[0] = s;
        st[1] = t;
        double dx = p0x + d1x * s - (q0x + d2x * t);
        double dy = p0y + d1y * s - (q0y + d2y * t);
        double dz = p0z + d1z * s - (q0z + d2z * t);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // The distance from point p to the segment of ends at at (6 numbers), and in st[1] the closest point's share along it.
    static double toSegment(double[] p, double[] ends, int at, double[] st) {
        return closest(p[0], p[1], p[2], p[0], p[1], p[2], ends[at], ends[at + 1], ends[at + 2], ends[at + 3], ends[at + 4], ends[at + 5], st);
    }

    private static double clamp01(double x) {
        return x < 0 ? 0 : x > 1 ? 1 : x;
    }
}
