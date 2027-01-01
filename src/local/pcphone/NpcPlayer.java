package local.pcphone;

// Plays motions on a rigged figure (GlbRig) by a clock: one motion at a time, looped or held at its end, at a speed, and
// a crossfade to the next over a fade time (smoothstep, per joint: NpcPose.blend), during which the old motion keeps
// running. A new motion started while a fade is still going fades from the pose as it stands then, so nothing jumps.
// After the blend a driver (if set) may set weights from the pose each frame, for pose corrective morph targets driven by
// joint angles; then the palette for the GPU (GlbRig.palette) is worked out. Plain Java, not thread safe: one thread
// (the GL thread) steps it.
final class NpcPlayer {

    // Sets morph weights (pose.weights) from the pose of this frame; world holds every node's world matrix for it.
    interface Driver {
        void drive(NpcPose pose, float[] world);
    }

    private static final class Track {
        final NpcMotion motion;
        final boolean loop;
        final double speed;
        double time;

        Track(NpcMotion motion, boolean loop, double speed) {
            this.motion = motion;
            this.loop = loop;
            this.speed = speed;
        }

        void advance(double seconds) {
            time += seconds * speed;
            double length = motion.duration();
            if (length <= 0) {
                time = 0;
            } else if (loop) {
                time %= length;
                if (time < 0) {
                    time += length;
                }
            } else {
                time = Math.max(0, Math.min(length, time));
            }
        }
    }

    // A pose frozen at the moment a fade was cut short.
    private static final class Frozen implements NpcMotion {
        final NpcPose pose;

        Frozen(NpcPose pose) {
            this.pose = pose;
        }

        @Override
        public String name() {
            return "frozen";
        }

        @Override
        public double duration() {
            return 0;
        }

        @Override
        public void pose(double seconds, NpcPose out) {
            out.set(pose);
        }
    }

    final GlbRig rig;
    private final NpcPose current;
    private final NpcPose previous;
    private final NpcPose blended;
    private final float[] world;
    private final float[] palette;
    private Track track;
    private Track from;
    private double fade;
    private double fadeTotal;
    private boolean paused;
    private boolean still;
    private Driver driver;
    private Track layer;
    private double layerWeight;
    private NpcPose layerPose;

    NpcPlayer(GlbRig rig) {
        this.rig = rig;
        current = new NpcPose(rig);
        previous = new NpcPose(rig);
        blended = new NpcPose(rig);
        world = new float[rig.nodeCount() * 16];
        palette = new float[rig.paletteSize() * 16];
        track = new Track(NpcMotion.REST, true, 1);
        rig.palette(blended, world, palette);
    }

    // Starts a motion, fading over fadeSeconds from what plays now (0: at once).
    void play(NpcMotion motion, boolean loop, double speed, double fadeSeconds) {
        if (fadeSeconds > 0) {
            if (from != null) {
                NpcPose snapshot = new NpcPose(rig);
                snapshot.set(blended);
                from = new Track(new Frozen(snapshot), true, 1);
            } else {
                from = track;
            }
            fade = 0;
            fadeTotal = fadeSeconds;
        } else {
            from = null;
        }
        track = new Track(motion, loop, speed);
    }

    // A second motion mixed over what plays at a fixed weight (0 removes it), looping.
    void blend(NpcMotion motion, double weight) {
        if (motion == null || weight <= 0) {
            layer = null;
            layerWeight = 0;
            return;
        }
        if (layer == null || layer.motion != motion) {
            layer = new Track(motion, true, 1);
        }
        if (layerPose == null) {
            layerPose = new NpcPose(rig);
        }
        layerWeight = Math.min(1, weight);
    }

    String blended() {
        return layer == null ? null : layer.motion.name();
    }

    double blendWeight() {
        return layerWeight;
    }

    boolean looping() {
        return track.loop;
    }

    double speed() {
        return track.speed;
    }

    void driver(Driver driver) {
        this.driver = driver;
    }

    void pause(boolean pause) {
        paused = pause;
    }

    boolean paused() {
        return paused;
    }

    // While still, the standing motion (the clip named idle) keeps its moment, and goes on from there afterwards. Its
    // sway carried a posed leg's knee along with the hips (user, 2027-01-01). Other motions play on.
    void still(boolean still) {
        this.still = still;
    }

    static boolean standing(NpcMotion motion) {
        return "idle".equalsIgnoreCase(motion.name());
    }

    private double clock(Track t, double seconds) {
        return still && standing(t.motion) ? 0 : seconds;
    }

    // Something moves: a motion with a length, or a fade going on.
    boolean moving() {
        return !paused && (track.motion.duration() > 0 && !(still && standing(track.motion)) || from != null || (layer != null && layer.motion.duration() > 0));
    }

    String playing() {
        return track.motion.name();
    }

    double time() {
        return track.time;
    }

    // The weight of the new motion in the fade now, 0 to 1 (1 when no fade goes on).
    double fadeWeight() {
        if (from == null || fadeTotal <= 0) {
            return 1;
        }
        double x = Math.max(0, Math.min(1, fade / fadeTotal));
        return x * x * (3 - 2 * x);
    }

    // Moves the clock on by seconds (nothing while paused) and works out the pose and the palette.
    void step(double seconds) {
        if (paused) {
            seconds = 0;
        }
        track.advance(clock(track, seconds));
        current.rest();
        track.motion.pose(track.time, current);
        if (from != null) {
            from.advance(clock(from, seconds));
            fade += seconds;
            previous.rest();
            from.motion.pose(from.time, previous);
            NpcPose.blend(previous, current, (float) fadeWeight(), blended);
            if (fade >= fadeTotal) {
                from = null;
            }
        } else {
            blended.set(current);
        }
        if (layer != null) {
            layer.advance(seconds);
            layerPose.rest();
            layer.motion.pose(layer.time, layerPose);
            NpcPose.blend(blended, layerPose, (float) layerWeight, blended);
        }
        if (driver != null) {
            rig.worlds(blended, world);
            driver.drive(blended, world);
        }
        rig.palette(blended, world, palette);
    }

    NpcPose pose() {
        return blended;
    }

    float[] palette() {
        return palette;
    }

    float[] morphWeights() {
        return blended.weights;
    }
}
