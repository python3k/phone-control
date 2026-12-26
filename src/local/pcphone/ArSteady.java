package local.pcphone;

// The virtual stabilizer of the GL picture in AR: a smoothed camera orientation follows ARCore's real one (a one-euro
// filter on the rotation: strong smoothing while the phone is held still, little while it pans), and the picture is
// shifted by where the real camera's optical axis lies in the smoothed camera's view. The picture is zoomed in by
// CROP_ZOOM so a shift of up to MARGIN of the shown window on each side never shows an edge. Only the shift is
// corrected (pitch and yaw), not the roll; translation is not smoothed. The overlay, taps, figures and depth all go
// through the same shifted fit, so they stay on the shifted picture.
final class ArSteady {

    static final double MARGIN = 0.06;
    static final double CROP_ZOOM = 1 / (1 - 2 * MARGIN);
    static final double MIN_CUTOFF_HZ = 0.5;
    static final double BETA_HZ_PER_RAD_S = 3.0;
    static final double SPEED_CUTOFF_HZ = 1.0;
    static final double MAX_LAG_RAD = 0.06;
    static final double RESET_AFTER_S = 0.5;

    private double[] smooth;
    private double[] lastReal;
    private double speed;
    private long lastNanos;

    // The smoothed orientation (x, y, z, w) after the real one at this time; the first, or one after a gap, is taken
    // as it is.
    double[] update(double[] real, long nanos) {
        double[] unit = normalized(real);
        double dt = (nanos - lastNanos) / 1e9;
        if (smooth == null || dt <= 0 || dt > RESET_AFTER_S) {
            smooth = unit;
            lastReal = unit;
            speed = 0;
            lastNanos = nanos;
            return smooth.clone();
        }
        double rawSpeed = angle(lastReal, unit) / dt;
        speed += alpha(SPEED_CUTOFF_HZ, dt) * (rawSpeed - speed);
        smooth = slerp(smooth, unit, alpha(MIN_CUTOFF_HZ + BETA_HZ_PER_RAD_S * speed, dt));
        double lag = angle(smooth, unit);
        if (lag > MAX_LAG_RAD) {
            smooth = slerp(smooth, unit, 1 - MAX_LAG_RAD / lag);
        }
        lastReal = unit;
        lastNanos = nanos;
        return smooth.clone();
    }

    void reset() {
        smooth = null;
        lastReal = null;
        speed = 0;
    }

    // Where the real camera's optical axis lies in the smoothed camera's picture, as a shift of the upright picture in
    // shares (across, down): the picture is drawn that much further, so it shows what the smoothed camera would see.
    static double[] shift(double[] real, double[] smooth, ArCameraModel model, int turn) {
        double[] difference = multiply(conjugate(normalized(smooth)), normalized(real));
        double[] axis = rotate(difference, new double[] {0, 0, -1});
        if (axis[2] > -1e-6) {
            return new double[] {0, 0};
        }
        double depth = -axis[2];
        double sensorX = model.cx + model.fx * axis[0] / depth;
        double sensorY = model.cy - model.fy * axis[1] / depth;
        double[] moved = ArMath.sensorToUpright(sensorX, sensorY, turn);
        double[] centre = ArMath.sensorToUpright(model.cx, model.cy, turn);
        return new double[] {moved[0] - centre[0], moved[1] - centre[1]};
    }

    // The shift cut to MARGIN of the shown window (left, top, right, bottom shares) each way, with the crop zoom: the
    // steady part of a PreviewFrame and of the GL draw.
    static float[] steady(double[] shift, float[] window) {
        double spanAcross = window == null ? 1 : window[2] - window[0];
        double spanDown = window == null ? 1 : window[3] - window[1];
        double limitAcross = MARGIN * spanAcross;
        double limitDown = MARGIN * spanDown;
        return new float[] {
            (float) Math.max(-limitAcross, Math.min(limitAcross, shift[0])),
            (float) Math.max(-limitDown, Math.min(limitDown, shift[1])),
            (float) CROP_ZOOM
        };
    }

    static double alpha(double cutoffHz, double dt) {
        double tau = 1 / (2 * Math.PI * cutoffHz);
        return 1 / (1 + tau / dt);
    }

    static double angle(double[] a, double[] b) {
        double dot = Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]);
        return 2 * Math.acos(Math.min(1, dot));
    }

    static double[] slerp(double[] from, double[] to, double t) {
        double dot = from[0] * to[0] + from[1] * to[1] + from[2] * to[2] + from[3] * to[3];
        double[] target = to;
        if (dot < 0) {
            target = new double[] {-to[0], -to[1], -to[2], -to[3]};
            dot = -dot;
        }
        if (dot > 0.999999) {
            return normalized(new double[] {
                from[0] + t * (target[0] - from[0]), from[1] + t * (target[1] - from[1]),
                from[2] + t * (target[2] - from[2]), from[3] + t * (target[3] - from[3])});
        }
        double theta = Math.acos(dot);
        double sin = Math.sin(theta);
        double a = Math.sin((1 - t) * theta) / sin;
        double b = Math.sin(t * theta) / sin;
        return new double[] {a * from[0] + b * target[0], a * from[1] + b * target[1], a * from[2] + b * target[2], a * from[3] + b * target[3]};
    }

    static double[] multiply(double[] a, double[] b) {
        return new double[] {
            a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
            a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
            a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
            a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
        };
    }

    static double[] conjugate(double[] q) {
        return new double[] {-q[0], -q[1], -q[2], q[3]};
    }

    static double[] rotate(double[] q, double[] v) {
        double[] p = multiply(multiply(q, new double[] {v[0], v[1], v[2], 0}), conjugate(q));
        return new double[] {p[0], p[1], p[2]};
    }

    private static double[] normalized(double[] q) {
        double length = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        return length <= 0 ? new double[] {0, 0, 0, 1} : new double[] {q[0] / length, q[1] / length, q[2] / length, q[3] / length};
    }
}
