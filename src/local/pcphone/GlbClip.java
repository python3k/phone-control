package local.pcphone;

import java.util.List;

// One glTF animation read from a GLB (GlbReader): channels that each drive one node's translation, rotation, scale or
// its mesh's morph weights from a sampler (key times in seconds and values, interpolated LINEAR, STEP or CUBICSPLINE as
// glTF 2.0 says: rotations by spherical interpolation, CUBICSPLINE by the Hermite spline with the in and out tangents
// stored around each value, scaled by the key interval). Before the first key the first value holds, after the last the
// last. Plain Java, no Android types.
final class GlbClip implements NpcMotion {

    static final int TRANSLATION = 0;
    static final int ROTATION = 1;
    static final int SCALE = 2;
    static final int WEIGHTS = 3;

    static final int LINEAR = 0;
    static final int STEP = 1;
    static final int CUBICSPLINE = 2;

    static final class Channel {
        final int node;
        final int path;
        final int interpolation;
        // Numbers per value: 3 for translation and scale, 4 for rotation, the morph target count for weights.
        final int width;
        final float[] times;
        // Per key: the value (width numbers), or for CUBICSPLINE in tangent, value, out tangent (3 x width).
        final float[] values;

        Channel(int node, int path, int interpolation, int width, float[] times, float[] values) {
            this.node = node;
            this.path = path;
            this.interpolation = interpolation;
            this.width = width;
            this.times = times;
            this.values = values;
        }
    }

    private final String name;
    final List<Channel> channels;
    private final double duration;
    private final float[] scratch = new float[64];

    GlbClip(String name, List<Channel> channels) {
        this.name = name;
        this.channels = channels;
        float last = 0;
        for (Channel channel : channels) {
            if (channel.times.length > 0) {
                last = Math.max(last, channel.times[channel.times.length - 1]);
            }
        }
        this.duration = last;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public double duration() {
        return duration;
    }

    @Override
    public void pose(double seconds, NpcPose out) {
        float t = (float) seconds;
        for (Channel channel : channels) {
            if (channel.node < 0 || channel.node >= out.nodes) {
                continue;
            }
            float[] value = channel.width <= scratch.length ? scratch : new float[channel.width];
            sample(channel, t, value);
            switch (channel.path) {
                case TRANSLATION:
                    System.arraycopy(value, 0, out.t, channel.node * 3, 3);
                    break;
                case ROTATION:
                    System.arraycopy(value, 0, out.r, channel.node * 4, 4);
                    break;
                case SCALE:
                    System.arraycopy(value, 0, out.s, channel.node * 3, 3);
                    break;
                default:
                    out.setNodeWeights(channel.node, value, channel.width);
                    break;
            }
        }
    }

    // The channel's value at time t into out (width numbers; rotations unit length).
    static void sample(Channel channel, float t, float[] out) {
        float[] times = channel.times;
        int width = channel.width;
        int keys = times.length;
        boolean cubic = channel.interpolation == CUBICSPLINE;
        int per = cubic ? 3 * width : width;
        int valueAt = cubic ? width : 0;
        if (keys == 0) {
            return;
        }
        if (keys == 1 || t <= times[0]) {
            System.arraycopy(channel.values, valueAt, out, 0, width);
            return;
        }
        if (t >= times[keys - 1]) {
            System.arraycopy(channel.values, (keys - 1) * per + valueAt, out, 0, width);
            return;
        }
        int k = keyBefore(times, t);
        float span = times[k + 1] - times[k];
        float s = span > 0 ? (t - times[k]) / span : 0;
        float[] v = channel.values;
        if (channel.interpolation == STEP) {
            System.arraycopy(v, k * per, out, 0, width);
            return;
        }
        if (cubic) {
            float s2 = s * s;
            float s3 = s2 * s;
            float h00 = 2 * s3 - 3 * s2 + 1;
            float h10 = s3 - 2 * s2 + s;
            float h01 = -2 * s3 + 3 * s2;
            float h11 = s3 - s2;
            int a = k * per;
            int b = (k + 1) * per;
            for (int i = 0; i < width; i++) {
                float p0 = v[a + width + i];
                float m0 = v[a + 2 * width + i] * span;
                float p1 = v[b + width + i];
                float m1 = v[b + i] * span;
                out[i] = h00 * p0 + h10 * m0 + h01 * p1 + h11 * m1;
            }
            if (channel.path == ROTATION) {
                NpcPose.normalize(out, 0);
            }
            return;
        }
        if (channel.path == ROTATION) {
            NpcPose.slerp(v, k * 4, v, (k + 1) * 4, s, out, 0);
            return;
        }
        for (int i = 0; i < width; i++) {
            out[i] = v[k * per + i] + (v[(k + 1) * per + i] - v[k * per + i]) * s;
        }
    }

    // The last key at or before t (times rising, t inside them).
    static int keyBefore(float[] times, float t) {
        int low = 0;
        int high = times.length - 2;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (times[middle] <= t) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }
}
