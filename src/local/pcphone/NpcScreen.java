package local.pcphone;

// One drawn frame of an NPC as the pose controls see it: the matrix from glTF to the chip's clip space (affine for the
// full-screen view's straight-on projection, NpcFrame; a perspective one for the AR camera view, the camera model's
// pinhole through the anchor, ArNpcMath), the view's size in pixels and the bones' world matrices (glTF) of the pose
// that frame shows. Any view that draws the NPC hands the controls these; screen and glb convert between glTF points
// and pixels (x right, y down, depth -1 near to 1 far). A fixed depth is a plane facing the camera in both: under a
// perspective the depth only depends on the distance along the line of sight. Plain Java.
final class NpcScreen {

    final float[] mvp;
    final int width;
    final int height;
    final float[] world;
    private final float[] inverse;

    NpcScreen(float[] mvp, int width, int height, float[] world) {
        this.mvp = mvp;
        this.width = width;
        this.height = height;
        this.world = world;
        this.inverse = GlbRig.invert(mvp, 0);
    }

    // {x px, y px, depth} of a glTF point.
    float[] screen(double x, double y, double z) {
        float[] m = mvp;
        double cx = m[0] * x + m[4] * y + m[8] * z + m[12];
        double cy = m[1] * x + m[5] * y + m[9] * z + m[13];
        double cz = m[2] * x + m[6] * y + m[10] * z + m[14];
        double cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        if (Math.abs(cw) < 1e-12) {
            cw = 1e-12;
        }
        return new float[] {(float) ((cx / cw + 1) / 2 * width), (float) ((1 - cy / cw) / 2 * height), (float) (cz / cw)};
    }

    float[] node(int node) {
        return screen(world[node * 16 + 12], world[node * 16 + 13], world[node * 16 + 14]);
    }

    // The glTF point under pixel (x, y) at the given depth.
    double[] glb(double x, double y, double depth) {
        double nx = x / width * 2 - 1;
        double ny = 1 - y / height * 2;
        float[] m = inverse;
        double gx = m[0] * nx + m[4] * ny + m[8] * depth + m[12];
        double gy = m[1] * nx + m[5] * ny + m[9] * depth + m[13];
        double gz = m[2] * nx + m[6] * ny + m[10] * depth + m[14];
        double gw = m[3] * nx + m[7] * ny + m[11] * depth + m[15];
        if (Math.abs(gw) < 1e-12) {
            gw = 1e-12;
        }
        return new double[] {gx / gw, gy / gw, gz / gw};
    }

    // The unit direction in glTF that points at the viewer (towards smaller depth) along the middle of the view.
    double[] towardsViewer() {
        return towardsViewer(width / 2.0, height / 2.0, 0);
    }

    // The same through pixel (x, y) from depth: under a perspective, along the ray from that point to the camera.
    double[] towardsViewer(double x, double y, double depth) {
        double[] a = glb(x, y, depth);
        double[] b = glb(x, y, depth - Math.max(1e-4, (1 + depth) / 4));
        double[] u = NpcTestMotion.unit(NpcIk.minus(b, a));
        return u == null ? new double[] {0, 0, 1} : u;
    }

    // glTF units per pixel near depth 0 (for turning a pinch into a distance).
    double unitsPerPixel() {
        return unitsPerPixel(0);
    }

    // The same at this depth: the same everywhere under the affine view, smaller nearer the camera under a perspective.
    double unitsPerPixel(double depth) {
        return NpcIk.length(NpcIk.minus(glb(width / 2.0 + 100, height / 2.0, depth), glb(width / 2.0, height / 2.0, depth))) / 100;
    }
}
