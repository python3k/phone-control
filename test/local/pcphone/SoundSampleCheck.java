package local.pcphone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

public final class SoundSampleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        SoundSample sample = new SoundSample(1, 70);
        short[] frame = new short[SpeechSegmenter.FRAME_SAMPLES];
        Arrays.fill(frame, (short) -16384);
        sample.add(frame, 0.25f);
        Arrays.fill(frame, (short) 8192);
        sample.add(frame, SoundSample.SKIPPED);
        expect("not full yet", false, sample.isFull());
        expect("scores so far", "[0.25, -1.0]", Arrays.toString(sample.scores()));
        float[] decoded = WavDecoder.decode(new ByteArrayInputStream(sample.wav()));
        expect("only recorded samples", 2 * SpeechSegmenter.FRAME_SAMPLES, decoded.length);
        expect("first frame kept although the buffer was reused", -0.5f, decoded[0]);
        expect("second frame", 0.25f, decoded[decoded.length - 1]);
        while (!sample.isFull()) {
            sample.add(frame, 0f);
        }
        expect("one second of frames", SpeechSegmenter.framesFor(1000), sample.scores().length);
        expect("zero seconds", true, refused(0));
        expect("too long", true, refused(SoundSample.MAX_SECONDS + 1));
        expect("longest", false, refused(SoundSample.MAX_SECONDS));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static boolean refused(int seconds) {
        try {
            new SoundSample(seconds, 0);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
