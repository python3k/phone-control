package local.pcphone;

// The numbers behind NPCs, without Android types: the cut-out model's input and mask (as rembg prepares U2-Net), the
// trim to the figure, the flat sprite facing the screen an anchored figure becomes in a camera picture, and which of
// its views faces the camera. Pixels are ARGB ints; picture points are shares (0..1) of the upright picture.
final class NpcMath {

    static final int MODEL_SIZE = 320;
    static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    static final float[] STD = {0.229f, 0.224f, 0.225f};
    static final float HAZE = 0.06f;
    static final float SOLID = 0.94f;
    static final int TRIM_ALPHA = 8;

    // Feet and head of a figure in the upright picture (shares), and the screen's up for it: world up as the camera
    // sees it at the picture's centre, a unit direction in picture pixels (y down), which follows the phone's roll but
    // not the perspective of a pitched camera.
    static final class Billboard {
        final double feetX;
        final double feetY;
        final double headX;
        final double headY;
        final double distanceM;
        final double upX;
        final double upY;

        Billboard(double feetX, double feetY, double headX, double headY, double distanceM, double upX, double upY) {
            this.feetX = feetX;
            this.feetY = feetY;
            this.headX = headX;
            this.headY = headY;
            this.distanceM = distanceM;
            this.upX = upX;
            this.upY = upY;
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
        double[] up = screenUp(pose, model, turn, feetUp, headUp);
        return new Billboard(feetUp[0], feetUp[1], headUp[0], headUp[1], Math.sqrt(dx * dx + dy * dy + dz * dz), up[0], up[1]);
    }

    // World up seen at the picture's centre, as a unit direction in upright picture pixels; the feet-to-head line when
    // the camera looks straight up or down.
    static double[] screenUp(float[] pose, ArCameraModel model, int turn, double[] feetUp, double[] headUp) {
        boolean sideways = ((turn % 180) + 180) % 180 != 0;
        double width = sideways ? model.height : model.width;
        double height = sideways ? model.width : model.height;
        double step = 0.01;
        double[] centre = ArMath.sensorToUpright(model.cx, model.cy, turn);
        double[] above = ArMath.sensorToUpright(model.cx + model.fx * pose[1] * step, model.cy - model.fy * pose[5] * step, turn);
        double x = (above[0] - centre[0]) * width;
        double y = (above[1] - centre[1]) * height;
        double length = Math.hypot(x, y);
        if (length < step * 0.05 * Math.min(width * model.fx, height * model.fy)) {
            x = (headUp[0] - feetUp[0]) * width;
            y = (headUp[1] - feetUp[1]) * height;
            length = Math.hypot(x, y);
            if (length <= 0) {
                return new double[] {0, -1};
            }
        }
        return new double[] {x / length, y / length};
    }

    // The flat rectangle a figure is drawn in, facing the screen (no perspective): its bottom centre on the feet, as
    // tall as the feet-to-head line, standing along the screen's up (upX, upY), widthPerHeight as wide. Bottom left,
    // bottom right, top left, top right (x and y each), in the pixels the points are given in (any uniform scale of
    // the picture's pixels).
    static float[] spriteCorners(double feetX, double feetY, double headX, double headY, double upX, double upY, double widthPerHeight) {
        return spriteCorners(feetX, feetY, headX, headY, upX, upY, widthPerHeight, 0);
    }

    // As above, then turned around the feet by leanDegrees in the screen plane (positive turns clockwise on screen, y
    // down): the figure's lean. GL, the Canvas and the grab area all draw and test these corners.
    static float[] spriteCorners(double feetX, double feetY, double headX, double headY, double upX, double upY, double widthPerHeight,
                                 double leanDegrees) {
        return spriteCorners(feetX, feetY, headX, headY, upX, upY, widthPerHeight, leanDegrees, 0, 0);
    }

    // As above, with the picture moved so a point above its bottom centre stands on the feet: footDown of its height up
    // and footAcross of its width to the right (NpcGround.Contact: the figure's bottom centre in a cut-out with a margin under it).
    // The lean turns around that point.
    static float[] spriteCorners(double feetX, double feetY, double headX, double headY, double upX, double upY, double widthPerHeight,
                                 double leanDegrees, double footDown, double footAcross) {
        double[] leanedUp = leaned(upX, upY, leanDegrees);
        upX = leanedUp[0];
        upY = leanedUp[1];
        double length = Math.hypot(headX - feetX, headY - feetY);
        double rightX = -upY;
        double rightY = upX;
        double width = length * widthPerHeight;
        double half = width / 2;
        double bottomX = feetX - upX * length * footDown - rightX * width * footAcross;
        double bottomY = feetY - upY * length * footDown - rightY * width * footAcross;
        double topX = bottomX + upX * length;
        double topY = bottomY + upY * length;
        return new float[] {
            (float) (bottomX - rightX * half), (float) (bottomY - rightY * half),
            (float) (bottomX + rightX * half), (float) (bottomY + rightY * half),
            (float) (topX - rightX * half), (float) (topY - rightY * half),
            (float) (topX + rightX * half), (float) (topY + rightY * half)
        };
    }

    // A direction (x, y down) turned clockwise on screen by degrees.
    static double[] leaned(double x, double y, double degrees) {
        double turn = Math.toRadians(degrees);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        return new double[] {x * cos - y * sin, x * sin + y * cos};
    }

    // Whether a point falls inside a sprite rectangle from spriteCorners, in the same pixels.
    static boolean covers(float[] corners, double x, double y) {
        return coversNear(corners, x, y, 0);
    }

    // As covers, with a margin (in the same pixels) around the sprite's rectangle.
    static boolean coversNear(float[] corners, double x, double y, double margin) {
        double acrossX = corners[2] - corners[0];
        double acrossY = corners[3] - corners[1];
        double upX = corners[4] - corners[0];
        double upY = corners[5] - corners[1];
        double width = Math.sqrt(acrossX * acrossX + acrossY * acrossY);
        double height = Math.sqrt(upX * upX + upY * upY);
        if (width <= 0 || height <= 0) {
            return false;
        }
        double across = ((x - corners[0]) * acrossX + (y - corners[1]) * acrossY) / width;
        double along = ((x - corners[0]) * upX + (y - corners[1]) * upY) / height;
        return across >= -margin && across <= width + margin && along >= -margin && along <= height + margin;
    }

    // The list's order: ids are handed out one up at each attach, so sorting by id is the attach order, whatever a
    // move, a pick or a removal does to the order a map keeps them in.
    static java.util.List<Long> attachOrder(java.util.Collection<Long> ids) {
        java.util.List<Long> sorted = new java.util.ArrayList<>(ids);
        java.util.Collections.sort(sorted);
        return sorted;
    }

    // Painter's order: figures are flat pictures, so the farthest from the camera is drawn first and nearer ones cover
    // it; equal distances keep a fixed order by id, so two figures never swap from frame to frame.
    static java.util.List<Long> farthestFirst(java.util.Map<Long, float[]> feet, float[] camera) {
        java.util.List<Long> ids = new java.util.ArrayList<>(feet.keySet());
        ids.sort((a, b) -> {
            int byDistance = Double.compare(squaredDistance(feet.get(b), camera), squaredDistance(feet.get(a), camera));
            return byDistance != 0 ? byDistance : Long.compare(a, b);
        });
        return ids;
    }

    private static double squaredDistance(float[] a, float[] b) {
        double x = a[0] - b[0];
        double y = a[1] - b[1];
        double z = a[2] - b[2];
        return x * x + y * y + z * z;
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
