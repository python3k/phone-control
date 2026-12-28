package local.pcphone;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

final class WhisperListening {

    static final String DEFAULT_MODEL = "base";
    static final List<String> MODELS = Arrays.asList("base", "tiny");
    private volatile String model = DEFAULT_MODEL;
    private volatile String languages = LanguageAllowList.AUTO;
    private String loadedModel;
    private static final String VAD_ASSET = "ggml-silero-v6.2.0.bin";
    private static final int RECORD_BUFFER_MS = 2000;
    private static final int PROBE_EVERY_MS = 1500; // provisional: how often barge-in is checked on text while the AI speaks
    private static final int PROBE_WINDOW_MS = 2500; // provisional: the latest audio transcribed for that check
    private volatile boolean probeInFlight;
    private static final int LEVEL_EVERY_FRAMES = 3;
    private static final long STOP_JOIN_MS = 2000;

    private final Context context;
    private final VoiceService host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger transcriptionsInFlight = new AtomicInteger();

    private ExecutorService worker;
    private WhisperEngine engine;
    private Thread recorder;
    private volatile boolean recording;
    private volatile int recordingSession = CallWatcher.NO_SESSION;
    private volatile boolean flushOnExit;
    private final AtomicReference<SampleRequest> sampleRequest = new AtomicReference<>();
    private volatile String echoCancellerState = "off";
    private volatile String routedInput = "none";
    private volatile boolean routedInputHandsFree;
    private volatile boolean preferredInputRequested;
    private volatile CaptureStats stats = new CaptureStats();
    private volatile long busySinceMs;
    private int session;
    private double levelSquareSum;
    private int levelFrames;

    WhisperListening(Context context, VoiceService host) {
        this.context = context;
        this.host = host;
    }

    int audioSessionId() {
        return recordingSession;
    }

    String echoCancellerState() {
        return echoCancellerState;
    }

    void useModel(String name) {
        model = MODELS.contains(name) ? name : DEFAULT_MODEL;
    }

    String model() {
        return model;
    }

    void useLanguages(String normalized) {
        languages = normalized;
    }

    String languages() {
        return languages;
    }

    int transcriptionsInFlight() {
        return transcriptionsInFlight.get();
    }

    String routedInput() {
        return routedInput;
    }

    boolean routedInputHandsFree() {
        return routedInputHandsFree;
    }

    boolean preferredInputRequested() {
        return preferredInputRequested;
    }

    long lastFrameAtMs() {
        return stats.lastFrameAtMs;
    }

    long busySinceMs() {
        return busySinceMs;
    }

    long frameCount() {
        return stats.frames;
    }

    long gatedFrameCount() {
        return stats.gatedFrames;
    }

    float vadMax() {
        return stats.vadMax;
    }

    synchronized void abandonWorker() {
        AppLog.info("whisper worker is abandoned, sentences lost=" + transcriptionsInFlight.get());
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
        engine = null;
        transcriptionsInFlight.set(0);
        busySinceMs = 0;
        mainHandler.post(host::transcriptionsAbandoned);
    }

    void start() {
        AppLog.info("delegate to microphone recorder: start");
        stopRecorder(false);
        session++;
        int startedSession = session;
        recording = true;
        flushOnExit = false;
        CaptureStats mine = new CaptureStats();
        stats = mine;
        recorder = new Thread(() -> record(startedSession, mine), "pcphone-whisper-record");
        recorder.start();
    }

    void takeSample(int seconds, Consumer<SoundSample> whenDone) {
        if (!recording) {
            throw new IllegalStateException("the microphone is not recording with the Whisper engine");
        }
        if (VoiceService.captionsNow) {
            throw new IllegalStateException("captions are on: only call mode can be captured");
        }
        SampleRequest request = new SampleRequest(new SoundSample(seconds, stats.frames), whenDone);
        if (!sampleRequest.compareAndSet(null, request)) {
            throw new IllegalStateException("another capture is running");
        }
        AppLog.info("sound capture started seconds=" + seconds);
    }

    private void addToSample(short[] pcm, float score) {
        SampleRequest request = sampleRequest.get();
        if (request == null) {
            return;
        }
        request.sample.add(pcm, score);
        if (request.sample.isFull()) {
            finishSample();
        }
    }

    private void finishSample() {
        SampleRequest request = sampleRequest.getAndSet(null);
        if (request != null) {
            AppLog.info("sound capture finished complete=" + request.sample.isFull());
            request.whenDone.accept(request.sample);
        }
    }

    void stop() {
        session++;
        stopRecorder(false);
    }

    // Like stop, but the sentence still open is cut and transcribed (its text arrives through whisperPhraseDone).
    void stopKeepingSpeech() {
        session++;
        stopRecorder(true);
    }

    void unloadModel() {
        if (worker != null) {
            worker.execute(this::closeEngine);
        }
    }

    void close() {
        stop();
        if (worker != null) {
            worker.execute(this::closeEngine);
            worker.shutdown();
        }
    }

    private void stopRecorder(boolean flush) {
        Thread thread = recorder;
        if (thread == null) {
            return;
        }
        flushOnExit = flush;
        recording = false;
        try {
            AppLog.info("microphone recorder is about to stop");
            thread.join(STOP_JOIN_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        recorder = null;
    }

    private void record(int startedSession, CaptureStats mine) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioRecord audioRecord = null;
        AcousticEchoCanceler echoCanceller = null;
        boolean plainMicrophone = VoiceService.captionsNow;
        WhisperVad vad = null;
        try {
            File vadModel = BundledAsset.extractOnce(context, VAD_ASSET);
            vad = WhisperVad.load(vadModel.getAbsolutePath());
            AppLog.info("speech detector loaded");
            audioRecord = openMicrophone(plainMicrophone);
            AudioDeviceInfo preferred = host.preferredCaptureDevice();
            boolean carInput = preferred != null && VoiceService.isHandsFreeType(preferred.getType());
            recordingSession = audioRecord.getAudioSessionId();
            if (plainMicrophone) {
                echoCancellerState = "off_for_captions";
            } else if (VoiceService.callModeOnPhoneNow && !carInput) {
                echoCanceller = switchOffPlatformEchoCanceller(recordingSession, "off_call_mode_on_phone");
            } else if (carInput) {
                echoCancellerState = "off_car_cancels_echo";
            } else if (!VoiceService.echoCancellerWanted) {
                echoCancellerState = "off_by_setting";
            } else {
                echoCanceller = attachEchoCanceller(recordingSession);
            }
            audioRecord.startRecording();
            if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("microphone did not start recording");
            }
            AudioDeviceInfo routed = audioRecord.getRoutedDevice();
            routedInputHandsFree = routed != null && VoiceService.isHandsFreeType(routed.getType());
            routedInput = routed == null ? "none" : routed.getProductName() + " (type " + routed.getType() + ")";
            mainHandler.post(host::whisperCaptureStarted);
            AppLog.info("microphone recorder started source=" + audioRecord.getAudioSource() + " device_type=" + (routed == null ? "none" : routed.getType()) + " echo_canceller=" + echoCancellerState);
            readFrames(audioRecord, vad, startedSession, mine);
        } catch (IOException | RuntimeException | UnsatisfiedLinkError e) {
            String message = String.valueOf(e.getMessage());
            postIfCurrent(startedSession, () -> host.whisperRecorderFailed(message));
            AppLog.info("microphone recorder failed: " + message);
        } finally {
            finishSample();
            AppLog.info("microphone recorder stopped frames=" + mine.frames + " sentences=" + mine.phrases);
            mainHandler.post(() -> host.whisperCaptureEnded(mine.frames, mine.gatedFrames, mine.phrases, mine.vadMax));
            recordingSession = CallWatcher.NO_SESSION;
            echoCancellerState = "off";
            routedInput = "none";
            routedInputHandsFree = false;
            if (echoCanceller != null) {
                echoCanceller.release();
            }
            if (audioRecord != null) {
                audioRecord.release();
            }
            if (vad != null) {
                vad.close();
            }
        }
    }

    private AcousticEchoCanceler switchOffPlatformEchoCanceller(int audioSession, String reason) {
        echoCancellerState = reason;
        if (!AcousticEchoCanceler.isAvailable()) {
            return null;
        }
        AcousticEchoCanceler canceller = AcousticEchoCanceler.create(audioSession);
        if (canceller == null) {
            return null;
        }
        if (canceller.getEnabled()) {
            boolean switchedOff = canceller.setEnabled(false) == AcousticEchoCanceler.SUCCESS && !canceller.getEnabled();
            echoCancellerState = reason + (switchedOff ? "_platform_switched_off" : "_platform_still_on");
        }
        return canceller;
    }

    private AcousticEchoCanceler attachEchoCanceller(int audioSession) {
        if (!AcousticEchoCanceler.isAvailable()) {
            echoCancellerState = "unavailable";
            return null;
        }
        AcousticEchoCanceler canceller = AcousticEchoCanceler.create(audioSession);
        if (canceller == null) {
            echoCancellerState = "create_failed";
            return null;
        }
        int result = canceller.setEnabled(true);
        echoCancellerState = result == AcousticEchoCanceler.SUCCESS && canceller.getEnabled() ? "on" : "enable_failed";
        return canceller;
    }

    private AudioRecord openMicrophone(boolean plainMicrophone) {
        int source = plainMicrophone ? MediaRecorder.AudioSource.MIC : MediaRecorder.AudioSource.VOICE_COMMUNICATION;
        int sampleRate = SpeechSegmenter.SAMPLE_RATE;
        int channel = AudioFormat.CHANNEL_IN_MONO;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        int minimumBytes = AudioRecord.getMinBufferSize(sampleRate, channel, encoding);
        int wantedBytes = sampleRate * 2 * RECORD_BUFFER_MS / 1000;
        AudioFormat format = new AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelMask(channel)
            .build();
        AudioRecord audioRecord = new AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(format)
            .setBufferSizeInBytes(Math.max(minimumBytes, wantedBytes))
            .build();
        AudioDeviceInfo preferred = host.preferredCaptureDevice();
        preferredInputRequested = preferred != null;
        if (preferred != null) {
            audioRecord.setPreferredDevice(preferred);
        }
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release();
            throw new IllegalStateException("microphone could not be opened");
        }
        return audioRecord;
    }

    private void readFrames(AudioRecord audioRecord, WhisperVad vad, int startedSession, CaptureStats mine) {
        SpeechSegmenter segmenter = SpeechSegmenter.standard();
        short[] pcm = new short[SpeechSegmenter.FRAME_SAMPLES];
        float[] frame = new float[SpeechSegmenter.FRAME_SAMPLES];
        levelSquareSum = 0;
        levelFrames = 0;
        SoundSecond second = new SoundSecond();
        boolean heardWhileSpeaking = false;
        BargeInRule bargeIn = new BargeInRule();
        boolean wasSpeaking = false;
        int framesSinceProbe = 0;
        int probeEveryFrames = SpeechSegmenter.framesFor(PROBE_EVERY_MS);
        while (recording) {
            int filled = fill(audioRecord, pcm);
            if (filled < 0) {
                postIfCurrent(startedSession, () -> host.whisperRecorderFailed("microphone read failed with code " + filled));
                return;
            }
            if (filled < pcm.length) {
                continue;
            }
            mine.lastFrameAtMs = SystemClock.elapsedRealtime();
            mine.frames++;
            for (int index = 0; index < pcm.length; index++) {
                frame[index] = pcm[index] / 32768f;
            }
            if (VoiceService.speakingNow && (!VoiceService.bargeInNow || VoiceService.captionsNow)) {
                mine.gatedFrames++;
                addToSample(pcm, SoundSample.SKIPPED);
                second.addSkipped(frame);
                logWhenFull(second, audioRecord);
                int leadKeptMs = VoiceService.captionsNow ? 0 : SpeechSegmenter.LEAD_KEPT_WHILE_SPEAKING_MS;
                segmenter.restWhileSpeaking(frame, SpeechSegmenter.framesFor(leadKeptMs));
                continue;
            }
            reportLevel(frame, startedSession);
            float probability = vad.probability(frame);
            boolean decideOnSound = VoiceService.callModeOnPhoneNow && !VoiceService.captionsNow && !routedInputHandsFree;
            if (VoiceService.speakingNow && !wasSpeaking) {
                bargeIn.answerStarted();
            }
            wasSpeaking = VoiceService.speakingNow;
            int peak = BargeInRule.peakOf(pcm);
            if (!VoiceService.speakingNow) {
                bargeIn.quietFrame(peak);
            } else if (decideOnSound && bargeIn.speakingFrame(peak, probability)) {
                AppLog.info("barge-in by sound: peak=" + peak + " bar=" + bargeIn.threshold() + " score=" + probability);
                bargeIn.answerStarted();
                postIfCurrent(startedSession, host::bargeInBySound);
            }
            addToSample(pcm, probability);
            mine.vadMax = Math.max(mine.vadMax, probability);
            second.add(frame, probability);
            logWhenFull(second, audioRecord);
            SpeechSegmenter.Decision decision = segmenter.onFrame(frame, probability);
            if (decision == SpeechSegmenter.Decision.SPEECH_STARTED) {
                heardWhileSpeaking = VoiceService.speakingNow;
                AppLog.info("speech started");
                postIfCurrent(startedSession, host::whisperSpeechStarted);
            } else if (decision == SpeechSegmenter.Decision.PHRASE_READY) {
                hand(segmenter, startedSession, mine, heardWhileSpeaking);
                heardWhileSpeaking = segmenter.isCollecting() && VoiceService.speakingNow;
            }
            if (segmenter.isCollecting() && VoiceService.speakingNow) {
                heardWhileSpeaking = true;
            }
            boolean probing = segmenter.isCollecting() && VoiceService.speakingNow && VoiceService.bargeInNow && !VoiceService.captionsNow
                && !decideOnSound;
            framesSinceProbe = probing ? framesSinceProbe + 1 : 0;
            if (probing && framesSinceProbe >= probeEveryFrames && !probeInFlight && transcriptionsInFlight.get() == 0) {
                framesSinceProbe = 0;
                float[] latest = segmenter.recentAudio(PROBE_WINDOW_MS * SpeechSegmenter.SAMPLE_RATE / 1000);
                if (latest != null) {
                    probe(latest, startedSession);
                }
            }
        }
        if (flushOnExit && segmenter.flush() == SpeechSegmenter.Decision.PHRASE_READY) {
            SpeechSegmenter.Phrase phrase = segmenter.takePhrase();
            AppLog.info("sentence flushed on mute speech_ms=" + phrase.speechMs());
            submit(phrase, mine, heardWhileSpeaking);
        } else if (flushOnExit) {
            AppLog.info("nothing open to flush on mute");
        }
    }

    private void logWhenFull(SoundSecond second, AudioRecord audioRecord) {
        if (second.isFull()) {
            AppLog.debug(second.takeLine() + " silenced_by_android=" + silencedByAndroid(audioRecord));
        }
    }

    private static String silencedByAndroid(AudioRecord audioRecord) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "unknown";
        }
        AudioRecordingConfiguration configuration = audioRecord.getActiveRecordingConfiguration();
        return configuration == null ? "unknown" : String.valueOf(configuration.isClientSilenced());
    }

    private void reportLevel(float[] frame, int startedSession) {
        for (float sample : frame) {
            levelSquareSum += sample * sample;
        }
        levelFrames++;
        if (levelFrames < LEVEL_EVERY_FRAMES) {
            return;
        }
        double rms = Math.sqrt(levelSquareSum / (levelFrames * frame.length));
        double decibels = 20 * Math.log10(rms + 1e-9);
        float level = (float) decibels;
        postIfCurrent(startedSession, () -> host.whisperMicrophoneLevel(level));
        levelSquareSum = 0;
        levelFrames = 0;
    }

    private int fill(AudioRecord audioRecord, short[] pcm) {
        int filled = 0;
        while (filled < pcm.length && recording) {
            int read = audioRecord.read(pcm, filled, pcm.length - filled, AudioRecord.READ_BLOCKING);
            if (read < 0) {
                return read;
            }
            filled += read;
        }
        return filled;
    }

    private void hand(SpeechSegmenter segmenter, int startedSession, CaptureStats mine, boolean heardWhileSpeaking) {
        SpeechSegmenter.Phrase phrase = segmenter.takePhrase();
        boolean stillSpeaking = segmenter.isCollecting();
        submit(phrase, mine, heardWhileSpeaking);
        postIfCurrent(startedSession, () -> host.whisperSegmentEnded(stillSpeaking));
    }

    private void submit(SpeechSegmenter.Phrase phrase, CaptureStats mine, boolean heardWhileSpeaking) {
        mine.phrases++;
        double audioSeconds = phrase.audio.length / (double) SpeechSegmenter.SAMPLE_RATE;
        AppLog.info("sentence cut speech_ms=" + phrase.speechMs() + " audio_s=" + audioSeconds);
        if (!TranscriptGuard.hasEnoughSpeech(phrase.speechMs())) {
            AppLog.info("sentence dropped: too little speech");
            mainHandler.post(() -> host.whisperPhraseDone("", "", "too_little_speech", audioSeconds, 0, phrase.speechMs(), false));
            return;
        }
        transcriptionsInFlight.incrementAndGet();
        mainHandler.post(host::transcriptionDispatched);
        ExecutorService executor = workerExecutor();
        executor.execute(() -> transcribe(phrase.audio, audioSeconds, phrase.speechMs(), heardWhileSpeaking));
        AppLog.info("delegate to whisper audio_s=" + audioSeconds + " in_flight=" + transcriptionsInFlight.get());
    }

    private void probe(float[] audio, int startedSession) {
        probeInFlight = true;
        AppLog.info("delegate to whisper: barge-in check");
        ExecutorService executor = workerExecutor();
        executor.execute(() -> {
            try {
                String text = readyEngine().transcribe(audio, LanguageAllowList.forEngine(languages)).text().trim();
                AppLog.info("back from whisper: barge-in check text_chars=" + text.length());
                if (TranscriptGuard.rejectionReason(text) == null) {
                    postIfCurrent(startedSession, () -> host.whisperProbe(text));
                }
            } catch (IOException | RuntimeException | UnsatisfiedLinkError | OutOfMemoryError e) {
                String message = String.valueOf(e.getMessage());
                mainHandler.post(() -> host.whisperError("whisper barge-in check", message));
            } finally {
                probeInFlight = false;
            }
        });
    }

    private WhisperEngine readyEngine() throws IOException {
        String wanted = model;
        if (engine != null && !wanted.equals(loadedModel)) {
            closeEngine();
        }
        if (engine == null) {
            File modelFile = BundledAsset.extractOnce(context, "ggml-" + wanted + ".bin");
            AppLog.info("whisper model is loading: " + wanted);
            engine = WhisperEngine.load(modelFile.getAbsolutePath());
            loadedModel = wanted;
            AppLog.info("whisper model loaded: " + wanted);
        }
        return engine;
    }

    private synchronized ExecutorService workerExecutor() {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor();
        }
        return worker;
    }

    private void transcribe(float[] audio, double audioSeconds, int speechMs, boolean heardWhileSpeaking) {
        AppLog.info("whisper started on a sentence");
        try {
            readyEngine();
            long start = System.nanoTime();
            busySinceMs = SystemClock.elapsedRealtime();
            WhisperEngine.Transcript transcript = engine.transcribe(audio, LanguageAllowList.forEngine(languages));
            busySinceMs = 0;
            double transcribeSeconds = (System.nanoTime() - start) / 1_000_000_000.0;
            String text = transcript.text().trim();
            String language = transcript.language();
            String reason = TranscriptGuard.rejectionReason(text);
            mainHandler.post(() -> {
                AppLog.info("back from whisper transcribe_s=" + transcribeSeconds + " text_chars=" + text.length() + " rejected=" + reason);
                transcriptionsInFlight.decrementAndGet();
                host.transcriptionFinished();
                host.whisperPhraseDone(text, language, reason, audioSeconds, transcribeSeconds, speechMs, heardWhileSpeaking);
            });
        } catch (IOException | RuntimeException | UnsatisfiedLinkError | OutOfMemoryError e) {
            busySinceMs = 0;
            String message = String.valueOf(e.getMessage());
            AppLog.info("whisper failed: " + message);
            mainHandler.post(() -> {
                transcriptionsInFlight.decrementAndGet();
                host.transcriptionFinished();
                host.whisperError("whisper transcribe", message);
                host.whisperPhraseDone("", "", "engine_failed", audioSeconds, 0, speechMs, false);
            });
        }
    }

    private void closeEngine() {
        if (engine != null) {
            engine.close();
            AppLog.info("whisper model unloaded");
            engine = null;
        }
    }

    private static final class SampleRequest {

        final SoundSample sample;
        final Consumer<SoundSample> whenDone;

        SampleRequest(SoundSample sample, Consumer<SoundSample> whenDone) {
            this.sample = sample;
            this.whenDone = whenDone;
        }
    }

    private static final class CaptureStats {

        volatile long lastFrameAtMs = SystemClock.elapsedRealtime();
        volatile long frames;
        volatile long gatedFrames;
        volatile float vadMax;
        volatile int phrases;
    }

    private void postIfCurrent(int startedSession, Runnable task) {
        mainHandler.post(() -> {
            if (startedSession == session) {
                task.run();
            }
        });
    }
}
