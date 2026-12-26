package local.pcphone;

// Draws a figure's mesh (upright: +y up, facing -z) as seen from one angle around it, on the processor: a z-buffer
// with vertex colours and soft two-sided light, drawn at SUPERSAMPLE times the size and averaged down, so the edges
// are smooth and the background stays transparent. Every view has the same size: the figure's full height fills the
// picture and the width spans its widest turn around the vertical axis, which stands at the picture's centre, so a
// figure keeps its size and its feet as the views change. Angle 0 is the side the photo shows; a positive angle is the
// camera moved counterclockwise around the figure seen from above (NpcMath.azimuthDegrees).
final class MeshRaster {

    static final int SUPERSAMPLE = 2;
    private static final float[] LIGHT = normalized(0.3f, 0.5f, 0.8f);
    private static final float AMBIENT = 0.35f;

    static final class Picture {
        final int[] argb;
        final int width;
        final int height;

        Picture(int[] argb, int width, int height) {
            this.argb = argb;
            this.width = width;
            this.height = height;
        }
    }

    private final Mesh mesh;
    private final float[] normals;
    private final float centreX;
    private final float centreZ;
    private final float top;
    private final float bottom;
    private final float reach;

    MeshRaster(Mesh mesh) {
        this.mesh = mesh;
        this.normals = vertexNormals(mesh);
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        float[] p = mesh.positions;
        for (int i = 0; i < p.length; i += 3) {
            minX = Math.min(minX, p[i]);
            maxX = Math.max(maxX, p[i]);
            minY = Math.min(minY, p[i + 1]);
            maxY = Math.max(maxY, p[i + 1]);
            minZ = Math.min(minZ, p[i + 2]);
            maxZ = Math.max(maxZ, p[i + 2]);
        }
        centreX = (minX + maxX) / 2;
        centreZ = (minZ + maxZ) / 2;
        top = maxY;
        bottom = minY;
        float widest = 0;
        for (int i = 0; i < p.length; i += 3) {
            float dx = p[i] - centreX;
            float dz = p[i + 2] - centreZ;
            widest = Math.max(widest, dx * dx + dz * dz);
        }
        reach = (float) Math.sqrt(widest);
    }

    // The picture width for a given height: the same for every angle.
    int widthFor(int height) {
        float tall = top - bottom;
        if (tall <= 0) {
            return 1;
        }
        return Math.max(1, Math.round(height * 2 * reach / tall));
    }

    Picture draw(double angleDegrees, int height) {
        int width = widthFor(height);
        int bigWidth = width * SUPERSAMPLE;
        int bigHeight = height * SUPERSAMPLE;
        float tall = top - bottom;
        float scale = tall <= 0 ? 0 : bigHeight / tall;
        double turn = Math.toRadians(-angleDegrees);
        float cos = (float) Math.cos(turn);
        float sin = (float) Math.sin(turn);
        int count = mesh.vertexCount();
        float[] screenX = new float[count];
        float[] screenY = new float[count];
        float[] depth = new float[count];
        float[] lit = new float[count * 3];
        float[] p = mesh.positions;
        boolean coloured = mesh.colours.length == p.length;
        for (int v = 0; v < count; v++) {
            float fx = -(p[v * 3] - centreX);
            float fz = -(p[v * 3 + 2] - centreZ);
            float x = fx * cos + fz * sin;
            float z = -fx * sin + fz * cos;
            screenX[v] = (x + reach) * scale;
            screenY[v] = (top - p[v * 3 + 1]) * scale;
            depth[v] = z;
            float nfx = -normals[v * 3];
            float nfz = -normals[v * 3 + 2];
            float nx = nfx * cos + nfz * sin;
            float nz = -nfx * sin + nfz * cos;
            float ny = normals[v * 3 + 1];
            float shade = AMBIENT + (1 - AMBIENT) * Math.abs(nx * LIGHT[0] + ny * LIGHT[1] + nz * LIGHT[2]);
            for (int c = 0; c < 3; c++) {
                lit[v * 3 + c] = (coloured ? clamp(mesh.colours[v * 3 + c]) : 0.8f) * shade;
            }
        }
        float[] zBuffer = new float[bigWidth * bigHeight];
        java.util.Arrays.fill(zBuffer, -Float.MAX_VALUE);
        float[] colour = new float[bigWidth * bigHeight * 3];
        boolean[] covered = new boolean[bigWidth * bigHeight];
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            fill(t[i], t[i + 1], t[i + 2], screenX, screenY, depth, lit, bigWidth, bigHeight, zBuffer, colour, covered);
        }
        return new Picture(averaged(colour, covered, width, height), width, height);
    }

    private static void fill(int a, int b, int c, float[] sx, float[] sy, float[] depth, float[] lit, int width, int height,
                             float[] zBuffer, float[] colour, boolean[] covered) {
        float x0 = sx[a];
        float y0 = sy[a];
        float x1 = sx[b];
        float y1 = sy[b];
        float x2 = sx[c];
        float y2 = sy[c];
        float area = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(area) < 1e-9f) {
            return;
        }
        int left = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int right = Math.min(width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int up = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int down = Math.min(height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        for (int y = up; y <= down; y++) {
            float py = y + 0.5f;
            for (int x = left; x <= right; x++) {
                float px = x + 0.5f;
                float w0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / area;
                float w1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / area;
                float w2 = 1 - w0 - w1;
                if (w0 < -1e-5f || w1 < -1e-5f || w2 < -1e-5f) {
                    continue;
                }
                float z = w0 * depth[a] + w1 * depth[b] + w2 * depth[c];
                int at = y * width + x;
                if (z <= zBuffer[at]) {
                    continue;
                }
                zBuffer[at] = z;
                covered[at] = true;
                for (int ch = 0; ch < 3; ch++) {
                    colour[at * 3 + ch] = w0 * lit[a * 3 + ch] + w1 * lit[b * 3 + ch] + w2 * lit[c * 3 + ch];
                }
            }
        }
    }

    private static int[] averaged(float[] colour, boolean[] covered, int width, int height) {
        int bigWidth = width * SUPERSAMPLE;
        int samples = SUPERSAMPLE * SUPERSAMPLE;
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float r = 0;
                float g = 0;
                float b = 0;
                int hits = 0;
                for (int dy = 0; dy < SUPERSAMPLE; dy++) {
                    for (int dx = 0; dx < SUPERSAMPLE; dx++) {
                        int at = (y * SUPERSAMPLE + dy) * bigWidth + x * SUPERSAMPLE + dx;
                        if (covered[at]) {
                            r += colour[at * 3];
                            g += colour[at * 3 + 1];
                            b += colour[at * 3 + 2];
                            hits++;
                        }
                    }
                }
                if (hits == 0) {
                    continue;
                }
                int alpha = Math.round(255f * hits / samples);
                argb[y * width + x] = alpha << 24 | channel(r / hits) << 16 | channel(g / hits) << 8 | channel(b / hits);
            }
        }
        return argb;
    }

    private static int channel(float value) {
        return Math.round(clamp(value) * 255);
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private static float[] vertexNormals(Mesh mesh) {
        float[] p = mesh.positions;
        float[] normals = new float[p.length];
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            int a = t[i] * 3;
            int b = t[i + 1] * 3;
            int c = t[i + 2] * 3;
            float ux = p[b] - p[a];
            float uy = p[b + 1] - p[a + 1];
            float uz = p[b + 2] - p[a + 2];
            float vx = p[c] - p[a];
            float vy = p[c + 1] - p[a + 1];
            float vz = p[c + 2] - p[a + 2];
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            for (int corner : new int[] {a, b, c}) {
                normals[corner] += nx;
                normals[corner + 1] += ny;
                normals[corner + 2] += nz;
            }
        }
        for (int i = 0; i < normals.length; i += 3) {
            float length = (float) Math.sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2]);
            if (length > 0) {
                normals[i] /= length;
                normals[i + 1] /= length;
                normals[i + 2] /= length;
            }
        }
        return normals;
    }

    private static float[] normalized(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[] {x / length, y / length, z / length};
    }
}
