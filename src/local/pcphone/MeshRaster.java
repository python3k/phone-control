package local.pcphone;

// Draws a figure's mesh (upright: +y up, facing -z) as seen from one angle around it, on the processor: a z-buffer
// with vertex colours and soft two-sided light, drawn at SUPERSAMPLE times the size and averaged down, so the edges
// are smooth and the background stays transparent. Every view has the same size: the figure's full height fills the
// picture and the width spans its widest turn around the vertical axis, which stands at the picture's centre, so a
// figure keeps its size and its feet as the views change. Angle 0 is the side the photo shows; a positive angle is the
// camera moved counterclockwise around the figure seen from above (NpcMath.azimuthDegrees). A view from above or
// below (elevation, degrees, + from above) is drawn straight on (orthographic); its picture holds the figure's
// bounding cylinder at that elevation, so all views at one elevation line up, and it is centred in the given width.
final class MeshRaster {

    static final int SUPERSAMPLE = 2;
    static final float[] LIGHT = normalized(0.3f, 0.5f, 0.8f);
    static final float AMBIENT = 0.35f;
    static final float GREY = 0.8f;

    // Colours one point of the surface (world position and unit normal, the mesh's own frame) as 0xRRGGBB, for a
    // mesh whose colour comes from elsewhere than its vertices (HullPaint: the photos).
    interface Surface {
        int rgb(float x, float y, float z, float nx, float ny, float nz);
    }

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
    private final boolean shaded;
    private final MeshTexels texels;
    private final int[] triangleMaterials;
    private final float[] normals;
    private final float centreX;
    private final float centreZ;
    private final float top;
    private final float bottom;
    private final float reach;

    MeshRaster(Mesh mesh) {
        this(mesh, true);
    }

    // shaded false: the vertex colours as they are, without the soft light (a mesh painted from photos).
    MeshRaster(Mesh mesh, boolean shaded) {
        this(mesh, shaded, null);
    }

    // texels: the pictures of a textured mesh (a GLB), sampled at each pixel's texture coordinates; null for vertex
    // colours only.
    MeshRaster(Mesh mesh, boolean shaded, MeshTexels texels) {
        this.mesh = mesh;
        this.shaded = shaded;
        this.texels = texels != null && mesh.textured() ? texels : null;
        this.triangleMaterials = this.texels != null ? mesh.triangleMaterials() : null;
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

    // The width that holds the figure at every one of the elevations at this height.
    int widthFor(int height, double[] elevations) {
        int widest = 1;
        for (double elevation : elevations) {
            widest = Math.max(widest, ownWidth(height, elevation));
        }
        return widest;
    }

    private int ownWidth(int height, double elevationDegrees) {
        float tall = spanAt(elevationDegrees);
        if (tall <= 0) {
            return 1;
        }
        return Math.max(1, Math.round(height * 2 * reach / tall));
    }

    // The picture's top, in the view's upward direction, of the bounding cylinder at this elevation.
    private float topAt(double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        // Past the top (|elevation| > 90) the figure is seen upside down: its bottom is then the picture's top.
        return (float) (Math.max(top * Math.cos(e), bottom * Math.cos(e)) + reach * Math.abs(Math.sin(e)));
    }

    private float spanAt(double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        return (float) ((top - bottom) * Math.abs(Math.cos(e)) + 2 * reach * Math.abs(Math.sin(e)));
    }

    Picture draw(double angleDegrees, int height) {
        return draw(angleDegrees, 0, height, widthFor(height));
    }

    Picture draw(double angleDegrees, double elevationDegrees, int height, int width) {
        if (texels != null) {
            return drawTextured(angleDegrees, elevationDegrees, height, width);
        }
        Screen screen = project(angleDegrees, elevationDegrees, height, width, true);
        int bigWidth = width * SUPERSAMPLE;
        int bigHeight = height * SUPERSAMPLE;
        float[] zBuffer = new float[bigWidth * bigHeight];
        java.util.Arrays.fill(zBuffer, -Float.MAX_VALUE);
        float[] colour = new float[bigWidth * bigHeight * 3];
        boolean[] covered = new boolean[bigWidth * bigHeight];
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            fill(t[i], t[i + 1], t[i + 2], screen.x, screen.y, screen.depth, screen.lit, bigWidth, bigHeight, zBuffer, colour, covered);
        }
        return new Picture(averaged(colour, covered, width, height), width, height);
    }

    // As draw, but each pixel is coloured by the surface at the point it shows (one point per pixel, the first covered
    // sample), unlit; the edges stay smooth by coverage.
    Picture draw(double angleDegrees, double elevationDegrees, int height, int width, Surface surface) {
        Screen screen = project(angleDegrees, elevationDegrees, height, width, false);
        int bigWidth = width * SUPERSAMPLE;
        int bigHeight = height * SUPERSAMPLE;
        float[] zBuffer = new float[bigWidth * bigHeight];
        java.util.Arrays.fill(zBuffer, -Float.MAX_VALUE);
        int[] shown = new int[bigWidth * bigHeight];
        java.util.Arrays.fill(shown, -1);
        float[] first = new float[bigWidth * bigHeight];
        float[] second = new float[bigWidth * bigHeight];
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            fillIds(i / 3, t[i], t[i + 1], t[i + 2], screen.x, screen.y, screen.depth, bigWidth, bigHeight, zBuffer, shown, first, second);
        }
        int[] argb = new int[width * height];
        int samples = SUPERSAMPLE * SUPERSAMPLE;
        float[] p = mesh.positions;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int hits = 0;
                int pick = -1;
                for (int dy = 0; dy < SUPERSAMPLE; dy++) {
                    for (int dx = 0; dx < SUPERSAMPLE; dx++) {
                        int at = (y * SUPERSAMPLE + dy) * bigWidth + x * SUPERSAMPLE + dx;
                        if (shown[at] >= 0) {
                            hits++;
                            if (pick < 0) {
                                pick = at;
                            }
                        }
                    }
                }
                if (hits == 0) {
                    continue;
                }
                int triangle = shown[pick];
                float w0 = first[pick];
                float w1 = second[pick];
                float w2 = 1 - w0 - w1;
                int a = t[triangle * 3] * 3;
                int b = t[triangle * 3 + 1] * 3;
                int c = t[triangle * 3 + 2] * 3;
                float nx = w0 * normals[a] + w1 * normals[b] + w2 * normals[c];
                float ny = w0 * normals[a + 1] + w1 * normals[b + 1] + w2 * normals[c + 1];
                float nz = w0 * normals[a + 2] + w1 * normals[b + 2] + w2 * normals[c + 2];
                float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length > 0) {
                    nx /= length;
                    ny /= length;
                    nz /= length;
                }
                int rgb = surface.rgb(w0 * p[a] + w1 * p[b] + w2 * p[c], w0 * p[a + 1] + w1 * p[b + 1] + w2 * p[c + 1],
                    w0 * p[a + 2] + w1 * p[b + 2] + w2 * p[c + 2], nx, ny, nz);
                argb[y * width + x] = Math.round(255f * hits / samples) << 24 | (rgb & 0xFFFFFF);
            }
        }
        return new Picture(argb, width, height);
    }

    // As draw, each sample coloured by the picture at its texture coordinates times its vertex colour and soft light;
    // the edges stay smooth by averaging the covered samples.
    private Picture drawTextured(double angleDegrees, double elevationDegrees, int height, int width) {
        Screen screen = project(angleDegrees, elevationDegrees, height, width, true);
        int bigWidth = width * SUPERSAMPLE;
        int bigHeight = height * SUPERSAMPLE;
        float[] zBuffer = new float[bigWidth * bigHeight];
        java.util.Arrays.fill(zBuffer, -Float.MAX_VALUE);
        int[] shown = new int[bigWidth * bigHeight];
        java.util.Arrays.fill(shown, -1);
        float[] first = new float[bigWidth * bigHeight];
        float[] second = new float[bigWidth * bigHeight];
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            fillIds(i / 3, t[i], t[i + 1], t[i + 2], screen.x, screen.y, screen.depth, bigWidth, bigHeight, zBuffer, shown, first, second);
        }
        float[] colour = new float[bigWidth * bigHeight * 3];
        boolean[] covered = new boolean[bigWidth * bigHeight];
        float[] uv = mesh.uvs;
        for (int at = 0; at < shown.length; at++) {
            int triangle = shown[at];
            if (triangle < 0) {
                continue;
            }
            float w0 = first[at];
            float w1 = second[at];
            float w2 = 1 - w0 - w1;
            int a = t[triangle * 3];
            int b = t[triangle * 3 + 1];
            int c = t[triangle * 3 + 2];
            int rgb = texels.rgb(triangleMaterials[triangle], w0 * uv[a * 2] + w1 * uv[b * 2] + w2 * uv[c * 2],
                w0 * uv[a * 2 + 1] + w1 * uv[b * 2 + 1] + w2 * uv[c * 2 + 1]);
            covered[at] = true;
            for (int ch = 0; ch < 3; ch++) {
                float lit = w0 * screen.lit[a * 3 + ch] + w1 * screen.lit[b * 3 + ch] + w2 * screen.lit[c * 3 + ch];
                colour[at * 3 + ch] = lit * ((rgb >> (16 - 8 * ch)) & 0xFF) / 255f;
            }
        }
        return new Picture(averaged(colour, covered, width, height), width, height);
    }

    private static final class Screen {
        final float[] x;
        final float[] y;
        final float[] depth;
        final float[] lit;

        Screen(float[] x, float[] y, float[] depth, float[] lit) {
            this.x = x;
            this.y = y;
            this.depth = depth;
            this.lit = lit;
        }
    }

    // Every vertex on the supersampled picture (x right, y down, depth larger nearer), with its lit colour if asked.
    private Screen project(double angleDegrees, double elevationDegrees, int height, int width, boolean light) {
        int bigHeight = height * SUPERSAMPLE;
        float tall = spanAt(elevationDegrees);
        float scale = tall <= 0 ? 0 : bigHeight / tall;
        float upper = topAt(elevationDegrees);
        float shift = (width - ownWidth(height, elevationDegrees)) / 2 * SUPERSAMPLE;
        double turn = Math.toRadians(-angleDegrees);
        float cos = (float) Math.cos(turn);
        float sin = (float) Math.sin(turn);
        double tilt = Math.toRadians(elevationDegrees);
        float tiltCos = (float) Math.cos(tilt);
        float tiltSin = (float) Math.sin(tilt);
        int count = mesh.vertexCount();
        float[] screenX = new float[count];
        float[] screenY = new float[count];
        float[] depth = new float[count];
        float[] lit = light ? new float[count * 3] : null;
        float[] p = mesh.positions;
        boolean coloured = mesh.colours.length == p.length;
        for (int v = 0; v < count; v++) {
            float fx = -(p[v * 3] - centreX);
            float fz = -(p[v * 3 + 2] - centreZ);
            float x = fx * cos + fz * sin;
            float toward = -fx * sin + fz * cos;
            float y = p[v * 3 + 1];
            screenX[v] = (x + reach) * scale + shift;
            screenY[v] = (upper - (y * tiltCos - toward * tiltSin)) * scale;
            depth[v] = toward * tiltCos + y * tiltSin;
            if (!light) {
                continue;
            }
            float nfx = -normals[v * 3];
            float nfz = -normals[v * 3 + 2];
            float nx = nfx * cos + nfz * sin;
            float nToward = -nfx * sin + nfz * cos;
            float nUp = normals[v * 3 + 1];
            float ny = nUp * tiltCos - nToward * tiltSin;
            float nz = nToward * tiltCos + nUp * tiltSin;
            float shade = shaded ? AMBIENT + (1 - AMBIENT) * Math.abs(nx * LIGHT[0] + ny * LIGHT[1] + nz * LIGHT[2]) : 1;
            for (int c = 0; c < 3; c++) {
                lit[v * 3 + c] = (coloured ? clamp(mesh.colours[v * 3 + c]) : GREY) * shade;
            }
        }
        return new Screen(screenX, screenY, depth, lit);
    }

    // As fill, but keeps which triangle each sample shows and the sample's first two barycentric weights.
    private static void fillIds(int triangle, int a, int b, int c, float[] sx, float[] sy, float[] depth, int width, int height,
                                float[] zBuffer, int[] shown, float[] first, float[] second) {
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
                shown[at] = triangle;
                first[at] = w0;
                second[at] = w1;
            }
        }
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

    static float[] vertexNormals(Mesh mesh) {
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
