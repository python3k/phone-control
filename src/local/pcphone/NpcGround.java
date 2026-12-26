package local.pcphone;

// The numbers that make a figure touch the ground, without Android types: where the real feet are in a cut-out
// (feet trim), the soft contact shadow flattened on the floor under them, the room's light as a brightness and tint
// for the figure, and the test switches' choices. Alpha values are 0..255; picture points are shares (0..1).
final class NpcGround {

    static final String SHADOW_OFF = "off";
    static final String SHADOW_SOFT = "soft";
    static final String SHADOW_CORE = "core";
    static final String SHADOW_DEFAULT = SHADOW_SOFT;
    static final boolean FEET_TRIM_DEFAULT = true;
    static final boolean LIGHT_DEFAULT = false;
    static final boolean CHIPS_DEFAULT = true;

    static final int OPAQUE_ALPHA = 128;
    static final double MIN_RUN_SHARE = 0.01;
    static final int MIN_RUN_PX = 3;
    static final double BAND_SHARE = 0.04;
    static final double MAX_MARGIN_SHARE = 0.4;
    static final double NO_FOOT_WIDTH_SHARE = 0.6;

    static final double SHADOW_WIDTH_PER_FOOT = 1.3;
    static final double SHADOW_DEPTH_PER_WIDTH = 1.0 / 3.0;
    static final double SHADOW_MIN_WIDTH_PER_HEIGHT = 0.12;
    static final double SHADOW_MAX_WIDTH_PER_HEIGHT = 0.6;
    static final int SHADOW_CELLS = 8;
    static final double SOFT_MAX = 0.45;
    static final double SOFT_FALLOFF = 2.5;
    static final double EDGE_FROM = 0.75;
    static final double CORE_MAX = 0.65;
    static final double CORE_RADIUS = 0.35;

    static final double MIDDLE_GREY = 0.466;
    static final double MIN_BRIGHTNESS = 0.6;
    static final double MAX_BRIGHTNESS = 1.15;
    static final double TINT_STRENGTH = 0.5;
    static final double MIN_FACTOR = 0.6;
    static final double MAX_FACTOR = 1.2;
    static final float SOFTEN_PX = 0.8f;

    static final int CHIP_SHADOW = 0;
    static final int CHIP_FEET = 1;
    static final int CHIP_LIGHT = 2;
    static final int CHIP_ALL = 3;
    static final int CHIP_COUNT = 4;

    // A cut-out's alpha, one row at a time (y from the top), so only the bottom rows need reading.
    interface AlphaRows {
        int width();

        int height();

        void row(int y, int[] into);
    }

    // Where a cut-out's real feet are: the transparent rows under them (pixels and share of the picture's height), the
    // horizontal centre of the opaque pixels just above (share of the width) and how wide they spread there.
    static final class Foot {
        static final Foot NONE = new Foot(0, 1, 0.5, NO_FOOT_WIDTH_SHARE);

        final int marginPx;
        final int heightPx;
        final double centreShare;
        final double widthShare;

        Foot(int marginPx, int heightPx, double centreShare, double widthShare) {
            this.marginPx = marginPx;
            this.heightPx = heightPx;
            this.centreShare = centreShare;
            this.widthShare = widthShare;
        }

        double marginShare() {
            return heightPx <= 0 ? 0 : (double) marginPx / heightPx;
        }

        // How far the sprite moves down (share of its height) and across (share of its width, right positive) so the
        // real feet land on the anchor; nothing when the trim is off.
        double downShare(boolean trim) {
            return trim ? marginShare() : 0;
        }

        double acrossShare(boolean trim) {
            return trim ? centreShare - 0.5 : 0;
        }
    }

    // A flat ellipse on the floor: its centre and its half axes (across the view and along it), world metres.
    static final class Shadow {
        final float[] centre;
        final float[] halfRight;
        final float[] halfForward;

        Shadow(float[] centre, float[] halfRight, float[] halfForward) {
            this.centre = centre;
            this.halfRight = halfRight;
            this.halfForward = halfForward;
        }

        // The world point at ellipse coordinates (u across, v along), each -1..1.
        float[] at(double u, double v) {
            float[] point = new float[3];
            for (int axis = 0; axis < 3; axis++) {
                point[axis] = (float) (centre[axis] + halfRight[axis] * u + halfForward[axis] * v);
            }
            return point;
        }
    }

    // The shadow seen from the camera: a (cells + 1) x (cells + 1) grid over the ellipse's square, row by row from v = -1
    // (near) to v = 1 (far), in upright picture shares, with each point's camera depth in metres.
    static final class ProjectedShadow {
        final int cells;
        final float[] shares;
        final float[] depthM;

        ProjectedShadow(int cells, float[] shares, float[] depthM) {
            this.cells = cells;
            this.shares = shares;
            this.depthM = depthM;
        }

        int side() {
            return cells + 1;
        }

        // The grid's four corners as x, y shares: (u, v) = (-1, 1), (1, 1), (-1, -1), (1, -1).
        float[] corners() {
            int side = side();
            int[] at = {(side - 1) * side, (side - 1) * side + side - 1, 0, side - 1};
            float[] corners = new float[8];
            for (int corner = 0; corner < 4; corner++) {
                corners[corner * 2] = shares[at[corner] * 2];
                corners[corner * 2 + 1] = shares[at[corner] * 2 + 1];
            }
            return corners;
        }
    }

    // The three effects as chosen together, for the before/after switch.
    static final class Choice {
        static final Choice DEFAULTS = new Choice(SHADOW_DEFAULT, FEET_TRIM_DEFAULT, LIGHT_DEFAULT);
        static final Choice ALL_OFF = new Choice(SHADOW_OFF, false, false);

        final String shadow;
        final boolean feetTrim;
        final boolean light;

        Choice(String shadow, boolean feetTrim, boolean light) {
            this.shadow = shadow;
            this.feetTrim = feetTrim;
            this.light = light;
        }

        boolean anyOn() {
            return !SHADOW_OFF.equals(shadow) || feetTrim || light;
        }

        String encode() {
            return shadow + "," + onOff(feetTrim) + "," + onOff(light);
        }

        // A choice from encode(); null when the text is not one.
        static Choice decode(String text) {
            if (text == null) {
                return null;
            }
            String[] parts = text.split(",");
            if (parts.length != 3 || shadowStyle(parts[0]) == null || onOff(parts[1]) == null || onOff(parts[2]) == null) {
                return null;
            }
            return new Choice(shadowStyle(parts[0]), onOff(parts[1]), onOff(parts[2]));
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Choice)) {
                return false;
            }
            Choice that = (Choice) other;
            return shadow.equals(that.shadow) && feetTrim == that.feetTrim && light == that.light;
        }

        @Override
        public int hashCode() {
            return encode().hashCode();
        }
    }

    private NpcGround() {
    }

    // The lowest row with a run of at least a few opaque pixels whose row above has one too (so a stray speck or a
    // one-pixel line under the feet does not count), and the opaque runs in a thin band above it; NONE when no row
    // qualifies. A margin over MAX_MARGIN_SHARE of the height is not trusted as feet: no trim then.
    static Foot footOf(AlphaRows rows) {
        int width = rows.width();
        int height = rows.height();
        if (width <= 0 || height <= 0) {
            return Foot.NONE;
        }
        int minRun = Math.max(MIN_RUN_PX, (int) Math.round(width * MIN_RUN_SHARE));
        int[] line = new int[width];
        int feetRow = -1;
        boolean belowQualifies = false;
        for (int y = height - 1; y >= 0; y--) {
            rows.row(y, line);
            boolean qualifies = longestRun(line, width) >= minRun;
            if (qualifies && (belowQualifies || y == 0)) {
                feetRow = belowQualifies ? y + 1 : y;
                break;
            }
            belowQualifies = qualifies;
        }
        if (feetRow < 0) {
            return new Foot(0, height, 0.5, NO_FOOT_WIDTH_SHARE);
        }
        int band = Math.max(2, (int) Math.round(height * BAND_SHARE));
        int left = width;
        int right = -1;
        double sum = 0;
        long count = 0;
        for (int y = feetRow; y > feetRow - band && y >= 0; y--) {
            rows.row(y, line);
            int x = 0;
            while (x < width) {
                if (line[x] < OPAQUE_ALPHA) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < width && line[x] >= OPAQUE_ALPHA) {
                    x++;
                }
                if (x - start >= minRun) {
                    left = Math.min(left, start);
                    right = Math.max(right, x - 1);
                    sum += (start + x - 1) / 2.0 * (x - start);
                    count += x - start;
                }
            }
        }
        double centre = count == 0 ? 0.5 : (sum / count + 0.5) / width;
        double spread = right < left ? NO_FOOT_WIDTH_SHARE : (double) (right - left + 1) / width;
        int margin = height - 1 - feetRow;
        if (margin > MAX_MARGIN_SHARE * height) {
            margin = 0;
        }
        return new Foot(margin, height, centre, spread);
    }

    static int longestRun(int[] alpha, int width) {
        int longest = 0;
        int run = 0;
        for (int x = 0; x < width; x++) {
            run = alpha[x] >= OPAQUE_ALPHA ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }

    // The contact shadow under a figure heightM tall standing on the world point feet (world y up), seen from camera:
    // wider across the view than deep along it, as wide as its feet times SHADOW_WIDTH_PER_FOOT (within limits set by
    // its height), its centre moved across by acrossM (the feet's offset in the picture when the trim is off).
    static Shadow shadowOnGround(float[] feet, float[] camera, double heightM, double footWidthM, double acrossM) {
        double forwardX = feet[0] - camera[0];
        double forwardZ = feet[2] - camera[2];
        double length = Math.hypot(forwardX, forwardZ);
        if (length < 1e-4) {
            forwardX = 0;
            forwardZ = -1;
        } else {
            forwardX /= length;
            forwardZ /= length;
        }
        double rightX = -forwardZ;
        double rightZ = forwardX;
        double width = Math.max(SHADOW_MIN_WIDTH_PER_HEIGHT * heightM,
            Math.min(SHADOW_MAX_WIDTH_PER_HEIGHT * heightM, SHADOW_WIDTH_PER_FOOT * footWidthM));
        double halfWidth = width / 2;
        double halfDepth = width * SHADOW_DEPTH_PER_WIDTH / 2;
        float[] centre = {(float) (feet[0] + rightX * acrossM), feet[1], (float) (feet[2] + rightZ * acrossM)};
        return new Shadow(centre,
            new float[] {(float) (rightX * halfWidth), 0, (float) (rightZ * halfWidth)},
            new float[] {(float) (forwardX * halfDepth), 0, (float) (forwardZ * halfDepth)});
    }

    // The shadow's grid through this pose and camera model; null when any point lies behind the camera.
    static ProjectedShadow project(Shadow shadow, float[] pose, ArCameraModel model, int turn, int cells) {
        int side = cells + 1;
        float[] shares = new float[side * side * 2];
        float[] depth = new float[side * side];
        for (int row = 0; row < side; row++) {
            double v = -1 + 2.0 * row / cells;
            for (int column = 0; column < side; column++) {
                double u = -1 + 2.0 * column / cells;
                float[] world = shadow.at(u, v);
                double[] sensor = ArMath.project(world, model, pose);
                if (sensor == null) {
                    return null;
                }
                double[] upright = ArMath.sensorToUpright(sensor[0], sensor[1], turn);
                int at = row * side + column;
                shares[at * 2] = (float) upright[0];
                shares[at * 2 + 1] = (float) upright[1];
                depth[at] = (float) ArOcclusion.cameraDepthM(world, pose);
            }
        }
        return new ProjectedShadow(cells, shares, depth);
    }

    // How dark the shadow is at ellipse radius r (0 centre, 1 edge): a gaussian that fades out to nothing at the edge,
    // with a small darker centre for core; 0 when off. The GL shader mirrors this.
    static double shadowAlpha(double r, String style) {
        if (SHADOW_OFF.equals(style) || r >= 1) {
            return 0;
        }
        double edge = 1 - smoothstep(EDGE_FROM, 1, r);
        double soft = SOFT_MAX * Math.exp(-r * r * SOFT_FALLOFF) * edge;
        if (!SHADOW_CORE.equals(style)) {
            return soft;
        }
        double inCore = r / CORE_RADIUS;
        return Math.max(soft, CORE_MAX * Math.exp(-inCore * inCore) * edge);
    }

    static double smoothstep(double from, double to, double x) {
        double t = Math.max(0, Math.min(1, (x - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    // The figure's red, green and blue scale from ARCore's ambient estimate: the pixel intensity against middle grey
    // as brightness, the colour correction (green 1) half way as tint, each clamped so a figure never goes very dark
    // or glares; no change when there is no estimate.
    static float[] lightFactors(double pixelIntensity, float[] colorCorrection) {
        if (!(pixelIntensity > 0) || colorCorrection == null || colorCorrection.length < 3) {
            return new float[] {1, 1, 1};
        }
        double brightness = clamp(pixelIntensity / MIDDLE_GREY, MIN_BRIGHTNESS, MAX_BRIGHTNESS);
        float[] factors = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            double correction = colorCorrection[channel];
            double tint = Double.isNaN(correction) || correction <= 0 ? 1 : 1 + (correction - 1) * TINT_STRENGTH;
            factors[channel] = (float) clamp(brightness * tint, MIN_FACTOR, MAX_FACTOR);
        }
        return factors;
    }

    static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    static String nextShadow(String style) {
        if (SHADOW_OFF.equals(style)) {
            return SHADOW_SOFT;
        }
        return SHADOW_SOFT.equals(style) ? SHADOW_CORE : SHADOW_OFF;
    }

    // "off", "soft" or "core" as given (any case, trimmed); null for any other word.
    static String shadowStyle(String word) {
        if (word == null) {
            return null;
        }
        String style = word.trim().toLowerCase(java.util.Locale.ROOT);
        return SHADOW_OFF.equals(style) || SHADOW_SOFT.equals(style) || SHADOW_CORE.equals(style) ? style : null;
    }

    // true for "on", false for "off"; null for any other word.
    static Boolean onOff(String word) {
        if (word == null) {
            return null;
        }
        String value = word.trim().toLowerCase(java.util.Locale.ROOT);
        return "on".equals(value) ? Boolean.TRUE : "off".equals(value) ? Boolean.FALSE : null;
    }

    static String onOff(boolean on) {
        return on ? "on" : "off";
    }

    // The test chips show while their switch is on and at least one figure is placed.
    static boolean chipsShown(boolean switchOn, int placedFigures) {
        return switchOn && placedFigures > 0;
    }

    // The chips' words: Shadow with its style, Feet, Light, All.
    static String[] chipLabels(Choice choice) {
        return new String[] {"Shadow " + choice.shadow, "Feet", "Light", "All"};
    }

    // Which chips are on (yellow): each effect by its switch, All while any effect is on.
    static boolean[] chipsOn(Choice choice) {
        return new boolean[] {!SHADOW_OFF.equals(choice.shadow), choice.feetTrim, choice.light, choice.anyOn()};
    }

    // The before/after switch: with any effect on, all go off and the choice is kept; with all off, the kept choice
    // comes back (the defaults when none was kept, or the kept one has all off). Returns {new choice, kept choice}.
    static Choice[] allToggled(Choice current, Choice kept) {
        if (current.anyOn()) {
            return new Choice[] {Choice.ALL_OFF, current};
        }
        Choice back = kept != null && kept.anyOn() ? kept : Choice.DEFAULTS;
        return new Choice[] {back, kept};
    }
}
