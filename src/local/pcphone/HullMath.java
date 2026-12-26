package local.pcphone;

// Small grid helpers for the visual hull: growing a 2D mask and blurring a 3D field.
final class HullMath {

    private HullMath() {
    }

    // Every cell within radius (a square) of a true cell.
    static boolean[] dilate(boolean[] mask, int width, int height, int radius) {
        if (radius <= 0) {
            return mask.clone();
        }
        boolean[] rows = new boolean[mask.length];
        for (int y = 0; y < height; y++) {
            int last = Integer.MIN_VALUE / 2;
            for (int x = 0; x < width; x++) {
                if (mask[y * width + x]) {
                    last = x;
                }
                rows[y * width + x] = x - last <= radius;
            }
            last = Integer.MAX_VALUE / 2;
            for (int x = width - 1; x >= 0; x--) {
                if (mask[y * width + x]) {
                    last = x;
                }
                rows[y * width + x] |= last - x <= radius;
            }
        }
        boolean[] grown = new boolean[mask.length];
        for (int x = 0; x < width; x++) {
            int last = Integer.MIN_VALUE / 2;
            for (int y = 0; y < height; y++) {
                if (rows[y * width + x]) {
                    last = y;
                }
                grown[y * width + x] = y - last <= radius;
            }
            last = Integer.MAX_VALUE / 2;
            for (int y = height - 1; y >= 0; y--) {
                if (rows[y * width + x]) {
                    last = y;
                }
                grown[y * width + x] |= last - y <= radius;
            }
        }
        return grown;
    }

    // A 3x3x3 box blur in place (x fastest, then z, then y), cells outside the grid count as 0.
    static void blur(float[] field, int nx, int ny, int nz) {
        float[] line = new float[Math.max(nx, Math.max(ny, nz))];
        for (int y = 0; y < ny; y++) {
            for (int z = 0; z < nz; z++) {
                blurLine(field, (y * nz + z) * nx, 1, nx, line);
            }
        }
        for (int y = 0; y < ny; y++) {
            for (int x = 0; x < nx; x++) {
                blurLine(field, y * nz * nx + x, nx, nz, line);
            }
        }
        for (int z = 0; z < nz; z++) {
            for (int x = 0; x < nx; x++) {
                blurLine(field, z * nx + x, nx * nz, ny, line);
            }
        }
    }

    private static void blurLine(float[] field, int start, int stride, int count, float[] line) {
        for (int i = 0; i < count; i++) {
            line[i] = field[start + i * stride];
        }
        for (int i = 0; i < count; i++) {
            float sum = line[i];
            if (i > 0) {
                sum += line[i - 1];
            }
            if (i + 1 < count) {
                sum += line[i + 1];
            }
            field[start + i * stride] = sum / 3;
        }
    }
}
