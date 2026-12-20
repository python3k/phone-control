package local.pcphone;

final class BargeInRule {

    static final int WINDOW_FRAMES = 10;
    static final int NEEDED_FRAMES = 5;
    static final int SETTLE_MS = 1500; // provisional: the laptop's value, time the echo canceller gets at the start of each answer
    static final float BACKGROUND_FACTOR = 4f;
    static final int MIN_PEAK = 100; // provisional: about -50 dBFS, settle with road tests
    static final float BACKGROUND_WEIGHT = 0.02f;

    private final boolean[] window = new boolean[WINDOW_FRAMES];
    private int next;
    private int counted;
    private int framesIntoAnswer;
    private float background;

    void quietFrame(int peak) {
        background += (peak - background) * BACKGROUND_WEIGHT;
    }

    void answerStarted() {
        framesIntoAnswer = 0;
        counted = 0;
        next = 0;
        java.util.Arrays.fill(window, false);
    }

    int threshold() {
        return Math.max(MIN_PEAK, Math.round(background * BACKGROUND_FACTOR));
    }

    boolean speakingFrame(int peak, float score) {
        framesIntoAnswer++;
        if (framesIntoAnswer <= SpeechSegmenter.framesFor(SETTLE_MS)) {
            return false;
        }
        boolean counts = peak > threshold() && score >= SpeechSegmenter.SPEECH_THRESHOLD;
        counted += (counts ? 1 : 0) - (window[next] ? 1 : 0);
        window[next] = counts;
        next = (next + 1) % WINDOW_FRAMES;
        return counted >= NEEDED_FRAMES;
    }

    static int peakOf(short[] frame) {
        int peak = 0;
        for (short sample : frame) {
            peak = Math.max(peak, Math.abs((int) sample));
        }
        return peak;
    }
}
