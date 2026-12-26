package local.pcphone;

// The numbers that make a figure touch the ground, without Android types: the part of a cut-out that touches the floor
// (its contact band) and where it stands (feet trim), the soft contact shadow shaped like that band and laid flat on the
// floor, the room's light as a brightness and tint for the figure, and the test switches' choices. Alpha values are
// 0..255; picture points are shares (0..1).
final class NpcGround {

    static final String SHADOW_OFF = "off";
    static final String SHADOW_SOFT = "soft";
    static final String SHADOW_CORE = "core";
    static final String SHADOW_DEFAULT = SHADOW_SOFT;
    static final boolean FEET_TRIM_DEFAULT = true;
    static final boolean LIGHT_DEFAULT = true;
    static final boolean CHIPS_DEFAULT = true;
    static final boolean DEBUG_DEFAULT = false;

    static final int OPAQUE_ALPHA = 128;
    static final double MIN_RUN_SHARE = 0.01;
    static final int MIN_RUN_PX = 3;
    static final double CONTACT_BAND_SHARE = 0.06;
    static final double ANCHOR_LIFT_SHARE = 0.015;
    static final double MAX_MARGIN_SHARE = 0.4;
    static final double NO_CONTACT_LEFT = 0.2;
    static final double NO_CONTACT_RIGHT = 0.8;

    static final double SHADOW_MARGIN_PER_EXTENT = 0.25;
    static final double SHADOW_MIN_MARGIN_PER_HEIGHT = 0.06;
    static final double SHADOW_DEPTH_PER_WIDTH = 0.35;
    static final double SHADOW_MIN_DEPTH_PER_HEIGHT = 0.1;
    static final double SHADOW_MAX_DEPTH_PER_HEIGHT = 0.3;
    static final int SHADOW_CELLS = 8;
    static final int MASK_WIDTH = 128;
    static final int MASK_HEIGHT = 32;
    static final double MASK_CONTACT_V = -0.2;
    static final double SOFT_DARK = 0.55;
    static final double CORE_DARK = 0.75;
    static final double SOFT_SPREAD = 0.07;
    static final double CORE_SPREAD = 0.025;
    static final double SOFT_FRONT = 0.35;
    static final double SOFT_BEHIND = 0.6;
    static final double CORE_FRONT = 0.15;
    static final double CORE_BEHIND = 0.25;
    static final double MASK_EDGE_FROM = 0.8;
    static final double DEBUG_FLOOR = 0.05;

    static final double MIDDLE_GREY = 0.466;
    static final double MIN_BRIGHTNESS = 0.5;
    static final double MAX_BRIGHTNESS = 1.2;
    static final double TINT_STRENGTH = 1.0;
    static final double MIN_FACTOR = 0.6;
    static final double MAX_FACTOR = 1.25;
    static final float SOFTEN_PX = 0.8f;

    static final int CHIP_SHADOW = 0;
    static final int CHIP_FEET = 1;
    static final int CHIP_LIGHT = 2;
    static final int CHIP_ALL = 3;
    static final int CHIP_COUNT = 4;

    // A cut-out's alpha, one row at a time (y from the top).
    interface AlphaRows {
        int width();

        int height();

        void row(int y, int[] into);
    }

    // What of a cut-out touches the floor. The figure: its lowest and highest robust opaque rows and the middle of its
    // whole opaque width. The contact band: the opaque pixels in the bottom CONTACT_BAND_SHARE of the figure's height,
    // their extent across, their alpha-weighted centre and, per picture column, how close to the lowest row they reach
    // (1 on it, towards 0 at the band's top, 0 where nothing is).
    static final class Contact {
        static final Contact NONE = new Contact(false, 0, 1, 1, 1, 0.5, NO_CONTACT_LEFT, NO_CONTACT_RIGHT, 0.5, 0, null);

        final boolean found;
        final int marginPx;
        final int widthPx;
        final int heightPx;
        final int figureHeightPx;
        final double figureCentreShare;
        final double leftShare;
        final double rightShare;
        final double bandCentreShare;
        final int bandPx;
        final float[] profile;

        Contact(boolean found, int marginPx, int widthPx, int heightPx, int figureHeightPx, double figureCentreShare,
                double leftShare, double rightShare, double bandCentreShare, int bandPx, float[] profile) {
            this.found = found;
            this.marginPx = marginPx;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.figureHeightPx = figureHeightPx;
            this.figureCentreShare = figureCentreShare;
            this.leftShare = leftShare;
            this.rightShare = rightShare;
            this.bandCentreShare = bandCentreShare;
            this.bandPx = bandPx;
            this.profile = profile;
        }

        // The anchor sits this far above the lowest opaque row, so the figure sinks a touch into the floor.
        int liftPx() {
            return found ? (int) Math.round(figureHeightPx * ANCHOR_LIFT_SHARE) : 0;
        }

        boolean marginTrusted() {
            return found && marginPx <= MAX_MARGIN_SHARE * heightPx;
        }

        // How far the sprite moves down (share of its height) and across (share of its width, right positive) so the
        // figure's bottom centre, lifted by liftPx, lands on the anchor; nothing when the trim is off.
        double downShare(boolean trim) {
            return trim && marginTrusted() && heightPx > 0 ? (double) (marginPx + liftPx()) / heightPx : 0;
        }

        double acrossShare(boolean trim) {
            return trim && found ? figureCentreShare - 0.5 : 0;
        }

        // The picture column (share of its width) that stands on the anchor.
        double anchorShare(boolean trim) {
            return 0.5 + acrossShare(trim);
        }

        double extentShare() {
            return rightShare - leftShare;
        }

        // The shadow's footprint across, in picture width shares: the band's extent plus a margin each side.
        double footprintLeft() {
            return leftShare - footprintMargin();
        }

        double footprintRight() {
            return rightShare + footprintMargin();
        }

        double footprintMargin() {
            double fromHeight = widthPx <= 0 ? 0 : SHADOW_MIN_MARGIN_PER_HEIGHT * figureHeightPx / widthPx;
            return Math.max(SHADOW_MARGIN_PER_EXTENT * extentShare(), fromHeight);
        }

        // How close to the floor the band reaches over picture columns fromPx..toPx: the profile, or the extent when none.
        double reachAt(int fromPx, int toPx) {
            if (profile == null) {
                double from = (double) fromPx / widthPx;
                double to = (double) (toPx + 1) / widthPx;
                return to > leftShare && from < rightShare ? 1 : 0;
            }
            double best = 0;
            for (int x = Math.max(0, fromPx); x <= Math.min(widthPx - 1, toPx); x++) {
                best = Math.max(best, profile[x]);
            }
            return best;
        }
    }

    // The shadow's alpha (0..1) on a width x height grid: x across the footprint (left to right), y along the view from
    // near (row 0) to far, generated once per picture and style.
    static final class ShadowMask {
        final int width;
        final int height;
        final String style;
        final boolean debug;
        final byte[] alpha;

        ShadowMask(int width, int height, String style, boolean debug, byte[] alpha) {
            this.width = width;
            this.height = height;
            this.style = style;
            this.debug = debug;
            this.alpha = alpha;
        }

        double at(int x, int y) {
            return (alpha[y * width + x] & 0xFF) / 255.0;
        }
    }

    // A flat rectangle on the floor: its centre and its half axes (across the view and along it), world metres, and the
    // mask drawn over it.
    static final class Shadow {
        final float[] centre;
        final float[] halfRight;
        final float[] halfForward;
        final ShadowMask mask;

        Shadow(float[] centre, float[] halfRight, float[] halfForward, ShadowMask mask) {
            this.centre = centre;
            this.halfRight = halfRight;
            this.halfForward = halfForward;
            this.mask = mask;
        }

        // The world point at footprint coordinates (u across, v along: -1 near, 1 far), each -1..1.
        float[] at(double u, double v) {
            float[] point = new float[3];
            for (int axis = 0; axis < 3; axis++) {
                point[axis] = (float) (centre[axis] + halfRight[axis] * u + halfForward[axis] * v);
            }
            return point;
        }
    }

    // The shadow seen from the camera: a (cells + 1) x (cells + 1) grid over the footprint, row by row from v = -1
    // (near) to v = 1 (far), in upright picture shares, with each point's camera depth in metres, and its mask.
    static final class ProjectedShadow {
        final int cells;
        final float[] shares;
        final float[] depthM;
        final ShadowMask mask;

        ProjectedShadow(int cells, float[] shares, float[] depthM, ShadowMask mask) {
            this.cells = cells;
            this.shares = shares;
            this.depthM = depthM;
            this.mask = mask;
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

    // The contact of a cut-out. A row counts when it has a run of at least a few opaque pixels (alpha over half) and its
    // neighbour towards the figure has one too, so a stray speck, a one-pixel line or a faint haze is skipped. The
    // figure's width is that of the robust runs between its highest and lowest such rows. NONE-like when no row counts.
    static Contact contactOf(AlphaRows rows) {
        int width = rows.width();
        int height = rows.height();
        if (width <= 0 || height <= 0) {
            return Contact.NONE;
        }
        int minRun = Math.max(MIN_RUN_PX, (int) Math.round(width * MIN_RUN_SHARE));
        int[] line = new int[width];
        int[] runLeft = new int[height];
        int[] runRight = new int[height];
        for (int y = 0; y < height; y++) {
            rows.row(y, line);
            int[] span = robustSpan(line, width, minRun);
            runLeft[y] = span[0];
            runRight[y] = span[1];
        }
        int top = -1;
        int bottom = -1;
        for (int y = 0; y < height && top < 0; y++) {
            if (runRight[y] >= 0 && (y == height - 1 || runRight[y + 1] >= 0)) {
                top = y;
            }
        }
        for (int y = height - 1; y >= 0 && bottom < 0; y--) {
            if (runRight[y] >= 0 && (y == 0 || runRight[y - 1] >= 0)) {
                bottom = y;
            }
        }
        if (bottom < 0 || top < 0 || top > bottom) {
            return new Contact(false, 0, width, height, height, 0.5, NO_CONTACT_LEFT, NO_CONTACT_RIGHT, 0.5, 0, null);
        }
        int figureLeft = width;
        int figureRight = -1;
        for (int y = top; y <= bottom; y++) {
            if (runRight[y] >= 0) {
                figureLeft = Math.min(figureLeft, runLeft[y]);
                figureRight = Math.max(figureRight, runRight[y]);
            }
        }
        int figureHeight = bottom - top + 1;
        int band = Math.max(2, (int) Math.round(figureHeight * CONTACT_BAND_SHARE));
        float[] profile = new float[width];
        int left = width;
        int right = -1;
        double weighted = 0;
        double weights = 0;
        for (int y = bottom; y > bottom - band && y >= top; y--) {
            rows.row(y, line);
            float closeness = 1f - (float) (bottom - y) / band;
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
                if (x - start < minRun) {
                    continue;
                }
                left = Math.min(left, start);
                right = Math.max(right, x - 1);
                for (int at = start; at < x; at++) {
                    profile[at] = Math.max(profile[at], closeness);
                    weighted += line[at] * (at + 0.5);
                    weights += line[at];
                }
            }
        }
        double figureCentre = (figureLeft + figureRight + 1) / 2.0 / width;
        double bandCentre = weights > 0 ? weighted / weights / width : figureCentre;
        return new Contact(true, height - 1 - bottom, width, height, figureHeight, figureCentre,
            (double) left / width, (double) (right + 1) / width, bandCentre, band, profile);
    }

    // The leftmost and rightmost pixel of the opaque runs at least minRun long in one row; {-1, -1} when there is none.
    static int[] robustSpan(int[] alpha, int width, int minRun) {
        int left = -1;
        int right = -1;
        int run = 0;
        for (int x = 0; x <= width; x++) {
            if (x < width && alpha[x] >= OPAQUE_ALPHA) {
                run++;
                continue;
            }
            if (run >= minRun) {
                if (left < 0) {
                    left = x - run;
                }
                right = x - 1;
            }
            run = 0;
        }
        return new int[] {left, right};
    }

    // The shadow's mask for this contact: per footprint column, the band's closeness to the floor blurred sideways
    // (wide for the soft halo, narrow for the core, each scaled to peak at 1); per row, a falloff away from the contact
    // line, shorter in front than behind; faded to nothing at every edge. Soft is at most SOFT_DARK; core adds a
    // darker core up to CORE_DARK. With debug, the whole footprint is black.
    static ShadowMask shadowMask(Contact contact, String style, boolean debug) {
        int width = MASK_WIDTH;
        int height = MASK_HEIGHT;
        double from = contact.footprintLeft();
        double span = contact.footprintRight() - from;
        double[] reach = new double[width];
        for (int x = 0; x < width; x++) {
            int firstPx = (int) Math.floor((from + span * x / width) * contact.widthPx);
            int lastPx = (int) Math.ceil((from + span * (x + 1) / width) * contact.widthPx) - 1;
            reach[x] = contact.reachAt(firstPx, Math.max(firstPx, lastPx));
        }
        double[] soft = blurredToPeak(reach, SOFT_SPREAD * width);
        double[] core = blurredToPeak(reach, CORE_SPREAD * width);
        boolean withCore = SHADOW_CORE.equals(style);
        byte[] alpha = new byte[width * height];
        for (int y = 0; y < height; y++) {
            double v = (y + 0.5) / height * 2 - 1;
            double softAlong = falloff(v, SOFT_FRONT, SOFT_BEHIND);
            double coreAlong = falloff(v, CORE_FRONT, CORE_BEHIND);
            double edgeAlong = 1 - smoothstep(MASK_EDGE_FROM, 1, Math.abs(v));
            for (int x = 0; x < width; x++) {
                double u = (x + 0.5) / width * 2 - 1;
                double edge = edgeAlong * (1 - smoothstep(MASK_EDGE_FROM, 1, Math.abs(u)));
                double shape = soft[x] * softAlong * edge;
                double value;
                if (debug) {
                    value = shape > DEBUG_FLOOR ? 1 : 0;
                } else {
                    value = SOFT_DARK * shape;
                    if (withCore) {
                        value = Math.max(value, CORE_DARK * core[x] * coreAlong * edge);
                    }
                }
                alpha[y * width + x] = (byte) Math.round(clamp(value, 0, 1) * 255);
            }
        }
        return new ShadowMask(width, height, style, debug, alpha);
    }

    // 1 on the contact line, a gaussian falloff towards the near (front) and far (behind) edges.
    static double falloff(double v, double front, double behind) {
        double distance = v - MASK_CONTACT_V;
        double spread = distance < 0 ? front : behind;
        return Math.exp(-(distance / spread) * (distance / spread));
    }

    static double[] blurredToPeak(double[] values, double sigma) {
        int radius = (int) Math.ceil(3 * sigma);
        double[] out = new double[values.length];
        double peak = 0;
        for (int x = 0; x < values.length; x++) {
            double sum = 0;
            double weights = 0;
            for (int at = x - radius; at <= x + radius; at++) {
                double weight = Math.exp(-0.5 * (at - x) * (at - x) / (sigma * sigma));
                weights += weight;
                if (at >= 0 && at < values.length) {
                    sum += weight * values[at];
                }
            }
            out[x] = sum / weights;
            peak = Math.max(peak, out[x]);
        }
        double top = 0;
        for (double value : values) {
            top = Math.max(top, value);
        }
        for (int x = 0; x < out.length && peak > 0; x++) {
            out[x] = out[x] / peak * top;
        }
        return out;
    }

    // The footprint on the floor under a figure heightM tall (picture pictureWidthM wide) whose anchor is the world
    // point anchor (world y up), seen from camera: across the view as wide as the contact band plus its margins, centred
    // under the band as the picture stands on the anchor, as deep as SHADOW_DEPTH_PER_WIDTH of its width (within limits
    // set by the height), its contact line through the anchor.
    static Shadow shadowOnGround(float[] anchor, float[] camera, double heightM, double pictureWidthM, Contact contact, boolean trim, ShadowMask mask) {
        double forwardX = anchor[0] - camera[0];
        double forwardZ = anchor[2] - camera[2];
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
        double width = (contact.footprintRight() - contact.footprintLeft()) * pictureWidthM;
        double depth = clamp(SHADOW_DEPTH_PER_WIDTH * width, SHADOW_MIN_DEPTH_PER_HEIGHT * heightM, SHADOW_MAX_DEPTH_PER_HEIGHT * heightM);
        double halfWidth = width / 2;
        double halfDepth = depth / 2;
        double acrossM = ((contact.footprintLeft() + contact.footprintRight()) / 2 - contact.anchorShare(trim)) * pictureWidthM;
        double alongM = -MASK_CONTACT_V * halfDepth;
        float[] centre = {(float) (anchor[0] + rightX * acrossM + forwardX * alongM), anchor[1],
            (float) (anchor[2] + rightZ * acrossM + forwardZ * alongM)};
        return new Shadow(centre,
            new float[] {(float) (rightX * halfWidth), 0, (float) (rightZ * halfWidth)},
            new float[] {(float) (forwardX * halfDepth), 0, (float) (forwardZ * halfDepth)}, mask);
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
        return new ProjectedShadow(cells, shares, depth, shadow.mask);
    }

    // The log line for a picture's contact, once per picture.
    static String contactText(long id, Contact contact) {
        return String.format(java.util.Locale.ROOT, "npc ground contact=%d px band, width=%.2f, anchor=%.2f across %d px up (id=%d)",
            contact.bandPx, contact.extentShare(), contact.figureCentreShare, contact.marginPx + contact.liftPx(), id);
    }

    static double smoothstep(double from, double to, double x) {
        double t = Math.max(0, Math.min(1, (x - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    // The figure's red, green and blue scale from ARCore's ambient estimate: the pixel intensity against middle grey
    // as brightness, the colour correction (green 1) at TINT_STRENGTH as tint, each clamped so a figure never goes very dark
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
