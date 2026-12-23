package local.pcphone;

final class VisionCycle {

    static final int OFF = 0;
    static final int[] STEPS_S = {5, 10, 30};

    private VisionCycle() {
    }

    static int next(boolean on, int seconds) {
        if (!on) {
            return STEPS_S[0];
        }
        for (int step : STEPS_S) {
            if (step > seconds) {
                return step;
            }
        }
        return OFF;
    }

    static String label(boolean on, int seconds) {
        return on ? "Every " + seconds + " s" : "Off";
    }
}
