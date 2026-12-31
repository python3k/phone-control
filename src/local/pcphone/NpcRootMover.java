package local.pcphone;

// Moves the whole body by its hips (the role's node, NpcRoles.hips): a translation and a turn about the hips' joint, both
// given in glTF's world, written into the hips' local translation and rotation through its parent's world matrix (so a
// scaled or turned armature node above it is no matter). One job: the arithmetic of moving the root; who asks for it
// (the root control, contacts, the floor, the Pose-mode hips handle) is theirs. Plain Java.
final class NpcRootMover {

    private NpcRootMover() {
    }

    // Moves node by a world translation (may be null) and turns it by a world rotation (unit quaternion, may be null)
    // about its own joint.
    static void move(NpcPose pose, int node, double[] translation, double[] rotation) {
        if (node < 0) {
            return;
        }
        if (rotation != null) {
            double[] axis = {rotation[0], rotation[1], rotation[2]};
            double sin = NpcIk.length(axis);
            if (sin > 1e-9) {
                double angle = 2 * Math.atan2(sin, rotation[3]);
                pose.turnInWorld(node, new double[] {axis[0] / sin, axis[1] / sin, axis[2] / sin}, angle);
            }
        }
        if (translation != null && NpcIk.length(translation) > 1e-12) {
            int parent = pose.rig.parents[node];
            double[] local = translation;
            if (parent >= 0) {
                float[] world = new float[pose.rig.nodeCount() * 16];
                pose.rig.worldsAlong(pose, parent, world);
                float[] inverse = GlbRig.invert(world, parent * 16);
                local = new double[] {
                    inverse[0] * translation[0] + inverse[4] * translation[1] + inverse[8] * translation[2],
                    inverse[1] * translation[0] + inverse[5] * translation[1] + inverse[9] * translation[2],
                    inverse[2] * translation[0] + inverse[6] * translation[1] + inverse[10] * translation[2]
                };
            }
            for (int i = 0; i < 3; i++) {
                pose.t[node * 3 + i] += (float) local[i];
            }
        }
    }
}
