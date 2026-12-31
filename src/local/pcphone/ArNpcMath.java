package local.pcphone;

// The maths of an animated NPC placed in AR, without Android types. Matrices are 4x4, column-major. Its GLB (glTF) goes
// to the world through its framing (NpcFrame.Fit: height 1, feet at 0, centred, front -z, the frame of the placed
// figure's still mesh) and then the placed figure's model matrix (MeshLive.modelMatrix: on its anchor, real-world
// height, its turn, lean and feet trim), so the skinned figure stands exactly where its still mesh stood. "Look at the
// camera" is the phone's camera: the direction from the figure's eyes to the camera, in glTF. The pose controls get the
// frame the pane drew (NpcScreen) through the camera model's perspective projection (MeshLive.projection), so a touch
// on the camera picture picks the bone drawn under it and a drag at the bone's depth moves in a plane facing the camera.
final class ArNpcMath {

    // How far from its vertical axis (in heights) a moving limb may reach, at least, for the depth range: an arm held
    // straight out or a leg kicked forward stays inside.
    static final double MIN_REACH = 0.6;

    private ArNpcMath() {
    }

    // glTF to the world: the placed figure's model matrix after the framing.
    static float[] glbToWorld(float[] place, float[] fit) {
        return MeshLive.multiply(place, fit);
    }

    // glTF to clip space for one pane: projection (MeshLive.projection) times view (MeshLive.viewMatrix) times glbToWorld.
    static float[] mvp(float[] projection, float[] view, float[] glbToWorld) {
        return MeshLive.multiply(projection, MeshLive.multiply(view, glbToWorld));
    }

    // The unit direction in glTF from the figure's eyes (EYE_SHARE of its height above the feet, on its axis) to the
    // camera (cameraPose: ARCore's camera pose, its position in the last column); {0, 0, 1} when they meet.
    static double[] cameraGlb(float[] place, float[] fit, float[] cameraPose) {
        double[] eye = MeshLive.apply(place, 0, NpcFigure.EYE_SHARE, 0);
        double[] d = {cameraPose[12] - eye[0], cameraPose[13] - eye[1], cameraPose[14] - eye[2]};
        float[] inverse = GlbRig.invert(glbToWorld(place, fit), 0);
        double[] g = {
            inverse[0] * d[0] + inverse[4] * d[1] + inverse[8] * d[2],
            inverse[1] * d[0] + inverse[5] * d[1] + inverse[9] * d[2],
            inverse[2] * d[0] + inverse[6] * d[1] + inverse[10] * d[2]
        };
        double[] u = NpcTestMotion.unit(g);
        return u == null ? new double[] {0, 0, 1} : u;
    }

    // The reach for the depth range of a moving figure whose rest pose reaches stillReach.
    static double reach(double stillReach) {
        return Math.max(stillReach, MIN_REACH);
    }
}
