package local.pcphone;

// A mesh's depth seen from a hull view, per pixel of the view (larger is nearer, -Float.MAX_VALUE where it shows
// nothing): of all its triangles, of those facing the camera only, or of those facing away only. On a closed mesh
// whose triangles face outward, the nearest facing one is where a ray enters it and the nearest facing away is where
// it leaves its first solid part.
final class HullDepthMaps {

    static final float NONE = -Float.MAX_VALUE;

    enum Facing {
        ANY, TOWARD, AWAY
    }

    private HullDepthMaps() {
    }

    static float[] nearest(Mesh mesh, HullView view, Facing facing) {
        int width = view.width;
        int height = view.height;
        float[] map = new float[width * height];
        java.util.Arrays.fill(map, NONE);
        float[] p = mesh.positions;
        int count = mesh.vertexCount();
        float[] sx = new float[count];
        float[] sy = new float[count];
        float[] sd = new float[count];
        for (int v = 0; v < count; v++) {
            double toward = view.toward(p[v * 3], p[v * 3 + 2]);
            sx[v] = (float) view.pixelX(view.u(p[v * 3], p[v * 3 + 2]));
            sy[v] = (float) view.pixelY(view.v(p[v * 3 + 1], toward));
            sd[v] = (float) view.depth(p[v * 3 + 1], toward);
        }
        double[] camera = view.towardCamera();
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            int a = t[i];
            int b = t[i + 1];
            int c = t[i + 2];
            if (facing != Facing.ANY && (facingCamera(p, a, b, c, camera) != (facing == Facing.TOWARD))) {
                continue;
            }
            float area = (sy[b] - sy[c]) * (sx[a] - sx[c]) + (sx[c] - sx[b]) * (sy[a] - sy[c]);
            if (Math.abs(area) < 1e-9f) {
                continue;
            }
            int left = Math.max(0, (int) Math.floor(Math.min(sx[a], Math.min(sx[b], sx[c]))));
            int right = Math.min(width - 1, (int) Math.ceil(Math.max(sx[a], Math.max(sx[b], sx[c]))));
            int up = Math.max(0, (int) Math.floor(Math.min(sy[a], Math.min(sy[b], sy[c]))));
            int down = Math.min(height - 1, (int) Math.ceil(Math.max(sy[a], Math.max(sy[b], sy[c]))));
            for (int y = up; y <= down; y++) {
                float py = y + 0.5f;
                for (int x = left; x <= right; x++) {
                    float px = x + 0.5f;
                    float w0 = ((sy[b] - sy[c]) * (px - sx[c]) + (sx[c] - sx[b]) * (py - sy[c])) / area;
                    float w1 = ((sy[c] - sy[a]) * (px - sx[c]) + (sx[a] - sx[c]) * (py - sy[c])) / area;
                    float w2 = 1 - w0 - w1;
                    if (w0 < -1e-5f || w1 < -1e-5f || w2 < -1e-5f) {
                        continue;
                    }
                    float depth = w0 * sd[a] + w1 * sd[b] + w2 * sd[c];
                    int at = y * width + x;
                    if (depth > map[at]) {
                        map[at] = depth;
                    }
                }
            }
        }
        return map;
    }

    private static boolean facingCamera(float[] p, int a, int b, int c, double[] camera) {
        double ux = p[b * 3] - p[a * 3];
        double uy = p[b * 3 + 1] - p[a * 3 + 1];
        double uz = p[b * 3 + 2] - p[a * 3 + 2];
        double vx = p[c * 3] - p[a * 3];
        double vy = p[c * 3 + 1] - p[a * 3 + 1];
        double vz = p[c * 3 + 2] - p[a * 3 + 2];
        double nx = uy * vz - uz * vy;
        double ny = uz * vx - ux * vz;
        double nz = ux * vy - uy * vx;
        return nx * camera[0] + ny * camera[1] + nz * camera[2] > 0;
    }
}
