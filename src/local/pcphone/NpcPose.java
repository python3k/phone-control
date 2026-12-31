package local.pcphone;

// One pose of a rigged figure (GlbRig): every node's local translation (x, y, z), rotation (unit quaternion x, y, z, w)
// and scale, and the morph target weights, in glTF's frame. Blended per node (translation and scale linearly, rotation by
// spherical interpolation the short way round) for NpcPlayer's crossfades. Plain Java, no Android types.
final class NpcPose {

    final GlbRig rig;
    final int nodes;
    final float[] t;
    final float[] r;
    final float[] s;
    final float[] weights;

    NpcPose(GlbRig rig) {
        this.rig = rig;
        this.nodes = rig.nodeCount();
        this.t = new float[nodes * 3];
        this.r = new float[nodes * 4];
        this.s = new float[nodes * 3];
        this.weights = new float[rig.morphs.size()];
        rest();
    }

    // Back to the rig's rest pose and default morph weights.
    void rest() {
        System.arraycopy(rig.restT, 0, t, 0, t.length);
        System.arraycopy(rig.restR, 0, r, 0, r.length);
        System.arraycopy(rig.restS, 0, s, 0, s.length);
        System.arraycopy(rig.morphDefaults, 0, weights, 0, weights.length);
    }

    void set(NpcPose other) {
        System.arraycopy(other.t, 0, t, 0, t.length);
        System.arraycopy(other.r, 0, r, 0, r.length);
        System.arraycopy(other.s, 0, s, 0, s.length);
        System.arraycopy(other.weights, 0, weights, 0, weights.length);
    }

    // A weights channel on a node: the weights of the morph targets of the node's mesh.
    void setNodeWeights(int node, float[] values, int count) {
        int first = rig.nodeMorphStart[node];
        if (first < 0) {
            return;
        }
        int n = Math.min(count, rig.nodeMorphCount[node]);
        for (int i = 0; i < n; i++) {
            weights[first + i] = values[i];
        }
    }

    // out = a blended towards b by w (0 all a, 1 all b). out may be a or b.
    static void blend(NpcPose a, NpcPose b, float w, NpcPose out) {
        for (int i = 0; i < a.t.length; i++) {
            out.t[i] = a.t[i] + (b.t[i] - a.t[i]) * w;
            out.s[i] = a.s[i] + (b.s[i] - a.s[i]) * w;
        }
        for (int n = 0; n < a.nodes; n++) {
            slerp(a.r, n * 4, b.r, n * 4, w, out.r, n * 4);
        }
        for (int i = 0; i < a.weights.length; i++) {
            out.weights[i] = a.weights[i] + (b.weights[i] - a.weights[i]) * w;
        }
    }

    // Spherical interpolation between two unit quaternions, the short way round; out unit length. out may alias a or b.
    static void slerp(float[] a, int ao, float[] b, int bo, float w, float[] out, int oo) {
        double ax = a[ao];
        double ay = a[ao + 1];
        double az = a[ao + 2];
        double aw = a[ao + 3];
        double bx = b[bo];
        double by = b[bo + 1];
        double bz = b[bo + 2];
        double bw = b[bo + 3];
        double dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0) {
            dot = -dot;
            bx = -bx;
            by = -by;
            bz = -bz;
            bw = -bw;
        }
        double ka;
        double kb;
        if (dot > 0.9995) {
            ka = 1 - w;
            kb = w;
        } else {
            double angle = Math.acos(Math.min(1, dot));
            double sin = Math.sin(angle);
            ka = Math.sin((1 - w) * angle) / sin;
            kb = Math.sin(w * angle) / sin;
        }
        out[oo] = (float) (ka * ax + kb * bx);
        out[oo + 1] = (float) (ka * ay + kb * by);
        out[oo + 2] = (float) (ka * az + kb * bz);
        out[oo + 3] = (float) (ka * aw + kb * bw);
        normalize(out, oo);
    }

    static void normalize(float[] q, int at) {
        double length = Math.sqrt(q[at] * q[at] + q[at + 1] * q[at + 1] + q[at + 2] * q[at + 2] + q[at + 3] * q[at + 3]);
        if (length < 1e-12) {
            q[at] = 0;
            q[at + 1] = 0;
            q[at + 2] = 0;
            q[at + 3] = 1;
            return;
        }
        for (int i = 0; i < 4; i++) {
            q[at + i] = (float) (q[at + i] / length);
        }
    }

    // The quaternion product a * b (apply b first, then a), as x, y, z, w.
    static double[] multiply(double[] a, double[] b) {
        return new double[] {
            a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
            a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
            a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
            a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
        };
    }

    static double[] conjugate(double[] q) {
        return new double[] {-q[0], -q[1], -q[2], q[3]};
    }

    // The turn by radians about a unit axis.
    static double[] axisAngle(double[] axis, double radians) {
        double half = radians / 2;
        double sin = Math.sin(half);
        return new double[] {axis[0] * sin, axis[1] * sin, axis[2] * sin, Math.cos(half)};
    }

    // A vector turned by a unit quaternion.
    static double[] rotate(double[] q, double[] v) {
        double[] p = multiply(multiply(q, new double[] {v[0], v[1], v[2], 0}), conjugate(q));
        return new double[] {p[0], p[1], p[2]};
    }

    double[] rotation(int node) {
        return new double[] {r[node * 4], r[node * 4 + 1], r[node * 4 + 2], r[node * 4 + 3]};
    }

    // The node's turn in the world (its rotations down the tree from the root; scales left out).
    double[] worldRotation(int node) {
        double[] q = {0, 0, 0, 1};
        for (int n = node; n >= 0; n = rig.parents[n]) {
            q = multiply(rotation(n), q);
        }
        return q;
    }

    // Turns a node by radians about an axis given in the world (glTF's frame), on top of its present pose: its world
    // turn becomes turn * world, so its local rotation becomes (parent^-1 * turn * parent) * local.
    void turnInWorld(int node, double[] worldAxis, double radians) {
        if (node < 0 || radians == 0) {
            return;
        }
        int parent = rig.parents[node];
        double[] p = parent >= 0 ? worldRotation(parent) : new double[] {0, 0, 0, 1};
        double[] local = multiply(multiply(conjugate(p), axisAngle(worldAxis, radians)), p);
        double[] turned = multiply(local, rotation(node));
        for (int i = 0; i < 4; i++) {
            r[node * 4 + i] = (float) turned[i];
        }
        normalize(r, node * 4);
    }
}
