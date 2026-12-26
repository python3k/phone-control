package local.pcphone;

// Which two views of a figure show from the camera's direction, and how much of the second: the views are points on
// the sphere around the figure (azimuth, elevation), the camera is one more, and the two nearest by great-circle
// distance are cross-faded. The weights are inverse distances minus the inverse distance of the third nearest, so a
// view fades to nothing before another takes its place: walking around, or up and down, never jumps. Where no view
// lies near the camera's elevation, the nearest ones show as they are.
final class ViewBlend {

    final int first;
    final int second;
    final double secondWeight;

    // How much of each step between two views is cross-faded (pcphone config npc-view-fade): 0 switches hard, 1 mixes
    // all the way as the inverse distances give (a faint double image most of the time). In between, one view shows
    // sharp and the second fades in only near the midpoint.
    static final String FADE_KEY = "npc_view_fade";
    static final double DEFAULT_FADE = 0.25;
    static volatile double fade = DEFAULT_FADE;

    static void load(android.content.Context context) {
        fade = clampFade(context.getSharedPreferences(VoiceService.SETTINGS, android.content.Context.MODE_PRIVATE)
            .getFloat(FADE_KEY, (float) DEFAULT_FADE));
    }

    static void store(android.content.Context context, double value) {
        fade = clampFade(value);
        context.getSharedPreferences(VoiceService.SETTINGS, android.content.Context.MODE_PRIVATE).edit()
            .putFloat(FADE_KEY, (float) fade).apply();
    }

    static double clampFade(double value) {
        return Double.isNaN(value) ? DEFAULT_FADE : Math.max(0, Math.min(1, value));
    }

    // The second view's share (0..0.5) after sharpening: zero until the last part of the way to the midpoint, then a
    // smooth rise to half at the midpoint itself.
    static double sharpen(double weight, double fade) {
        if (fade >= 1) {
            return weight;
        }
        if (fade <= 0) {
            return 0;
        }
        double band = 0.5 * fade;
        double t = Math.max(0, Math.min(1, (weight - (0.5 - band)) / band));
        return 0.5 * t * t * (3 - 2 * t);
    }

    ViewBlend(int first, int second, double secondWeight) {
        this.first = first;
        this.second = second;
        this.secondWeight = secondWeight;
    }

    // -1/-1 when there is no view; one view shows alone at every angle.
    static ViewBlend of(double[] azimuths, double[] elevations, double cameraAzimuth, double cameraElevation) {
        return of(azimuths, elevations, cameraAzimuth, cameraElevation, fade);
    }

    static ViewBlend of(double[] azimuths, double[] elevations, double cameraAzimuth, double cameraElevation, double fade) {
        int count = azimuths.length;
        if (count == 0) {
            return new ViewBlend(-1, -1, 0);
        }
        int first = -1;
        int second = -1;
        int third = -1;
        double[] gap = new double[count];
        for (int i = 0; i < count; i++) {
            gap[i] = distanceDegrees(azimuths[i], elevations[i], cameraAzimuth, cameraElevation);
            if (first < 0 || gap[i] < gap[first]) {
                third = second;
                second = first;
                first = i;
            } else if (second < 0 || gap[i] < gap[second]) {
                third = second;
                second = i;
            } else if (third < 0 || gap[i] < gap[third]) {
                third = i;
            }
        }
        if (second < 0 || gap[first] < 1e-6) {
            return new ViewBlend(first, first, 0);
        }
        double beyond = third < 0 ? 0 : 1 / Math.max(gap[third], 1e-6);
        double nearWeight = 1 / gap[first] - beyond;
        double farWeight = 1 / gap[second] - beyond;
        double total = nearWeight + farWeight;
        double weight = total <= 1e-12 ? 0.5 : farWeight / total;
        return new ViewBlend(first, second, sharpen(Math.max(0, Math.min(0.5, weight)), fade));
    }

    // The angle between two directions from the figure, degrees.
    static double distanceDegrees(double azimuthA, double elevationA, double azimuthB, double elevationB) {
        double a = Math.toRadians(elevationA);
        double b = Math.toRadians(elevationB);
        double around = Math.toRadians(azimuthA - azimuthB);
        double cos = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(around);
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
    }

    // The camera's height angle over the figure's eye line (world y up), degrees.
    static double cameraElevationDegrees(float[] feet, double heightM, float[] camera) {
        double eyeY = feet[1] + heightM * NpcFigure.EYE_SHARE;
        double across = Math.hypot(camera[0] - feet[0], camera[2] - feet[2]);
        return Math.toDegrees(Math.atan2(camera[1] - eyeY, across));
    }
}
