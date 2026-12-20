package local.pcphone;

import java.util.Locale;

final class SoundSecond {

    static final int FRAMES = SpeechSegmenter.framesFor(1000);
    private static final double SILENCE_FLOOR = 1e-9;

    private int frames;
    private int skippedFrames;
    private int speechFrames;
    private long samples;
    private long zeroSamples;
    private double squareSum;
    private float peak;
    private float speechMax;

    void add(float[] frame, float speechProbability) {
        measure(frame);
        speechMax = Math.max(speechMax, speechProbability);
        if (speechProbability >= SpeechSegmenter.SPEECH_THRESHOLD) {
            speechFrames++;
        }
    }

    void addSkipped(float[] frame) {
        measure(frame);
        skippedFrames++;
    }

    boolean isFull() {
        return frames >= FRAMES;
    }

    String takeLine() {
        String line = String.format(Locale.ROOT,
            "level=%.1fdB peak=%.1fdB zeros=%d%% speech_max=%.3f speech_frames=%d/%d skipped_while_speaking=%d",
            decibels(Math.sqrt(squareSum / Math.max(1, samples))), decibels(peak), zeroSamples * 100 / Math.max(1, samples),
            speechMax, speechFrames, frames, skippedFrames);
        frames = 0;
        skippedFrames = 0;
        speechFrames = 0;
        samples = 0;
        zeroSamples = 0;
        squareSum = 0;
        peak = 0;
        speechMax = 0;
        return line;
    }

    private void measure(float[] frame) {
        frames++;
        samples += frame.length;
        for (float sample : frame) {
            squareSum += sample * sample;
            peak = Math.max(peak, Math.abs(sample));
            if (sample == 0) {
                zeroSamples++;
            }
        }
    }

    private static double decibels(double amplitude) {
        return 20 * Math.log10(amplitude + SILENCE_FLOOR);
    }
}
