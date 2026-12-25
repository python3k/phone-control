package local.pcphone;

// Low-pass filter for an orientation (row-major 3x3 rotation matrix): each new reading pulls the smoothed orientation
// towards it along the shortest rotation (quaternion slerp) by 1 - exp(-dt / timeConstant), so it never overshoots.
final class OrientationSmoothing {

    static final double TIME_CONSTANT_MS = 120;

    private OrientationSmoothing() {
    }

    static double[] step(double[] smoothed, double[] reading, double elapsedMs, double timeConstantMs) {
        if (smoothed == null || !(elapsedMs > 0) || !(timeConstantMs > 0)) {
            return reading.clone();
        }
        double share = 1 - Math.exp(-elapsedMs / timeConstantMs);
        return toMatrix(slerp(toQuaternion(smoothed), toQuaternion(reading), share));
    }

    // w, x, y, z
    static double[] toQuaternion(double[] m) {
        double trace = m[0] + m[4] + m[8];
        double w;
        double x;
        double y;
        double z;
        if (trace > 0) {
            double s = Math.sqrt(trace + 1) * 2;
            w = s / 4;
            x = (m[7] - m[5]) / s;
            y = (m[2] - m[6]) / s;
            z = (m[3] - m[1]) / s;
        } else if (m[0] > m[4] && m[0] > m[8]) {
            double s = Math.sqrt(1 + m[0] - m[4] - m[8]) * 2;
            w = (m[7] - m[5]) / s;
            x = s / 4;
            y = (m[1] + m[3]) / s;
            z = (m[2] + m[6]) / s;
        } else if (m[4] > m[8]) {
            double s = Math.sqrt(1 + m[4] - m[0] - m[8]) * 2;
            w = (m[2] - m[6]) / s;
            x = (m[1] + m[3]) / s;
            y = s / 4;
            z = (m[5] + m[7]) / s;
        } else {
            double s = Math.sqrt(1 + m[8] - m[0] - m[4]) * 2;
            w = (m[3] - m[1]) / s;
            x = (m[2] + m[6]) / s;
            y = (m[5] + m[7]) / s;
            z = s / 4;
        }
        return normalised(new double[] {w, x, y, z});
    }

    static double[] toMatrix(double[] q) {
        double w = q[0];
        double x = q[1];
        double y = q[2];
        double z = q[3];
        return new double[] {
            1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)};
    }

    static double[] slerp(double[] from, double[] to, double share) {
        double dot = from[0] * to[0] + from[1] * to[1] + from[2] * to[2] + from[3] * to[3];
        double[] target = to.clone();
        if (dot < 0) {
            dot = -dot;
            for (int i = 0; i < 4; i++) {
                target[i] = -target[i];
            }
        }
        double keep;
        double take;
        if (dot > 0.9995) {
            keep = 1 - share;
            take = share;
        } else {
            double angle = Math.acos(dot);
            double sine = Math.sin(angle);
            keep = Math.sin((1 - share) * angle) / sine;
            take = Math.sin(share * angle) / sine;
        }
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            out[i] = keep * from[i] + take * target[i];
        }
        return normalised(out);
    }

    private static double[] normalised(double[] q) {
        double length = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        return new double[] {q[0] / length, q[1] / length, q[2] / length, q[3] / length};
    }
}
