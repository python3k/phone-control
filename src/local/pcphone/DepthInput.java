package local.pcphone;

// Depth Anything V2's input and output, without Android types (preprocessor_config.json of the onnx-community
// export): a cut-out is laid on a background of the ImageNet mean colour (zero after normalising), framed by a margin
// of PAD_FRACTION, resized so its long side is SIZE and both sides are multiples of PATCH, scaled to 0..1 and
// normalised with the ImageNet mean and deviation, planar RGB. The model's output (relative inverse depth, larger is
// nearer, the size of its input) is sampled back onto the cut-out's own pixels.
final class DepthInput {

    static final int SIZE = 518;
    static final int PATCH = 14;
    static final double PAD_FRACTION = 0.06;
    static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    static final float[] STD = {0.229f, 0.224f, 0.225f};

    final float[] pixels;
    final int width;
    final int height;
    final int viewWidth;
    final int viewHeight;
    final double pad;

    private DepthInput(float[] pixels, int width, int height, int viewWidth, int viewHeight, double pad) {
        this.pixels = pixels;
        this.width = width;
        this.height = height;
        this.viewWidth = viewWidth;
        this.viewHeight = viewHeight;
        this.pad = pad;
    }

    // The nearest multiple of PATCH, at least PATCH.
    static int multipleOfPatch(double size) {
        return Math.max(PATCH, (int) Math.round(size / PATCH) * PATCH);
    }

    static DepthInput of(int[] argb, int viewWidth, int viewHeight) {
        double pad = PAD_FRACTION * Math.max(viewWidth, viewHeight);
        double framedWidth = viewWidth + 2 * pad;
        double framedHeight = viewHeight + 2 * pad;
        double fit = SIZE / Math.max(framedWidth, framedHeight);
        int width = multipleOfPatch(framedWidth * fit);
        int height = multipleOfPatch(framedHeight * fit);
        float[] rgb = composited(argb);
        float[] pixels = new float[3 * width * height];
        int plane = width * height;
        float[] sample = new float[3];
        for (int y = 0; y < height; y++) {
            double sy = (y + 0.5) * framedHeight / height - 0.5 - pad;
            for (int x = 0; x < width; x++) {
                double sx = (x + 0.5) * framedWidth / width - 0.5 - pad;
                bilinearRgb(rgb, viewWidth, viewHeight, sx, sy, sample);
                int at = y * width + x;
                for (int c = 0; c < 3; c++) {
                    pixels[c * plane + at] = (sample[c] - MEAN[c]) / STD[c];
                }
            }
        }
        return new DepthInput(pixels, width, height, viewWidth, viewHeight, pad);
    }

    // The model's output (outWidth x outHeight over the framed picture) at every pixel centre of the cut-out.
    float[] toView(float[] output, int outWidth, int outHeight) {
        double framedWidth = viewWidth + 2 * pad;
        double framedHeight = viewHeight + 2 * pad;
        float[] view = new float[viewWidth * viewHeight];
        for (int y = 0; y < viewHeight; y++) {
            double oy = (y + 0.5 + pad) * outHeight / framedHeight - 0.5;
            for (int x = 0; x < viewWidth; x++) {
                double ox = (x + 0.5 + pad) * outWidth / framedWidth - 0.5;
                view[y * viewWidth + x] = (float) bilinear(output, outWidth, outHeight, ox, oy);
            }
        }
        return view;
    }

    // Per pixel r, g, b from 0 to 1 over the mean colour by alpha.
    private static float[] composited(int[] argb) {
        float[] rgb = new float[argb.length * 3];
        for (int i = 0; i < argb.length; i++) {
            int pixel = argb[i];
            float alpha = (pixel >>> 24) / 255f;
            rgb[i * 3] = ((pixel >> 16) & 0xFF) / 255f * alpha + MEAN[0] * (1 - alpha);
            rgb[i * 3 + 1] = ((pixel >> 8) & 0xFF) / 255f * alpha + MEAN[1] * (1 - alpha);
            rgb[i * 3 + 2] = (pixel & 0xFF) / 255f * alpha + MEAN[2] * (1 - alpha);
        }
        return rgb;
    }

    // Outside the picture is the background (the mean colour).
    private static void bilinearRgb(float[] rgb, int width, int height, double x, double y, float[] out) {
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        double ax = x - left;
        double ay = y - top;
        for (int c = 0; c < 3; c++) {
            double sum = 0;
            for (int dy = 0; dy < 2; dy++) {
                for (int dx = 0; dx < 2; dx++) {
                    int px = left + dx;
                    int py = top + dy;
                    double share = (dx == 0 ? 1 - ax : ax) * (dy == 0 ? 1 - ay : ay);
                    boolean in = px >= 0 && py >= 0 && px < width && py < height;
                    sum += share * (in ? rgb[(py * width + px) * 3 + c] : MEAN[c]);
                }
            }
            out[c] = (float) sum;
        }
    }

    // Edges repeat outward.
    static double bilinear(float[] values, int width, int height, double x, double y) {
        double cx = Math.max(0, Math.min(width - 1, x));
        double cy = Math.max(0, Math.min(height - 1, y));
        int left = Math.min(width - 2 < 0 ? 0 : width - 2, (int) Math.floor(cx));
        int top = Math.min(height - 2 < 0 ? 0 : height - 2, (int) Math.floor(cy));
        int right = Math.min(width - 1, left + 1);
        int bottom = Math.min(height - 1, top + 1);
        double ax = cx - left;
        double ay = cy - top;
        double upper = values[top * width + left] * (1 - ax) + values[top * width + right] * ax;
        double lower = values[bottom * width + left] * (1 - ax) + values[bottom * width + right] * ax;
        return upper * (1 - ay) + lower * ay;
    }
}
