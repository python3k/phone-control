package local.pcphone;

// The picture TripoSR reads, made from a figure's cut-out as upstream prepares it (and the phone trial did): trimmed
// to its visible pixels, centred on a square so the figure fills FOREGROUND of its longest side, laid on mid grey
// through its alpha and averaged down to SIZE pixels a side. Kept as RGB bytes (SIZE * SIZE * 3, row by row) for the
// trip to the build process; floats() gives the model's 1 x 3 x SIZE x SIZE input from 0 to 1.
final class TriposrInput {

    static final int SIZE = 512;
    static final double FOREGROUND = 0.85;
    private static final float GREY = 0.5f;

    private TriposrInput() {
    }

    // null when the cut-out has no visible pixel.
    static byte[] fromCutout(int[] argb, int width, int height) {
        int left = width;
        int top = height;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((argb[y * width + x] >>> 24) > 0) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        if (right < 0) {
            return null;
        }
        int cropWidth = right - left + 1;
        int cropHeight = bottom - top + 1;
        int side = (int) (Math.max(cropWidth, cropHeight) / FOREGROUND);
        int offsetX = (side - cropWidth) / 2;
        int offsetY = (side - cropHeight) / 2;
        byte[] rgb = new byte[SIZE * SIZE * 3];
        double step = (double) side / SIZE;
        float[] sum = new float[3];
        for (int oy = 0; oy < SIZE; oy++) {
            int y0 = (int) Math.floor(oy * step);
            int y1 = Math.max(y0 + 1, (int) Math.floor((oy + 1) * step));
            for (int ox = 0; ox < SIZE; ox++) {
                int x0 = (int) Math.floor(ox * step);
                int x1 = Math.max(x0 + 1, (int) Math.floor((ox + 1) * step));
                sum[0] = 0;
                sum[1] = 0;
                sum[2] = 0;
                for (int sy = y0; sy < y1; sy++) {
                    for (int sx = x0; sx < x1; sx++) {
                        int cx = sx - offsetX;
                        int cy = sy - offsetY;
                        int pixel = cx >= 0 && cy >= 0 && cx < cropWidth && cy < cropHeight ? argb[(top + cy) * width + left + cx] : 0;
                        float alpha = (pixel >>> 24) / 255f;
                        sum[0] += ((pixel >> 16) & 0xFF) / 255f * alpha + (1 - alpha) * GREY;
                        sum[1] += ((pixel >> 8) & 0xFF) / 255f * alpha + (1 - alpha) * GREY;
                        sum[2] += (pixel & 0xFF) / 255f * alpha + (1 - alpha) * GREY;
                    }
                }
                int samples = (y1 - y0) * (x1 - x0);
                int at = (oy * SIZE + ox) * 3;
                for (int c = 0; c < 3; c++) {
                    rgb[at + c] = (byte) Math.round(Math.max(0, Math.min(1, sum[c] / samples)) * 255);
                }
            }
        }
        return rgb;
    }

    static float[] floats(byte[] rgb) {
        int plane = SIZE * SIZE;
        float[] chw = new float[3 * plane];
        for (int i = 0; i < plane; i++) {
            for (int c = 0; c < 3; c++) {
                chw[c * plane + i] = (rgb[i * 3 + c] & 0xFF) / 255f;
            }
        }
        return chw;
    }
}
