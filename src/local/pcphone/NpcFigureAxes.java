package local.pcphone;

// The figure frame (origin between the feet at rest, +x its left, +y up, +z its front, 1 = its height) as seen in glTF:
// its axes, its scale (glTF units per figure height) and the floor (the plane y = 0 of the figure frame). Made from the
// view's figure-to-glTF matrix. One job: converting between the two frames. Plain Java.
final class NpcFigureAxes {

    final double[] x;
    final double[] y;
    final double[] z;
    final double scale;
    final double[] origin;

    NpcFigureAxes(float[] figureToGlb) {
        float[] m = figureToGlb;
        origin = new double[] {m[12], m[13], m[14]};
        double[] ax = {m[0], m[1], m[2]};
        double[] ay = {m[4], m[5], m[6]};
        double[] az = {m[8], m[9], m[10]};
        double s = NpcIk.length(ay);
        scale = s > 1e-9 ? s : 1;
        x = unitOr(ax, new double[] {1, 0, 0});
        y = unitOr(ay, new double[] {0, 1, 0});
        z = unitOr(az, new double[] {0, 0, 1});
    }

    // A point of the figure frame in glTF.
    double[] glb(double[] figure) {
        return new double[] {
            origin[0] + (x[0] * figure[0] + y[0] * figure[1] + z[0] * figure[2]) * scale,
            origin[1] + (x[1] * figure[0] + y[1] * figure[1] + z[1] * figure[2]) * scale,
            origin[2] + (x[2] * figure[0] + y[2] * figure[1] + z[2] * figure[2]) * scale
        };
    }

    // A glTF point in the figure frame.
    double[] figure(double[] glb) {
        double[] d = NpcIk.minus(glb, origin);
        return new double[] {NpcIk.dot(d, x) / scale, NpcIk.dot(d, y) / scale, NpcIk.dot(d, z) / scale};
    }

    // A figure-frame offset (no origin) in glTF.
    double[] offset(double dx, double dy, double dz) {
        return new double[] {(x[0] * dx + y[0] * dy + z[0] * dz) * scale, (x[1] * dx + y[1] * dy + z[1] * dz) * scale, (x[2] * dx + y[2] * dy + z[2] * dz) * scale};
    }

    // How high a glTF point lies above the floor, in glTF units.
    double height(double[] glb) {
        return NpcIk.dot(NpcIk.minus(glb, origin), y);
    }

    private static double[] unitOr(double[] v, double[] fallback) {
        double[] u = NpcTestMotion.unit(v);
        return u == null ? fallback : u;
    }
}
