package local.pcphone;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class SoundSample {

    static final int MAX_SECONDS = 30;
    static final float SKIPPED = -1f;
    private static final int WAV_HEADER_BYTES = 44;

    final long firstFrame;
    private final short[] samples;
    private final float[] scores;
    private int frames;

    SoundSample(int seconds, long firstFrame) {
        if (seconds < 1 || seconds > MAX_SECONDS) {
            throw new IllegalArgumentException("give 1 to " + MAX_SECONDS + " seconds");
        }
        int wantedFrames = SpeechSegmenter.framesFor(seconds * 1000);
        this.firstFrame = firstFrame;
        samples = new short[wantedFrames * SpeechSegmenter.FRAME_SAMPLES];
        scores = new float[wantedFrames];
    }

    void add(short[] frame, float score) {
        System.arraycopy(frame, 0, samples, frames * SpeechSegmenter.FRAME_SAMPLES, SpeechSegmenter.FRAME_SAMPLES);
        scores[frames] = score;
        frames++;
    }

    boolean isFull() {
        return frames == scores.length;
    }

    float[] scores() {
        return Arrays.copyOf(scores, frames);
    }

    byte[] wav() {
        int sampleCount = frames * SpeechSegmenter.FRAME_SAMPLES;
        int dataBytes = sampleCount * 2;
        ByteBuffer wav = ByteBuffer.allocate(WAV_HEADER_BYTES + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        wav.put(ascii("RIFF")).putInt(WAV_HEADER_BYTES - 8 + dataBytes).put(ascii("WAVE"));
        wav.put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) 1);
        wav.putInt(SpeechSegmenter.SAMPLE_RATE).putInt(SpeechSegmenter.SAMPLE_RATE * 2).putShort((short) 2).putShort((short) 16);
        wav.put(ascii("data")).putInt(dataBytes);
        for (int index = 0; index < sampleCount; index++) {
            wav.putShort(samples[index]);
        }
        return wav.array();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
