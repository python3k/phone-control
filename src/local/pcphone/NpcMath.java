package local.pcphone;

// The numbers behind NPCs, without Android types: the cut-out model's input and mask (as rembg prepares U2-Net), the
// trim to the figure, the upright billboard an anchored figure becomes in a camera picture, and which of its views
// faces the camera. Pixels are ARGB ints; picture points are shares (0..1) of the upright picture.
final class NpcMath {

    static final int MODEL_SIZE = 320;
    static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    static final float[] STD = {0.229f, 0.224f, 0.225f};
    static final float HAZE = 0.06f;
    static final float SOLID = 0.94f;
    static final int TRIM_ALPHA = 8;

    // Feet and head of a figure in the upright picture, and its width as a share of its height on screen.
    static final class Billboard {
        final double feetX;
        final double feetY;
        final double headX;
        final double headY;
        final double distanceM;

        Billboard(double feetX, double feetY, double headX, double headY, double distanceM) {
            this.feetX = feetX;
            this.feetY = feetY;
            this.headX = headX;
            this.headY = headY;
            this.distanceM = distanceM;
        }
    }

    private NpcMath() {
    }

    // rembg's normalize: each channel divided by the brightest channel value of the resized picture, then the
    // ImageNet mean and deviation; planar (1, 3, size, size).
    static float[] modelInput(int[] pixels, int size) {
        int brightest = 0;
        for (int pixel : pixels) {
            brightest = Math.max(brightest, Math.max((pixel >> 16) & 0xFF, Math.max((pixel >> 8) & 0xFF, pixel & 0xFF)));
        }
        float scale = 1f / Math.max(brightest, 1e-6f);
        int plane = size * size;
        float[] input = new float[3 * plane];
        for (int i = 0; i < plane; i++) {
            int pixel = pixels[i];
            input[i] = (((pixel >> 16) & 0xFF) * scale - MEAN[0]) / STD[0];
            input[plane + i] = (((pixel >> 8) & 0xFF) * scale - MEAN[1]) / STD[1];
            input[2 * plane + i] = ((pixel & 0xFF) * scale - MEAN[2]) / STD[2];
        }
        return input;
    }

    // The model's first output, channel 0, stretched to 0..1 (rembg's min-max).
    static float[] normalizedMask(float[] prediction) {
        float low = Float.MAX_VALUE;
        float high = -Float.MAX_VALUE;
        for (float value : prediction) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        float range = high - low;
        float[] mask = new float[prediction.length];
        for (int i = 0; i < mask.length; i++) {
            mask[i] = range <= 0 ? 0f : (prediction[i] - low) / range;
        }
        return mask;
    }

    // The mask scaled to the picture with bilinear filtering, kept soft: only the faint haze near 0 and the last
    // shades near 1 are pulled to clear and solid, so edges and hair keep their partial alpha.
    static int[] alphaFor(float[] mask, int maskWidth, int maskHeight, int width, int height) {
        int[] alpha = new int[width * height];
        double stepX = (double) maskWidth / width;
        double stepY = (double) maskHeight / height;
        for (int y = 0; y < height; y++) {
            double my = Math.max(0, Math.min(maskHeight - 1, (y + 0.5) * stepY - 0.5));
            int y0 = (int) Math.floor(my);
            int y1 = Math.min(maskHeight - 1, y0 + 1);
            double fy = my - y0;
            for (int x = 0; x < width; x++) {
                double mx = Math.max(0, Math.min(maskWidth - 1, (x + 0.5) * stepX - 0.5));
                int x0 = (int) Math.floor(mx);
                int x1 = Math.min(maskWidth - 1, x0 + 1);
                double fx = mx - x0;
                double top = mask[y0 * maskWidth + x0] * (1 - fx) + mask[y0 * maskWidth + x1] * fx;
                double bottom = mask[y1 * maskWidth + x0] * (1 - fx) + mask[y1 * maskWidth + x1] * fx;
                alpha[y * width + x] = softAlpha(top * (1 - fy) + bottom * fy);
            }
        }
        return alpha;
    }

    static int softAlpha(double maskValue) {
        double ramp = (maskValue - HAZE) / (SOLID - HAZE);
        return (int) Math.round(Math.max(0, Math.min(1, ramp)) * 255);
    }

    // The pixels with their new alpha; colour kept as it was.
    static int[] withAlpha(int[] pixels, int[] alpha) {
        int[] out = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            out[i] = (alpha[i] << 24) | (pixels[i] & 0x00FFFFFF);
        }
        return out;
    }

    // left, top, right, bottom (right and bottom exclusive) of the pixels at least TRIM_ALPHA opaque; null when none.
    static int[] trimBounds(int[] alpha, int width, int height) {
        int left = width;
        int top = height;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (alpha[y * width + x] >= TRIM_ALPHA) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        return right < 0 ? null : new int[] {left, top, right + 1, bottom + 1};
    }

    // An upright figure heightM tall standing on the world point feet (world y is up, as ARCore keeps it), seen
    // through this pose and camera model; null when its feet or head lie behind the camera.
    static Billboard billboard(float[] feet, double heightM, float[] pose, ArCameraModel model, int turn) {
        float[] head = {feet[0], (float) (feet[1] + heightM), feet[2]};
        double[] feetSensor = ArMath.project(feet, model, pose);
        double[] headSensor = ArMath.project(head, model, pose);
        if (feetSensor == null || headSensor == null) {
            return null;
        }
        double[] feetUp = ArMath.sensorToUpright(feetSensor[0], feetSensor[1], turn);
        double[] headUp = ArMath.sensorToUpright(headSensor[0], headSensor[1], turn);
        float[] camera = ArMath.translation(pose);
        double dx = feet[0] - camera[0];
        double dy = feet[1] - camera[1];
        double dz = feet[2] - camera[2];
        return new Billboard(feetUp[0], feetUp[1], headUp[0], headUp[1], Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    // The head turned around the feet by leanDegrees in the screen plane (positive turns clockwise on screen, y down).
    static double[] leanedHead(double feetX, double feetY, double headX, double headY, double leanDegrees) {
        double turn = Math.toRadians(leanDegrees);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        double ax = headX - feetX;
        double ay = headY - feetY;
        return new double[] {feetX + ax * cos - ay * sin, feetY + ax * sin + ay * cos};
    }

    // The sprite's rectangle on screen, widthPerHeight as wide as it is tall, leaned around its feet: head left, head
    // right, feet right, feet left as x, y pairs (the cut-out's top left, top right, bottom right, bottom left). The
    // canvas, the GL quad and the grab area all use these corners.
    static double[] spriteCorners(double feetX, double feetY, double headX, double headY, double widthPerHeight,
                                  double leanDegrees) {
        double[] head = leanedHead(feetX, feetY, headX, headY, leanDegrees);
        double ax = head[0] - feetX;
        double ay = head[1] - feetY;
        double rightX = -ay * widthPerHeight / 2;
        double rightY = ax * widthPerHeight / 2;
        return new double[] {
            head[0] - rightX, head[1] - rightY,
            head[0] + rightX, head[1] + rightY,
            feetX + rightX, feetY + rightY,
            feetX - rightX, feetY - rightY,
        };
    }

    // Whether a picture point (in pixels) falls on the billboard drawn widthPerHeight as wide as it is tall; all in
    // pixels of the same picture.
    static boolean covers(double feetX, double feetY, double headX, double headY, double widthPerHeight, double x, double y) {
        return coversNear(feetX, feetY, headX, headY, widthPerHeight, x, y, 0);
    }

    static boolean coversNear(double feetX, double feetY, double headX, double headY, double widthPerHeight, double x, double y,
                              double margin) {
        return coversNear(spriteCorners(feetX, feetY, headX, headY, widthPerHeight, 0), x, y, margin);
    }

    // Whether a point lies on the rectangle of spriteCorners, or within margin (picture pixels) of it.
    static boolean coversNear(double[] corners, double x, double y, double margin) {
        double feetX = (corners[4] + corners[6]) / 2;
        double feetY = (corners[5] + corners[7]) / 2;
        double ax = (corners[0] + corners[2]) / 2 - feetX;
        double ay = (corners[1] + corners[3]) / 2 - feetY;
        double length = Math.sqrt(ax * ax + ay * ay);
        if (length <= 0) {
            return false;
        }
        double halfWidth = Math.hypot(corners[2] - corners[0], corners[3] - corners[1]) / 2;
        double along = ((x - feetX) * ax + (y - feetY) * ay) / length;
        double across = Math.abs((x - feetX) * ay - (y - feetY) * ax) / length;
        return along >= -margin && along <= length + margin && across <= halfWidth + margin;
    }

    // Compass-like angle (0..360) of the camera around the figure on the ground plane.
    static double azimuthDegrees(float[] figure, float[] camera) {
        double degrees = Math.toDegrees(Math.atan2(camera[0] - figure[0], camera[2] - figure[2]));
        return (degrees % 360 + 360) % 360;
    }

    // The index of the view whose angle lies nearest (around the circle) to the camera's angle; -1 when none.
    static int nearestView(double[] viewAngles, double cameraAngle) {
        int best = -1;
        double bestGap = Double.MAX_VALUE;
        for (int i = 0; i < viewAngles.length; i++) {
            double gap = Math.abs(((cameraAngle - viewAngles[i]) % 360 + 540) % 360 - 180);
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        return best;
    }

    // What a figure ready to place says, by AR's state; a tap before tracking is kept and placed once AR tracks.
    static String readyText(ArStatus.Mode mode, String reason) {
        switch (mode) {
            case TRACKING:
                return NpcStage.READY_TEXT;
            case UNAVAILABLE:
                return NpcStage.UNAVAILABLE_TEXT + (reason == null || reason.isEmpty() ? "ARCore failed" : reason);
            case LOST:
            case PAUSED:
            case MOVING:
                return ArStatus.chip(mode, reason, 0);
            default:
                return ArStatus.STARTING_TEXT;
        }
    }
}
