package local.pcphone;

// The geometry of a humanoid rig's rest pose, by role (NpcRoles): the body's own axes in glTF (up from the hips to the
// neck, left from the right limbs to the left ones, front = left x up), the joint centres (node origins), and a world
// direction carried into a bone's own rest frame (rel = rest^-1 * local turns about axes given there). One job: rest
// pose geometry, for the generic profile (NpcGenericProfile). Plain Java, no Android types.
final class NpcRestFrame {

    final double[] up;
    final double[] left;
    final double[] front;
    private final GlbRig rig;
    private final float[] world;
    private final double[][] turns;

    NpcRestFrame(GlbRig rig, NpcRoles roles) {
        this.rig = rig;
        NpcPose rest = new NpcPose(rig);
        this.world = rig.worlds(rest, new float[rig.nodeCount() * 16]);
        this.turns = new double[rig.nodeCount()][];
        for (int n = 0; n < turns.length; n++) {
            turns[n] = rest.worldRotation(n);
        }
        double[] u = NpcTestMotion.unit(NpcIk.minus(at(roles.neck), at(roles.hips)));
        this.up = u == null ? new double[] {0, 1, 0} : u;
        double[] across = add(NpcIk.minus(at(roles.thigh[NpcRoles.LEFT]), at(roles.thigh[NpcRoles.RIGHT])),
            NpcIk.minus(at(roles.upperArm[NpcRoles.LEFT]), at(roles.upperArm[NpcRoles.RIGHT])));
        double[] l = NpcTestMotion.unit(NpcIk.minus(across, scale(up, NpcIk.dot(across, up))));
        this.left = l == null ? new double[] {1, 0, 0} : l;
        this.front = NpcTestMotion.cross(left, up);
    }

    // The joint centre of a node (its origin at rest, glTF).
    double[] at(int node) {
        return NpcIk.position(world, node);
    }

    // The unit direction from one joint centre to another, null when they coincide.
    double[] direction(int from, int to) {
        return from < 0 || to < 0 ? null : NpcTestMotion.unit(NpcIk.minus(at(to), at(from)));
    }

    // A world direction in the node's own rest frame.
    double[] local(int node, double[] worldDirection) {
        return NpcPose.rotate(NpcPose.conjugate(turns[node]), worldDirection);
    }

    // The outward side of the body for a side (NpcRoles.LEFT: left, RIGHT: minus left).
    double[] lateral(int side) {
        return side == NpcRoles.LEFT ? left : scale(left, -1);
    }

    static double[] add(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] scale(double[] v, double k) {
        return new double[] {v[0] * k, v[1] * k, v[2] * k};
    }
}
