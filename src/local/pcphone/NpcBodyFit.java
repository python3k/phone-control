package local.pcphone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Builds a humanoid's collision capsules (NpcBody) once, when the model is loaded, from its own skin: every skinned
// vertex of the body mesh belongs to the part (role) of the bone that moves it most; each part's capsule runs along its
// bone (joint to joint; the head, hand and foot along their vertices from their joint), shifted to the middle of the
// part's cross-section (the trunk lies in front of the spine) and as thick as the skin lies near its axis there, a
// little inside it (SKIN), so parts can touch without a gap. A part much wider than deep (the trunk, a flat hand) gets
// two capsules side by side. The body mesh is the primitive group whose vertices reach the most parts (clothes, hair
// and props reach few). Generic by role (NpcRoles); no model's names. Plain Java, no Android types.
final class NpcBodyFit {

    // The capsule's radius as a share of the skin's half-width: a little inside the skin.
    static final double SKIN = 0.9;
    // A cross-section this much wider than deep gets two capsules side by side.
    static final double DOUBLE_RATIO = 1.15;
    // The share of the spine (hips to neck) where the chest starts.
    static final double CHEST_FROM = 0.4;
    // Percentile of the skin's distance across the part that counts as its half-width and depth (for the shape).
    static final double EDGE = 0.9;
    // The skin's outermost vertex is found in this many directions round a part's axis; the radius follows the share NEAR
    // of them that come nearest (0: the nearest direction).
    static final int SECTORS = 16;
    static final double NEAR = 0.1;
    // A pair overlapping at rest is checked from where it clears by this much; at most MAX_TRIM of the deeper part's length.
    static final double CLEAR = 0.002;
    static final double MAX_TRIM = 0.6;
    static final int MIN_VERTICES = 8;
    // Where along the thigh (hip 0, knee 1) a skirt has ended, and how much thicker a thigh is than the leg there.
    static final double BARE_FROM = 0.85;
    static final double THIGH_OVER_KNEE = 1.35;
    // The hip flexion a thigh must clear the trunk at (the hamstring rule's cap).
    static final double FLEX_CLEAR_DEG = NpcJointRanges.HAMSTRING_CAP;

    private static final int EXCLUDED = -2;

    private NpcBodyFit() {
    }

    static NpcBody fit(GlbRig rig, Mesh mesh) {
        if (rig == null || mesh == null || rig.vertexJoints == null) {
            return NpcBody.none();
        }
        int[][] groups = new int[Math.max(1, mesh.groupCount())][];
        for (int g = 0; g < groups.length; g++) {
            groups[g] = mesh.groupTriangles(g);
        }
        return fit(rig, mesh.positions, groups);
    }

    // positions: the rest pose's vertices (x y z), in the order the rig's skin weights are; groups: triangle index lists.
    static NpcBody fit(GlbRig rig, float[] positions, int[][] groups) {
        NpcRoles roles = NpcRoles.of(rig);
        if (!roles.humanoid()) {
            return NpcBody.none();
        }
        int nodes = rig.nodeCount();
        float[] world = rig.worlds(new NpcPose(rig), new float[nodes * 16]);
        int chestStart = chestStart(roles, world);
        int[] part = parts(rig, roles, chestStart);
        int vertices = Math.min(positions.length / 3, rig.vertexCount());
        int[] vertexPart = new int[vertices];
        for (int v = 0; v < vertices; v++) {
            int best = 0;
            for (int k = 1; k < 4; k++) {
                if (rig.vertexWeights[v * 4 + k] > rig.vertexWeights[v * 4 + best]) {
                    best = k;
                }
            }
            int entry = rig.vertexJoints[v * 4 + best];
            vertexPart[v] = entry < 0 || entry >= rig.jointCount ? -1 : part[rig.paletteNodes[entry]];
        }
        boolean[] body = bodyVertices(groups, vertexPart, vertices);
        List<List<double[]>> points = new ArrayList<>();
        for (int k = 0; k < 22; k++) {
            points.add(new ArrayList<double[]>());
        }
        for (int v = 0; v < vertices; v++) {
            if (body[v] && vertexPart[v] >= 0) {
                points.get(vertexPart[v]).add(new double[] {positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2]});
            }
        }
        List<NpcBody.Capsule> capsules = new ArrayList<>();
        int[] spine = roles.spine;
        points.set(key(NpcBody.PELVIS, -1), pelvisPoints(roles, world, points));
        jointed(capsules, rig, world, points, NpcBody.PELVIS, -1, roles.hips, at(world, roles.thigh[0]), roles.hips, at(world, roles.thigh[1]), 0, 1, false);
        if (chestStart != spine[0]) {
            jointed(capsules, rig, world, points, NpcBody.ABDOMEN, -1, spine[0], at(world, spine[0]), rig.parents[chestStart], at(world, chestStart), 0.2, 0.8, false);
        }
        jointed(capsules, rig, world, points, NpcBody.CHEST, -1, chestStart, at(world, chestStart), rig.parents[roles.neck], at(world, roles.neck), 0.1, 0.6, true);
        jointed(capsules, rig, world, points, NpcBody.NECK, -1, roles.neck, at(world, roles.neck), rig.parents[roles.head], at(world, roles.head), 0.2, 0.8, false);
        free(capsules, rig, world, points, NpcBody.HEAD, -1, roles.head, NpcIk.minus(at(world, roles.head), at(world, roles.neck)));
        for (int s = 0; s < 2; s++) {
            jointed(capsules, rig, world, points, NpcBody.UPPER_ARM, s, roles.upperArm[s], at(world, roles.upperArm[s]), rig.parents[roles.forearm[s]],
                at(world, roles.forearm[s]), 0.2, 0.8, false);
            jointed(capsules, rig, world, points, NpcBody.FOREARM, s, roles.forearm[s], at(world, roles.forearm[s]), rig.parents[roles.hand[s]],
                at(world, roles.hand[s]), 0.2, 0.8, false);
            free(capsules, rig, world, points, NpcBody.HAND, s, roles.hand[s], null);
            jointed(capsules, rig, world, points, NpcBody.THIGH, s, roles.thigh[s], at(world, roles.thigh[s]), rig.parents[roles.shin[s]],
                at(world, roles.shin[s]), 0.2, 0.8, false);
            jointed(capsules, rig, world, points, NpcBody.SHIN, s, roles.shin[s], at(world, roles.shin[s]), rig.parents[roles.foot[s]],
                at(world, roles.foot[s]), 0.2, 0.8, false);
            free(capsules, rig, world, points, NpcBody.FOOT, s, roles.foot[s], null);
        }
        List<NpcBody.Capsule> head = touchHead(rig, world, roles, positions, vertexPart);
        boolean headed = false;
        for (NpcBody.Capsule c : capsules) {
            headed |= c.role == NpcBody.HEAD;
        }
        if (!headed) {
            // The head is a mesh of its own: what is touched as the head keeps the hands out too.
            capsules.addAll(head);
        }
        NpcBody fitted = new NpcBody(capsules, pairs(rig, capsules, world));
        fitted.touchHead = head;
        return fitted;
    }

    // The head as it is touched: all it carries above its joint, whichever mesh that is in (a head of its own, hair).
    private static List<NpcBody.Capsule> touchHead(GlbRig rig, float[] world, NpcRoles roles, float[] positions, int[] vertexPart) {
        int head = key(NpcBody.HEAD, -1);
        double[] joint = at(world, roles.head);
        double[] axis = NpcIk.minus(joint, at(world, roles.neck));
        List<List<double[]>> points = new ArrayList<>();
        for (int k = 0; k <= head; k++) {
            points.add(new ArrayList<double[]>());
        }
        for (int v = 0; v < vertexPart.length; v++) {
            if (vertexPart[v] == head) {
                double[] p = {positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2]};
                if (NpcIk.dot(NpcIk.minus(p, joint), axis) > 0) {
                    points.get(head).add(p);
                }
            }
        }
        List<NpcBody.Capsule> out = new ArrayList<>();
        free(out, rig, world, points, NpcBody.HEAD, -1, roles.head, axis);
        return out;
    }

    // The first spine node at CHEST_FROM or more of the way from the hips to the neck (the last one at most).
    static int chestStart(NpcRoles roles, float[] world) {
        double[] h = at(world, roles.hips);
        double[] line = NpcIk.minus(at(world, roles.neck), h);
        double l2 = NpcIk.dot(line, line);
        for (int n : roles.spine) {
            if (l2 > 1e-12 && NpcIk.dot(NpcIk.minus(at(world, n), h), line) / l2 >= CHEST_FROM) {
                return n;
            }
        }
        return roles.spine[roles.spine.length - 1];
    }

    static int key(int role, int side) {
        return role * 2 + Math.max(0, side);
    }

    // Per node the part (key) whose vertices it moves: a part's own bone and those below it, down to the next part's
    // bone; the shoulder girdle (between the chest and the upper arm) and the fingers belong to none (EXCLUDED), nor do
    // the nodes above the hips (-1).
    private static int[] parts(GlbRig rig, NpcRoles roles, int chestStart) {
        int[] part = new int[rig.nodeCount()];
        Arrays.fill(part, -1);
        int[] own = new int[rig.nodeCount()];
        Arrays.fill(own, -1);
        own[roles.hips] = key(NpcBody.PELVIS, -1);
        boolean chest = false;
        for (int n : roles.spine) {
            chest |= n == chestStart;
            own[n] = key(chest ? NpcBody.CHEST : NpcBody.ABDOMEN, -1);
        }
        for (int n = rig.parents[roles.head]; n >= 0 && n != rig.parents[roles.neck]; n = rig.parents[n]) {
            own[n] = key(NpcBody.NECK, -1);
        }
        own[roles.head] = key(NpcBody.HEAD, -1);
        boolean[] girdle = new boolean[rig.nodeCount()];
        int top = roles.spine[roles.spine.length - 1];
        for (int s = 0; s < 2; s++) {
            own[roles.upperArm[s]] = key(NpcBody.UPPER_ARM, s);
            own[roles.forearm[s]] = key(NpcBody.FOREARM, s);
            own[roles.hand[s]] = key(NpcBody.HAND, s);
            own[roles.thigh[s]] = key(NpcBody.THIGH, s);
            own[roles.shin[s]] = key(NpcBody.SHIN, s);
            own[roles.foot[s]] = key(NpcBody.FOOT, s);
            for (int n = rig.parents[roles.upperArm[s]]; n >= 0 && !roles.descends(top, n); n = rig.parents[n]) {
                girdle[n] = true;
            }
        }
        for (int n : rig.order) {
            int parent = rig.parents[n];
            if (own[n] >= 0) {
                part[n] = own[n];
            } else if (girdle[n] || roles.finger(n)) {
                part[n] = EXCLUDED;
            } else {
                part[n] = parent < 0 ? -1 : part[parent];
            }
        }
        for (int n = 0; n < part.length; n++) {
            if (part[n] == EXCLUDED) {
                part[n] = -1;
            }
        }
        return part;
    }

    // The vertices of the primitive group that reaches the most parts (at least MIN_VERTICES each); ties: the larger.
    private static boolean[] bodyVertices(int[][] groups, int[] vertexPart, int vertices) {
        int best = -1;
        int bestParts = -1;
        int bestCount = -1;
        boolean[] bestSet = null;
        for (int[] triangles : groups) {
            boolean[] in = new boolean[vertices];
            int count = 0;
            for (int i : triangles) {
                if (i < vertices && !in[i]) {
                    in[i] = true;
                    count++;
                }
            }
            int[] perPart = new int[22];
            for (int v = 0; v < vertices; v++) {
                if (in[v] && vertexPart[v] >= 0) {
                    perPart[vertexPart[v]]++;
                }
            }
            int reached = 0;
            for (int c : perPart) {
                reached += c >= MIN_VERTICES ? 1 : 0;
            }
            if (reached > bestParts || (reached == bestParts && count > bestCount)) {
                best = 0;
                bestParts = reached;
                bestCount = count;
                bestSet = in;
            }
        }
        if (best < 0) {
            boolean[] all = new boolean[vertices];
            Arrays.fill(all, true);
            return all;
        }
        return bestSet;
    }

    // A part between two joints: from a (on nodeA) to b (on nodeB), fitted to the vertices between shares lo and hi of
    // its length; endAtJoint: its far cap ends at b instead of reaching past it (the chest at the neck).
    private static void jointed(List<NpcBody.Capsule> out, GlbRig rig, float[] world, List<List<double[]>> points, int role, int side, int nodeA,
                                double[] a, int nodeB, double[] b, double lo, double hi, boolean endAtJoint) {
        double[] axis = NpcIk.minus(b, a);
        double length = NpcIk.length(axis);
        if (length < 1e-6) {
            return;
        }
        double[] u = NpcIk.minus(b, a);
        u = new double[] {u[0] / length, u[1] / length, u[2] / length};
        List<double[]> across = new ArrayList<>();
        for (double[] p : points.get(key(role, side))) {
            double[] d = NpcIk.minus(p, a);
            double t = NpcIk.dot(d, u) / length;
            if (t >= lo && t <= hi) {
                across.add(new double[] {d[0] - u[0] * t * length, d[1] - u[1] * t * length, d[2] - u[2] * t * length});
            }
        }
        double[] section = section(across, u, side < 0 ? left(rig, world) : null);
        if (section == null) {
            return;
        }
        if (role == NpcBody.THIGH) {
            section = withoutSkirt(section, points.get(key(role, side)), a, u, length);
        }
        double r = section[7];
        double[] b2 = b;
        if (endAtJoint) {
            double pull = Math.min(r, 0.5 * length);
            b2 = new double[] {b[0] - u[0] * pull, b[1] - u[1] * pull, b[2] - u[2] * pull};
        }
        add(out, rig, world, role, side, nodeA, a, nodeB, b2, section);
    }

    // A skirt follows the thigh bones, so its cloth would count as thigh: an arm then could not get round the legs (user,
    // 2027-01-01). The leg just above the knee is mostly bare; a thigh found thicker than THIGH_OVER_KNEE times that is
    // cloth, and gets one capsule of that thickness.
    private static double[] withoutSkirt(double[] section, List<double[]> skin, double[] a, double[] u, double length) {
        List<double[]> low = new ArrayList<>();
        for (double[] p : skin) {
            double[] d = NpcIk.minus(p, a);
            double t = NpcIk.dot(d, u) / length;
            if (t >= BARE_FROM && t <= 1) {
                low.add(new double[] {d[0] - u[0] * t * length, d[1] - u[1] * t * length, d[2] - u[2] * t * length});
            }
        }
        double[] bare = section(low, u);
        if (bare == null || section[7] + section[6] <= THIGH_OVER_KNEE * (bare[7] + bare[6])) {
            return section;
        }
        double[] out = section.clone();
        out[6] = 0;
        out[7] = THIGH_OVER_KNEE * bare[7];
        return out;
    }

    // The skin round the hips: few vertices follow the hips bone itself (the skin there is shared with the spine and the
    // thighs), so the pelvis takes the vertices of the pelvis, abdomen and thighs in a slab round the hip joints' height.
    private static List<double[]> pelvisPoints(NpcRoles roles, float[] world, List<List<double[]>> points) {
        double[] l = at(world, roles.thigh[0]);
        double[] r = at(world, roles.thigh[1]);
        double[] middle = {(l[0] + r[0]) / 2, (l[1] + r[1]) / 2, (l[2] + r[2]) / 2};
        double width = NpcIk.length(NpcIk.minus(l, r));
        double[] up = NpcTestMotion.unit(NpcIk.minus(at(world, roles.neck), middle));
        List<double[]> out = new ArrayList<>();
        if (up == null) {
            return out;
        }
        int[] keys = {key(NpcBody.PELVIS, -1), key(NpcBody.ABDOMEN, -1), key(NpcBody.THIGH, 0), key(NpcBody.THIGH, 1)};
        for (int k : keys) {
            for (double[] p : points.get(k)) {
                double h = NpcIk.dot(NpcIk.minus(p, middle), up);
                if (h >= -0.35 * width && h <= 0.25 * width) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    // A part beyond its joint (head, hand, foot): from the joint along axis (null: the vertices' long direction, away
    // from the joint) as far as its vertices reach.
    private static void free(List<NpcBody.Capsule> out, GlbRig rig, float[] world, List<List<double[]>> points, int role, int side, int node,
                             double[] axis) {
        List<double[]> list = points.get(key(role, side));
        if (list.size() < MIN_VERTICES) {
            return;
        }
        double[] a = at(world, node);
        double[] centre = new double[3];
        for (double[] p : list) {
            for (int k = 0; k < 3; k++) {
                centre[k] += p[k] / list.size();
            }
        }
        double[] u = NpcTestMotion.unit(axis != null ? axis : longest(list, centre));
        if (u == null) {
            return;
        }
        if (NpcIk.dot(u, NpcIk.minus(centre, a)) < 0) {
            u = new double[] {-u[0], -u[1], -u[2]};
        }
        double[] along = new double[list.size()];
        for (int i = 0; i < along.length; i++) {
            along[i] = NpcIk.dot(NpcIk.minus(list.get(i), a), u);
        }
        double[] sorted = along.clone();
        Arrays.sort(sorted);
        double start = percentile(sorted, 0.02);
        double end = percentile(sorted, 0.98);
        if (end - start < 1e-4) {
            return;
        }
        List<double[]> across = new ArrayList<>();
        for (int i = 0; i < along.length; i++) {
            double t = (along[i] - start) / (end - start);
            if (t >= 0.35 && t <= 0.85) {
                double[] d = NpcIk.minus(list.get(i), a);
                across.add(new double[] {d[0] - u[0] * along[i], d[1] - u[1] * along[i], d[2] - u[2] * along[i]});
            }
        }
        double[] section = section(across, u, side < 0 ? left(rig, world) : null);
        if (section == null) {
            return;
        }
        double r = section[7];
        double from = start + r;
        double to = end - r;
        if (to < from) {
            from = to = (start + end) / 2;
        }
        double[] pa = {a[0] + u[0] * from, a[1] + u[1] * from, a[2] + u[2] * from};
        double[] pb = {a[0] + u[0] * to, a[1] + u[1] * to, a[2] + u[2] * to};
        add(out, rig, world, role, side, node, pa, node, pb, section);
    }

    // The direction the points spread most (power iteration on their covariance).
    private static double[] longest(List<double[]> list, double[] centre) {
        double[][] c = new double[3][3];
        for (double[] p : list) {
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    c[i][j] += (p[i] - centre[i]) * (p[j] - centre[j]);
                }
            }
        }
        double[] v = {0.3, 0.5, 0.8};
        for (int k = 0; k < 30; k++) {
            double[] w = {c[0][0] * v[0] + c[0][1] * v[1] + c[0][2] * v[2], c[1][0] * v[0] + c[1][1] * v[1] + c[1][2] * v[2],
                c[2][0] * v[0] + c[2][1] * v[1] + c[2][2] * v[2]};
            double[] u = NpcTestMotion.unit(w);
            if (u == null) {
                return null;
            }
            v = u;
        }
        return v;
    }

    // From the right hip joint to the left one: the figure's left at rest.
    private static double[] left(GlbRig rig, float[] world) {
        NpcRoles roles = NpcRoles.of(rig);
        return NpcIk.minus(at(world, roles.thigh[0]), at(world, roles.thigh[1]));
    }

    // One capsule, or two side by side, from a to b shifted by the section's middle, carried by nodeA and nodeB.
    private static void add(List<NpcBody.Capsule> out, GlbRig rig, float[] world, int role, int side, int nodeA, double[] a, int nodeB, double[] b,
                            double[] section) {
        double w = section[6];
        double r = section[7];
        float[] inverseA = GlbRig.invert(world, nodeA * 16);
        float[] inverseB = GlbRig.invert(world, nodeB * 16);
        for (int k = w > 0 ? -1 : 0; k <= (w > 0 ? 1 : 0); k += 2) {
            double[] shift = {section[0] + k * w * section[3], section[1] + k * w * section[4], section[2] + k * w * section[5]};
            double[] wa = {a[0] + shift[0], a[1] + shift[1], a[2] + shift[2]};
            double[] wb = {b[0] + shift[0], b[1] + shift[1], b[2] + shift[2]};
            out.add(new NpcBody.Capsule(role, side, nodeA, local(inverseA, wa), nodeB, local(inverseB, wb), r));
            if (k == 0) {
                break;
            }
        }
    }

    // The cross-section of offsets (each across the axis u): {middle x y z, wide direction x y z, half offset of two
    // capsules side by side (0: one), radius}; null with too few vertices.
    static double[] section(List<double[]> across, double[] u) {
        return section(across, u, null);
    }

    // With left (the figure's own, null for a limb): the trunk, neck and head are the same on both sides, so they lie
    // straight, wide from left to right or from front to back. A few more vertices on one side otherwise turned the
    // chest's two capsules, one in front of the other, and one arm could cross it and the other not.
    private static double[] section(List<double[]> across, double[] u, double[] left) {
        if (across.size() < MIN_VERTICES) {
            return null;
        }
        // (A part that itself runs from side to side, the pelvis, is the same on both sides whichever way.)
        boolean straight = left != null && Math.abs(NpcIk.dot(NpcTestMotion.unit(left), u)) < 0.5;
        double[] e1 = straight ? NpcTestMotion.unit(NpcIk.minus(left, NpcRestFrame.scale(u, NpcIk.dot(left, u))))
            : NpcTestMotion.unit(NpcTestMotion.cross(Math.abs(u[0]) < 0.9 ? new double[] {1, 0, 0} : new double[] {0, 0, 1}, u));
        double[] e2 = NpcTestMotion.cross(u, e1);
        int n = across.size();
        double[] x = new double[n];
        double[] y = new double[n];
        double mx = 0;
        double my = 0;
        for (int i = 0; i < n; i++) {
            x[i] = NpcIk.dot(across.get(i), e1);
            y[i] = NpcIk.dot(across.get(i), e2);
            mx += x[i] / n;
            my += y[i] / n;
        }
        double sxx = 0;
        double syy = 0;
        double sxy = 0;
        for (int i = 0; i < n; i++) {
            sxx += (x[i] - mx) * (x[i] - mx);
            syy += (y[i] - my) * (y[i] - my);
            sxy += (x[i] - mx) * (y[i] - my);
        }
        double phi = straight ? 0 : 0.5 * Math.atan2(2 * sxy, sxx - syy);
        double c = Math.cos(phi);
        double s = Math.sin(phi);
        double[] major = new double[n];
        double[] minor = new double[n];
        for (int i = 0; i < n; i++) {
            double dx = x[i] - mx;
            double dy = y[i] - my;
            major[i] = Math.abs(dx * c + dy * s);
            minor[i] = Math.abs(-dx * s + dy * c);
        }
        Arrays.sort(major);
        Arrays.sort(minor);
        double half = percentile(major, EDGE);
        double thin = percentile(minor, EDGE);
        if (thin > half) {
            double t = thin;
            thin = half;
            half = t;
            double oc = c;
            c = -s;
            s = oc;
        }
        double[] wide = {c * e1[0] + s * e2[0], c * e1[1] + s * e2[1], c * e1[2] + s * e2[2]};
        double w = half > DOUBLE_RATIO * thin ? half - thin : 0;
        // The radius: how near the skin comes to the capsule's axis (or its two axes). The skin is the outermost vertex
        // in each of SECTORS directions round the axis (vertices inside, such as the mouth's, do not count); the radius
        // follows the nearer of those (NEAR), so the capsule stays inside the skin all round (a bulge, such as the
        // breasts, is no reason to grow it everywhere).
        double[] outer = new double[SECTORS];
        for (int i = 0; i < n; i++) {
            double dx = x[i] - mx;
            double dy = y[i] - my;
            double lengthwise = dx * c + dy * s;
            double crosswise = -dx * s + dy * c;
            double gap = Math.hypot(Math.max(0, Math.abs(lengthwise) - w), crosswise);
            int k = (int) Math.floor((Math.atan2(crosswise, lengthwise) + Math.PI) / (2 * Math.PI) * SECTORS) % SECTORS;
            outer[k] = Math.max(outer[k], gap);
        }
        double[] found = new double[SECTORS];
        int filled = 0;
        for (double o : outer) {
            if (o > 0) {
                found[filled++] = o;
            }
        }
        double[] sectors = Arrays.copyOf(found, Math.max(1, filled));
        Arrays.sort(sectors);
        // Never thicker than the part's narrower half-extent either.
        double near = Math.min(percentile(sectors, NEAR), thin);
        double[] middle = {mx * e1[0] + my * e2[0], mx * e1[1] + my * e2[1], mx * e1[2] + my * e2[2]};
        return new double[] {middle[0], middle[1], middle[2], wide[0], wide[1], wide[2], w, SKIN * near};
    }

    // The pairs that may collide: not neighbours; one overlapping at rest is checked from where its deeper part (the one
    // farther down the skeleton) clears, or not at all when that would leave less than 1 - MAX_TRIM of it.
    private static List<NpcBody.Pair> pairs(GlbRig rig, List<NpcBody.Capsule> capsules, float[] world) {
        NpcBody probe = new NpcBody(capsules, new ArrayList<NpcBody.Pair>());
        double[] ends = new double[capsules.size() * 6];
        probe.place(world, ends);
        List<NpcBody.Pair> out = new ArrayList<>();
        for (int i = 0; i < capsules.size(); i++) {
            for (int j = i + 1; j < capsules.size(); j++) {
                NpcBody.Capsule ci = capsules.get(i);
                NpcBody.Capsule cj = capsules.get(j);
                if (NpcBody.neighbours(ci, cj)) {
                    continue;
                }
                boolean trimI = depth(rig, ci.nodeA) >= depth(rig, cj.nodeA);
                double trim = 0;
                NpcBody.Pair pair = new NpcBody.Pair(i, j, 0, 0);
                while (probe.overlap(pair, ends, null) > -CLEAR && trim <= MAX_TRIM) {
                    trim += 0.05;
                    pair = new NpcBody.Pair(i, j, trimI ? trim : 0, trimI ? 0 : trim);
                }
                // A limb's root part against the trunk: also clear where the limb commonly goes (the arm forward, and
                // forward and across; the thigh flexed to sitting and to its full range) within the
                // tolerance: the folds at the shoulder and groin give there, while the rest of the limb meets the trunk.
                int root = limbRoot(ci) && cj.trunk() ? i : limbRoot(cj) && ci.trunk() ? j : -1;
                if (root >= 0 && trim <= MAX_TRIM) {
                    boolean rootFirst = root == i;
                    double t = rootFirst ? pair.trimA : pair.trimB;
                    for (double[][] turns : reachTurns(capsules.get(root))) {
                        double[] moved = ends.clone();
                        double[] joint = at(world, capsules.get(root).nodeA);
                        for (double[] turn : turns) {
                            turn(moved, root * 6, joint, new double[] {turn[0], turn[1], turn[2]}, Math.toRadians(turn[3]));
                        }
                        NpcBody.Pair trial = new NpcBody.Pair(i, j, rootFirst ? t : pair.trimA, rootFirst ? pair.trimB : t);
                        while (probe.overlap(trial, moved, null) > NpcCollisions.TOLERANCE - CLEAR && t <= MAX_TRIM) {
                            t += 0.05;
                            trial = new NpcBody.Pair(i, j, rootFirst ? t : pair.trimA, rootFirst ? pair.trimB : t);
                        }
                    }
                    pair = new NpcBody.Pair(i, j, rootFirst ? t : pair.trimA, rootFirst ? pair.trimB : t);
                    trim = Math.max(trim, t);
                }
                if (trim <= MAX_TRIM) {
                    out.add(pair);
                }
            }
        }
        return out;
    }

    private static boolean limbRoot(NpcBody.Capsule c) {
        return c.role == NpcBody.UPPER_ARM || c.role == NpcBody.THIGH;
    }

    // The test turns of a limb's root part, each a list of {axis x y z, degrees} about its joint, in glTF's frame (+y up,
    // +z front, the figure's left at +x): about +x by a negative angle brings a hanging part forward.
    private static double[][][] reachTurns(NpcBody.Capsule c) {
        double inward = c.side == NpcRoles.LEFT ? -1 : 1;
        if (c.role == NpcBody.THIGH) {
            return new double[][][] {{{1, 0, 0, -90}}, {{1, 0, 0, -FLEX_CLEAR_DEG}}};
        }
        return new double[][][] {{{1, 0, 0, -90}}, {{1, 0, 0, -90}, {0, 1, 0, 40 * inward}}};
    }

    // The capsule's ends (at at) turned about axis through joint (Rodrigues).
    private static void turn(double[] ends, int at, double[] joint, double[] axis, double radians) {
        double c = Math.cos(radians);
        double s = Math.sin(radians);
        for (int k = at; k < at + 6; k += 3) {
            double[] v = {ends[k] - joint[0], ends[k + 1] - joint[1], ends[k + 2] - joint[2]};
            double[] x = NpcTestMotion.cross(axis, v);
            double d = NpcIk.dot(axis, v) * (1 - c);
            for (int m = 0; m < 3; m++) {
                ends[k + m] = joint[m] + v[m] * c + x[m] * s + axis[m] * d;
            }
        }
    }

    private static int depth(GlbRig rig, int node) {
        int d = 0;
        for (int n = node; n >= 0; n = rig.parents[n]) {
            d++;
        }
        return d;
    }

    static double[] at(float[] world, int node) {
        return NpcIk.position(world, node);
    }

    private static double[] local(float[] inverse, double[] p) {
        return new double[] {
            inverse[0] * p[0] + inverse[4] * p[1] + inverse[8] * p[2] + inverse[12],
            inverse[1] * p[0] + inverse[5] * p[1] + inverse[9] * p[2] + inverse[13],
            inverse[2] * p[0] + inverse[6] * p[1] + inverse[10] * p[2] + inverse[14]
        };
    }

    private static double percentile(double[] sorted, double share) {
        if (sorted.length == 0) {
            return 0;
        }
        int i = (int) Math.min(sorted.length - 1, Math.max(0, Math.round(share * (sorted.length - 1))));
        return sorted[i];
    }
}
