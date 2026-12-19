package local.pcphone;

import java.util.Arrays;

final class SpeechSegmenter {

    static final int SAMPLE_RATE = 16000;
    static final int FRAME_SAMPLES = 512;
    static final float SPEECH_THRESHOLD = 0.5f; // provisional: the Silero default, settle with road tests
    static final int START_SPEECH_MS = 100; // provisional: settle with road tests
    static final int END_SILENCE_MS = 800; // provisional: pause that closes one audio segment, settle with road tests
    static final int PRE_ROLL_MS = 2000; // provisional: agreed start value
    static final int MAX_PHRASE_MS = 30000;
    static final int TAIL_PAD_MS = 300;
    static final int LEAD_KEPT_WHILE_SPEAKING_MS = 500; // provisional: audio kept before the voice ends, settle with road tests

    enum Decision {
        NOTHING,
        SPEECH_STARTED,
        PHRASE_READY
    }

    static final class Phrase {

        final float[] audio;
        final int speechFrames;

        Phrase(float[] audio, int speechFrames) {
            this.audio = audio;
            this.speechFrames = speechFrames;
        }

        int speechMs() {
            return speechFrames * FRAME_SAMPLES * 1000 / SAMPLE_RATE;
        }
    }

    private final int startFrames;
    private final int endSilenceFrames;
    private final int maxPhraseSamples;
    private final int tailPadFrames;
    private final SampleRing preRoll;
    private final float[] phraseBuffer;

    private boolean collecting;
    private int speechRun;
    private int phraseSamples;
    private int speechFrames;
    private int silenceRun;
    private Phrase readyPhrase;

    SpeechSegmenter(int preRollFrames, int startFrames, int endSilenceFrames, int maxPhraseFrames, int tailPadFrames) {
        this.startFrames = startFrames;
        this.endSilenceFrames = endSilenceFrames;
        this.maxPhraseSamples = maxPhraseFrames * FRAME_SAMPLES;
        this.tailPadFrames = tailPadFrames;
        int preRollSamples = (preRollFrames + startFrames) * FRAME_SAMPLES;
        this.preRoll = new SampleRing(preRollSamples);
        this.phraseBuffer = new float[Math.max(maxPhraseSamples, preRollSamples) + FRAME_SAMPLES];
    }

    static SpeechSegmenter standard() {
        return new SpeechSegmenter(framesFor(PRE_ROLL_MS), framesFor(START_SPEECH_MS), framesFor(END_SILENCE_MS), framesFor(MAX_PHRASE_MS), framesFor(TAIL_PAD_MS));
    }

    static int framesFor(int milliseconds) {
        int samples = milliseconds * SAMPLE_RATE / 1000;
        return (samples + FRAME_SAMPLES - 1) / FRAME_SAMPLES;
    }

    Decision onFrame(float[] frame, float speechProbability) {
        boolean speech = speechProbability >= SPEECH_THRESHOLD;
        if (collecting) {
            return collect(frame, speech);
        }
        return waitForSpeech(frame, speech);
    }

    boolean isCollecting() {
        return collecting;
    }

    float[] recentAudio(int samples) {
        if (!collecting || phraseSamples == 0) {
            return null;
        }
        int length = Math.min(samples, phraseSamples);
        return Arrays.copyOfRange(phraseBuffer, phraseSamples - length, phraseSamples);
    }

    Phrase takePhrase() {
        Phrase phrase = readyPhrase;
        readyPhrase = null;
        return phrase;
    }

    Decision flush() {
        if (!collecting || speechFrames == 0) {
            reset();
            return Decision.NOTHING;
        }
        completePhrase();
        collecting = false;
        return Decision.PHRASE_READY;
    }

    void restWhileSpeaking(float[] frame, int keepFrames) {
        collecting = false;
        speechRun = 0;
        phraseSamples = 0;
        speechFrames = 0;
        silenceRun = 0;
        readyPhrase = null;
        preRoll.write(frame, frame.length);
        preRoll.keepNewest(keepFrames * FRAME_SAMPLES);
    }

    void reset() {
        collecting = false;
        speechRun = 0;
        phraseSamples = 0;
        speechFrames = 0;
        silenceRun = 0;
        readyPhrase = null;
        preRoll.clear();
    }

    private Decision waitForSpeech(float[] frame, boolean speech) {
        preRoll.write(frame, frame.length);
        speechRun = speech ? speechRun + 1 : 0;
        if (speechRun < startFrames) {
            return Decision.NOTHING;
        }
        float[] lead = preRoll.snapshot();
        System.arraycopy(lead, 0, phraseBuffer, 0, lead.length);
        phraseSamples = lead.length;
        speechFrames = speechRun;
        silenceRun = 0;
        collecting = true;
        return Decision.SPEECH_STARTED;
    }

    private Decision collect(float[] frame, boolean speech) {
        System.arraycopy(frame, 0, phraseBuffer, phraseSamples, frame.length);
        phraseSamples += frame.length;
        if (speech) {
            speechFrames++;
            silenceRun = 0;
        } else {
            silenceRun++;
        }
        if (silenceRun >= endSilenceFrames) {
            completePhrase();
            collecting = false;
            return Decision.PHRASE_READY;
        }
        if (phraseSamples >= maxPhraseSamples) {
            completePhrase();
            collecting = true;
            return Decision.PHRASE_READY;
        }
        return Decision.NOTHING;
    }

    private void completePhrase() {
        int paddedSilenceFrames = Math.max(0, silenceRun - tailPadFrames);
        int length = phraseSamples - paddedSilenceFrames * FRAME_SAMPLES;
        float[] audio = Arrays.copyOf(phraseBuffer, length);
        readyPhrase = new Phrase(audio, speechFrames);
        phraseSamples = 0;
        speechFrames = 0;
        silenceRun = 0;
        speechRun = 0;
        preRoll.clear();
    }
}
