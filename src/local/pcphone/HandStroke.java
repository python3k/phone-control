package local.pcphone;

import java.util.Random;

// A pen stroke around a box, deliberately imperfect: a small wobble, and the end runs on past the start, as when
// someone circles a thing with a pen. The same seed gives the same stroke, so it never jitters between frames.
final class HandStroke {

    static final int POINTS = 96;
    private static final double TURN = 2 * Math.PI;

    private HandStroke() {
    }

    // x, y pairs in view pixels, in drawing order.
    static float[] around(DrawShape.Kind kind, float left, float top, float right, float bottom, long seed) {
        Random random = new Random(seed);
        return kind == DrawShape.Kind.RECT ? rectangle(left, top, right, bottom, random) : oval(left, top, right, bottom, random);
    }

    private static float[] oval(float left, float top, float right, float bottom, Random random) {
        double centreX = (left + right) / 2.0;
        double centreY = (top + bottom) / 2.0;
        double radiusX = (right - left) / 2.0;
        double radiusY = (bottom - top) / 2.0;
        double start = Math.toRadians(-150 + 50 * random.nextDouble());
        double overshoot = 0.08 + 0.07 * random.nextDouble();
        double wobbleA = 0.015 + 0.015 * random.nextDouble();
        double wobbleB = 0.010 + 0.010 * random.nextDouble();
        double phaseA = TURN * random.nextDouble();
        double phaseB = TURN * random.nextDouble();
        double drift = 0.04 + 0.04 * random.nextDouble();
        float[] points = new float[POINTS * 2];
        for (int i = 0; i < POINTS; i++) {
            double share = i / (double) (POINTS - 1);
            double travelled = share * TURN * (1 + overshoot);
            double angle = start - travelled;
            double scale = 1 + wobbleA * Math.sin(2 * travelled + phaseA) + wobbleB * Math.sin(3 * travelled + phaseB) + drift * share;
            points[2 * i] = (float) (centreX + Math.cos(angle) * radiusX * scale);
            points[2 * i + 1] = (float) (centreY + Math.sin(angle) * radiusY * scale);
        }
        return points;
    }

    private static float[] rectangle(float left, float top, float right, float bottom, Random random) {
        double width = right - left;
        double height = bottom - top;
        double perimeter = 2 * (width + height);
        double startAt = perimeter * 0.02 * random.nextDouble();
        double overshoot = 0.05 + 0.05 * random.nextDouble();
        double amplitude = Math.max(1.5, 0.02 * Math.min(width, height));
        double phaseA = TURN * random.nextDouble();
        double phaseB = TURN * random.nextDouble();
        double drift = amplitude * (1 + random.nextDouble());
        float[] points = new float[POINTS * 2];
        for (int i = 0; i < POINTS; i++) {
            double share = i / (double) (POINTS - 1);
            double along = (startAt + share * perimeter * (1 + overshoot)) % perimeter;
            double loop = share * TURN;
            double outward = amplitude * (0.6 * Math.sin(3 * loop + phaseA) + 0.4 * Math.sin(7 * loop + phaseB)) + drift * share;
            double x;
            double y;
            if (along < width) {
                x = left + along;
                y = top - outward;
            } else if (along < width + height) {
                x = right + outward;
                y = top + (along - width);
            } else if (along < 2 * width + height) {
                x = right - (along - width - height);
                y = bottom + outward;
            } else {
                x = left - outward;
                y = bottom - (along - 2 * width - height);
            }
            points[2 * i] = (float) x;
            points[2 * i + 1] = (float) y;
        }
        return points;
    }

    // The part of the stroke drawn on so far (progress 0..1), ending exactly where the pen is now.
    static float[] tracedPart(float[] points, float progress) {
        int count = points.length / 2;
        float position = Math.max(0f, Math.min(1f, progress)) * (count - 1);
        int whole = (int) Math.floor(position);
        float rest = position - whole;
        int kept = whole + 1 + (rest > 0 ? 1 : 0);
        float[] part = new float[kept * 2];
        System.arraycopy(points, 0, part, 0, (whole + 1) * 2);
        if (rest > 0) {
            part[2 * whole + 2] = points[2 * whole] + (points[2 * whole + 2] - points[2 * whole]) * rest;
            part[2 * whole + 3] = points[2 * whole + 1] + (points[2 * whole + 3] - points[2 * whole + 1]) * rest;
        }
        return part;
    }
}
