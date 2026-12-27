package local.pcphone;

// A Gaussian splat figure in memory: per splat its centre (x, y, z), its 3D covariance (xx, xy, xz, yy, yz, zz, from
// scale and rotation) and its colour with opacity packed as bytes r | g << 8 | b << 16 | a << 24 (low byte first, as
// the splat shader reads them). Only the first count splats are used; the arrays may be longer (splats too faint to see are
// dropped while reading). shBands: the spherical-harmonic bands the file had (only band 0, the base colour, is used).
// mip: the file was trained with Brush's Mip-Splatting filter (SplatRenderMode: mip), which renders with a smaller
// blur and an opacity compensation. up: the vertical axis the file names (Brush's "Vertical axis" comment), or null.
final class SplatCloud {

    final int count;
    final float[] positions;
    final float[] covariances;
    final int[] rgba;
    final int shBands;
    final boolean mip;
    final float[] up;

    SplatCloud(int count, float[] positions, float[] covariances, int[] rgba, int shBands, boolean mip, float[] up) {
        this.count = count;
        this.positions = positions;
        this.covariances = covariances;
        this.rgba = rgba;
        this.shBands = shBands;
        this.mip = mip;
        this.up = up;
    }

    float opacity(int splat) {
        return (rgba[splat] >>> 24) / 255f;
    }

    // The widest distance of a centre from the vertical axis (x = z = 0).
    float reach() {
        float widest = 0;
        for (int i = 0; i < count; i++) {
            float x = positions[i * 3];
            float z = positions[i * 3 + 2];
            widest = Math.max(widest, x * x + z * z);
        }
        return (float) Math.sqrt(widest);
    }

    // Bytes kept in the app's memory for the used splats.
    long bytes() {
        return (long) count * (3 + 6 + 1) * 4;
    }
}
