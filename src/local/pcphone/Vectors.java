package local.pcphone;

final class Vectors {

    private Vectors() {
    }

    static double[] unit(double[] v) {
        double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (!(length > 0)) {
            throw new IllegalArgumentException("a direction needs a length");
        }
        return new double[] {v[0] / length, v[1] / length, v[2] / length};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double angleDegrees(double[] a, double[] b) {
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot(unit(a), unit(b))))));
    }

    static double[] mean(double[] old, double[] next, int weight) {
        return unit(new double[] {old[0] * weight + next[0], old[1] * weight + next[1], old[2] * weight + next[2]});
    }

    // Row-major 3x3 matrix times a vector.
    static double[] times(double[] m, double[] v) {
        return new double[] {
            m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
            m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
            m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }

    // The transpose (the inverse of a rotation) times a vector.
    static double[] transposedTimes(double[] m, double[] v) {
        return new double[] {
            m[0] * v[0] + m[3] * v[1] + m[6] * v[2],
            m[1] * v[0] + m[4] * v[1] + m[7] * v[2],
            m[2] * v[0] + m[5] * v[1] + m[8] * v[2]};
    }

    // The angle of the rotation that takes one orientation to the other.
    static double turnDegrees(double[] a, double[] b) {
        double trace = 0;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                trace += a[row * 3 + column] * b[row * 3 + column];
            }
        }
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (trace - 1) / 2))));
    }
}
