package local.pcphone;

import java.util.ArrayList;
import java.util.List;

public final class SegmenterCheck {

    private static final float SPEECH = 0.9f;
    private static final float SILENCE = 0.05f;
    private static final int PRE_ROLL = 5;
    private static final int START = 2;
    private static final int END_SILENCE = 10;
    private static final int MAX_PHRASE = 40;
    private static final int TAIL_PAD = 3;

    private static int failures;
    private static int checks;

    public static void main(String[] args) {
        ringKeepsNewestSamplesAfterWrapAround();
        ringReturnsEverythingBeforeItIsFull();
        ringIsEmptyAfterClear();
        phraseIncludesPreRollBeforeSpeech();
        preRollIsShortWhenNotEnoughAudioCameBefore();
        shortBlipDoesNotStartAPhrase();
        pauseLongerThanEndSilenceSplitsIntoTwoPhrases();
        pauseShorterThanEndSilenceKeepsOnePhrase();
        trailingSilenceIsTrimmedToTailPad();
        longSpeechIsCutAtTheMaximumLength();
        secondPhraseDoesNotRepeatAudioOfTheFirst();
        flushClosesAnOpenPhrase();
        resetDiscardsAnOpenPhrase();
        restWhileSpeakingKeepsOnlyTheNewestFrames();
        guardRejectsTooLittleSpeech();
        guardRejectsEmptyAndMarkerAndPunctuationOnly();
        guardRejectsRepeatedTokens();
        guardAcceptsOrdinarySentences();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void ringKeepsNewestSamplesAfterWrapAround() {
        SampleRing ring = new SampleRing(4);
        ring.write(new float[] {1, 2, 3}, 3);
        ring.write(new float[] {4, 5, 6}, 3);
        expect("ring size after wrap", 4, ring.size());
        expectArray("ring newest four after wrap", new float[] {3, 4, 5, 6}, ring.snapshot());
    }

    private static void ringReturnsEverythingBeforeItIsFull() {
        SampleRing ring = new SampleRing(8);
        ring.write(new float[] {1, 2, 3}, 3);
        expectArray("ring partly filled", new float[] {1, 2, 3}, ring.snapshot());
    }

    private static void ringIsEmptyAfterClear() {
        SampleRing ring = new SampleRing(4);
        ring.write(new float[] {1, 2}, 2);
        ring.clear();
        expect("ring size after clear", 0, ring.size());
        ring.write(new float[] {7}, 1);
        expectArray("ring after clear and one write", new float[] {7}, ring.snapshot());
    }

    private static void phraseIncludesPreRollBeforeSpeech() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.silence(20);
        int firstSpeechFrame = feed.frameCount();
        feed.speech(6);
        feed.silence(END_SILENCE);
        SpeechSegmenter.Phrase phrase = feed.phrases.get(0);
        float firstValue = phrase.audio[0];
        expect("pre-roll starts PRE_ROLL frames before the first speech frame", frameValue(firstSpeechFrame - PRE_ROLL), firstValue);
        int expectedFrames = PRE_ROLL + 6 + TAIL_PAD;
        expect("phrase length in frames", expectedFrames, phrase.audio.length / SpeechSegmenter.FRAME_SAMPLES);
        expect("speech frames counted", 6, phrase.speechFrames);
    }

    private static void preRollIsShortWhenNotEnoughAudioCameBefore() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.silence(1);
        feed.speech(4);
        feed.silence(END_SILENCE);
        SpeechSegmenter.Phrase phrase = feed.phrases.get(0);
        expect("phrase starts at the first frame ever recorded", frameValue(0), phrase.audio[0]);
    }

    private static void shortBlipDoesNotStartAPhrase() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.silence(5);
        feed.speech(START - 1);
        feed.silence(30);
        expect("phrases from a blip shorter than START frames", 0, feed.phrases.size());
        expect("speech starts from a blip", 0, feed.starts);
    }

    private static void pauseLongerThanEndSilenceSplitsIntoTwoPhrases() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.speech(6);
        feed.silence(END_SILENCE);
        feed.silence(5);
        feed.speech(6);
        feed.silence(END_SILENCE);
        expect("phrases after a long pause", 2, feed.phrases.size());
        expect("speech starts after a long pause", 2, feed.starts);
    }

    private static void pauseShorterThanEndSilenceKeepsOnePhrase() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.speech(6);
        feed.silence(END_SILENCE - 1);
        feed.speech(6);
        feed.silence(END_SILENCE);
        expect("phrases after a short pause", 1, feed.phrases.size());
        expect("speech frames in the joined phrase", 12, feed.phrases.get(0).speechFrames);
        expect("speech starts for a short pause", 1, feed.starts);
    }

    private static void trailingSilenceIsTrimmedToTailPad() {
        SpeechSegmenter segmenter = new SpeechSegmenter(0, START, END_SILENCE, MAX_PHRASE, TAIL_PAD);
        Feed feed = new Feed(segmenter);
        feed.speech(5);
        feed.silence(END_SILENCE);
        int frames = feed.phrases.get(0).audio.length / SpeechSegmenter.FRAME_SAMPLES;
        expect("audio ends TAIL_PAD frames after the last speech frame", 5 + TAIL_PAD, frames);
    }

    private static void longSpeechIsCutAtTheMaximumLength() {
        SpeechSegmenter segmenter = new SpeechSegmenter(0, START, END_SILENCE, MAX_PHRASE, TAIL_PAD);
        Feed feed = new Feed(segmenter);
        feed.speech(MAX_PHRASE * 2 + 10);
        feed.silence(END_SILENCE);
        expect("phrases from speech of more than twice the cap", 3, feed.phrases.size());
        boolean allWithinCap = true;
        for (SpeechSegmenter.Phrase phrase : feed.phrases) {
            allWithinCap &= phrase.audio.length <= (MAX_PHRASE + 1) * SpeechSegmenter.FRAME_SAMPLES;
        }
        expect("every phrase within the cap", true, allWithinCap);
        expect("only one speech start while speech never stops", 1, feed.starts);
    }

    private static void secondPhraseDoesNotRepeatAudioOfTheFirst() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.speech(6);
        feed.silence(END_SILENCE);
        int lastFrameOfFirst = feed.frameCount() - 1;
        feed.silence(2);
        feed.speech(6);
        feed.silence(END_SILENCE);
        float firstSampleOfSecond = feed.phrases.get(1).audio[0];
        expect("second phrase starts after the end of the first", true, firstSampleOfSecond > frameValue(lastFrameOfFirst));
    }

    private static void flushClosesAnOpenPhrase() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.speech(6);
        SpeechSegmenter.Decision decision = segmenter.flush();
        expect("flush decision", SpeechSegmenter.Decision.PHRASE_READY, decision);
        expect("flushed speech frames", 6, segmenter.takePhrase().speechFrames);
        expect("collecting after flush", false, segmenter.isCollecting());
    }

    private static void resetDiscardsAnOpenPhrase() {
        SpeechSegmenter segmenter = newSegmenter();
        Feed feed = new Feed(segmenter);
        feed.speech(6);
        segmenter.reset();
        expect("flush after reset", SpeechSegmenter.Decision.NOTHING, segmenter.flush());
        expect("phrase after reset", null, segmenter.takePhrase());
    }

    private static void restWhileSpeakingKeepsOnlyTheNewestFrames() {
        SpeechSegmenter segmenter = newSegmenter();
        for (int value = 1; value <= 20; value++) {
            segmenter.restWhileSpeaking(filledFrame(value), 2);
        }
        SpeechSegmenter.Phrase phrase = null;
        for (int value = 21; value <= 24; value++) {
            segmenter.onFrame(filledFrame(value), SPEECH);
        }
        for (int value = 25; value < 25 + END_SILENCE; value++) {
            if (segmenter.onFrame(filledFrame(value), SILENCE) == SpeechSegmenter.Decision.PHRASE_READY) {
                phrase = segmenter.takePhrase();
            }
        }
        expect("a phrase was produced after resting", true, phrase != null);
        expect("phrase starts two frames before the speech", 19f, phrase.audio[0]);
    }

    private static float[] filledFrame(float value) {
        float[] frame = new float[SpeechSegmenter.FRAME_SAMPLES];
        java.util.Arrays.fill(frame, value);
        return frame;
    }

    private static void guardRejectsTooLittleSpeech() {
        expect("100 ms of speech", false, TranscriptGuard.hasEnoughSpeech(100));
        expect("300 ms of speech", false, TranscriptGuard.hasEnoughSpeech(300));
        expect("400 ms of speech", true, TranscriptGuard.hasEnoughSpeech(400));
    }

    private static void guardRejectsEmptyAndMarkerAndPunctuationOnly() {
        expect("blank text", "empty", TranscriptGuard.rejectionReason("   "));
        expect("blank audio marker", "non_speech_marker", TranscriptGuard.rejectionReason(" [BLANK_AUDIO] "));
        expect("music marker", "non_speech_marker", TranscriptGuard.rejectionReason("(music)"));
        expect("punctuation only", "no_words", TranscriptGuard.rejectionReason(" ... "));
    }

    private static void guardRejectsRepeatedTokens() {
        expect("four repeated words", "repeated_token", TranscriptGuard.rejectionReason("you you you you"));
        expect("repeats with punctuation and case", "repeated_token", TranscriptGuard.rejectionReason("Thank. thank, THANK thank"));
        expect("three repeated words are allowed", null, TranscriptGuard.rejectionReason("no no no"));
    }

    private static void guardAcceptsOrdinarySentences() {
        expect("short answer", null, TranscriptGuard.rejectionReason(" Thank you. "));
        expect("ordinary sentence", null, TranscriptGuard.rejectionReason("Open the navigation app please"));
    }

    private static SpeechSegmenter newSegmenter() {
        return new SpeechSegmenter(PRE_ROLL, START, END_SILENCE, MAX_PHRASE, TAIL_PAD);
    }

    private static float frameValue(int frameNumber) {
        return frameNumber + 1;
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        boolean same = expected == null ? actual == null : expected.equals(actual);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }

    private static void expectArray(String name, float[] expected, float[] actual) {
        checks++;
        boolean same = java.util.Arrays.equals(expected, actual);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + java.util.Arrays.toString(expected) + " but was " + java.util.Arrays.toString(actual));
        }
    }

    private static final class Feed {

        private final SpeechSegmenter segmenter;
        private final List<SpeechSegmenter.Phrase> phrases = new ArrayList<>();
        private int frames;
        private int starts;

        Feed(SpeechSegmenter segmenter) {
            this.segmenter = segmenter;
        }

        int frameCount() {
            return frames;
        }

        void speech(int count) {
            push(count, SPEECH);
        }

        void silence(int count) {
            push(count, SILENCE);
        }

        private void push(int count, float probability) {
            for (int index = 0; index < count; index++) {
                float[] frame = new float[SpeechSegmenter.FRAME_SAMPLES];
                java.util.Arrays.fill(frame, frameValue(frames));
                frames++;
                SpeechSegmenter.Decision decision = segmenter.onFrame(frame, probability);
                if (decision == SpeechSegmenter.Decision.SPEECH_STARTED) {
                    starts++;
                } else if (decision == SpeechSegmenter.Decision.PHRASE_READY) {
                    phrases.add(segmenter.takePhrase());
                }
            }
        }
    }
}
