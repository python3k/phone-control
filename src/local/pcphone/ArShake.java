package local.pcphone;

import java.util.Locale;

// How much the GL picture shakes, with and without the steady picture (ArSteady), in pixels of the shown pane. Per
// frame the camera's turn since the previous frame is projected to the upright picture: where the new optical axis
// lies in the previous camera's picture (raw); what is shown moves by that minus the change of the applied steady
// shift. Each motion loses its slow trend (an average over TREND_S, so pans do not count) and the rest is the shake: the
// root mean square over the interval, in picture shares, turned into pixels with the latest shown picture size. Adding
// costs no allocation. The limit is the room the shift had (ArSteady.room) on the axis and at the frame of the largest
// shift, so a shift max equal to the limit means the shift reached the edge.
final class ArShake {

    static final double TREND_S = 0.5;
    static final long GAP_NS = 500_000_000L;

    static final class Reading {
        final double rawPx;
        final double steadyPx;
        final double cutPercent;
        final double shiftMaxPx;
        final double limitPx;
        final int count;

        Reading(double rawPx, double steadyPx, double shiftMaxPx, double limitPx, int count) {
            this.rawPx = rawPx;
            this.steadyPx = steadyPx;
            this.cutPercent = rawPx <= 0 ? 0 : 100 * (1 - steadyPx / rawPx);
            this.shiftMaxPx = shiftMaxPx;
            this.limitPx = limitPx;
            this.count = count;
        }
    }

    private volatile float widthPx;
    private volatile float heightPx;

    private boolean hasPrevious;
    private double previousX;
    private double previousY;
    private double previousZ;
    private double previousW;
    private double previousShiftAcross;
    private double previousShiftDown;
    private long previousNanos;
    private boolean hasTrend;
    private double rawTrendAcross;
    private double rawTrendDown;
    private double shownTrendAcross;
    private double shownTrendDown;

    private int count;
    private double rawSquaresAcross;
    private double rawSquaresDown;
    private double shownSquaresAcross;
    private double shownSquaresDown;
    private double shiftMaxAcross;
    private double shiftMaxDown;
    private double roomAtMaxAcross;
    private double roomAtMaxDown;

    // The whole shown picture's size in pane pixels, digital zoom and steady crop included.
    void scale(float width, float height) {
        widthPx = width;
        heightPx = height;
    }

    // One drawn frame while tracking: the real orientation (x, y, z, w) and the steady shift applied to it (shares of
    // the upright picture, 0 while the steady picture is off).
    synchronized void add(double x, double y, double z, double w, double shiftAcross, double shiftDown, ArCameraModel model, int turn, long nanos) {
        add(x, y, z, w, shiftAcross, shiftDown, 0, 0, model, turn, nanos);
    }

    // As above, with the room the shift had (shares across and down).
    synchronized void add(double x, double y, double z, double w, double shiftAcross, double shiftDown, double roomAcross, double roomDown,
            ArCameraModel model, int turn, long nanos) {
        double length = Math.sqrt(x * x + y * y + z * z + w * w);
        if (length <= 0) {
            forget();
            return;
        }
        x /= length;
        y /= length;
        z /= length;
        w /= length;
        long dtNs = nanos - previousNanos;
        if (!hasPrevious || dtNs <= 0 || dtNs > GAP_NS) {
            remember(x, y, z, w, shiftAcross, shiftDown, nanos);
            hasTrend = false;
            return;
        }
        double ax = -previousX;
        double ay = -previousY;
        double az = -previousZ;
        double aw = previousW;
        double rx = aw * x + ax * w + ay * z - az * y;
        double ry = aw * y - ax * z + ay * w + az * x;
        double rz = aw * z + ax * y - ay * x + az * w;
        double rw = aw * w - ax * x - ay * y - az * z;
        double axisX = -2 * (rw * ry + rx * rz);
        double axisY = 2 * (rw * rx - ry * rz);
        double depth = 1 - 2 * (rx * rx + ry * ry);
        if (depth < 1e-6) {
            remember(x, y, z, w, shiftAcross, shiftDown, nanos);
            hasTrend = false;
            return;
        }
        double sensorAcross = model.fx * axisX / depth;
        double sensorDown = -model.fy * axisY / depth;
        double rawAcross;
        double rawDown;
        switch (((turn % 360) + 360) % 360) {
            case 90:
                rawAcross = -sensorDown;
                rawDown = sensorAcross;
                break;
            case 180:
                rawAcross = -sensorAcross;
                rawDown = -sensorDown;
                break;
            case 270:
                rawAcross = sensorDown;
                rawDown = -sensorAcross;
                break;
            default:
                rawAcross = sensorAcross;
                rawDown = sensorDown;
        }
        double shownAcross = rawAcross - (shiftAcross - previousShiftAcross);
        double shownDown = rawDown - (shiftDown - previousShiftDown);
        remember(x, y, z, w, shiftAcross, shiftDown, nanos);
        if (Math.abs(shiftAcross) >= shiftMaxAcross) {
            shiftMaxAcross = Math.abs(shiftAcross);
            roomAtMaxAcross = roomAcross;
        }
        if (Math.abs(shiftDown) >= shiftMaxDown) {
            shiftMaxDown = Math.abs(shiftDown);
            roomAtMaxDown = roomDown;
        }
        if (!hasTrend) {
            hasTrend = true;
            rawTrendAcross = rawAcross;
            rawTrendDown = rawDown;
            shownTrendAcross = shownAcross;
            shownTrendDown = shownDown;
            return;
        }
        double dt = dtNs / 1e9;
        double alpha = dt / (TREND_S + dt);
        rawTrendAcross += alpha * (rawAcross - rawTrendAcross);
        rawTrendDown += alpha * (rawDown - rawTrendDown);
        shownTrendAcross += alpha * (shownAcross - shownTrendAcross);
        shownTrendDown += alpha * (shownDown - shownTrendDown);
        double rawRestAcross = rawAcross - rawTrendAcross;
        double rawRestDown = rawDown - rawTrendDown;
        double shownRestAcross = shownAcross - shownTrendAcross;
        double shownRestDown = shownDown - shownTrendDown;
        rawSquaresAcross += rawRestAcross * rawRestAcross;
        rawSquaresDown += rawRestDown * rawRestDown;
        shownSquaresAcross += shownRestAcross * shownRestAcross;
        shownSquaresDown += shownRestDown * shownRestDown;
        count++;
    }

    // Not tracking (or no GL frame): the next frame starts over, without a jump between the two.
    synchronized void forget() {
        hasPrevious = false;
        hasTrend = false;
    }

    // The interval since the previous take, and a new one starts; the trend and the previous frame carry on.
    synchronized Reading take() {
        double width = widthPx;
        double height = heightPx;
        boolean acrossLarger = shiftMaxAcross * width >= shiftMaxDown * height;
        Reading reading = new Reading(
            rms(rawSquaresAcross, rawSquaresDown, width, height, count),
            rms(shownSquaresAcross, shownSquaresDown, width, height, count),
            Math.max(shiftMaxAcross * width, shiftMaxDown * height),
            acrossLarger ? roomAtMaxAcross * width : roomAtMaxDown * height, count);
        count = 0;
        rawSquaresAcross = 0;
        rawSquaresDown = 0;
        shownSquaresAcross = 0;
        shownSquaresDown = 0;
        shiftMaxAcross = 0;
        shiftMaxDown = 0;
        roomAtMaxAcross = 0;
        roomAtMaxDown = 0;
        return reading;
    }

    synchronized void reset() {
        forget();
        take();
    }

    // The log line, or null when no GL frame was measured (CPU drawing).
    static String line(Reading reading) {
        if (reading.count == 0) {
            return null;
        }
        return String.format(Locale.ROOT, "ar steady shake raw=%.1f px steady=%.1f px cut=%.0f%% shift max=%.1f px limit=%.1f px n=%d",
            reading.rawPx, reading.steadyPx, reading.cutPercent, reading.shiftMaxPx, reading.limitPx, reading.count);
    }

    private void remember(double x, double y, double z, double w, double shiftAcross, double shiftDown, long nanos) {
        hasPrevious = true;
        previousX = x;
        previousY = y;
        previousZ = z;
        previousW = w;
        previousShiftAcross = shiftAcross;
        previousShiftDown = shiftDown;
        previousNanos = nanos;
    }

    private static double rms(double squaresAcross, double squaresDown, double width, double height, int count) {
        return count == 0 ? 0 : Math.sqrt((squaresAcross * width * width + squaresDown * height * height) / count);
    }
}
