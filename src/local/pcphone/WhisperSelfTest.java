package local.pcphone;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class WhisperSelfTest {

    private static final String MODEL_ASSET = "ggml-base.bin";
    private static final String SAMPLE_ASSET = "jfk.wav";

    private final Context context;
    private final Consumer<JSONObject> reply;
    private final AtomicBoolean running = new AtomicBoolean(false);

    WhisperSelfTest(Context context, Consumer<JSONObject> reply) {
        this.context = context;
        this.reply = reply;
    }

    static boolean isSelfTestCommand(String line) {
        return line.trim().equals("whisper-selftest");
    }

    private volatile String languages = LanguageAllowList.AUTO;

    void start(String normalizedLanguages) {
        languages = normalizedLanguages;
        if (!running.compareAndSet(false, true)) {
            reply.accept(errorEvent("whisper-selftest", "a self test is already running"));
            return;
        }
        AppLog.info("whisper self test started");
        Thread worker = new Thread(this::runAndReport, "whisper-selftest");
        worker.start();
    }

    private void runAndReport() {
        String stage = "model";
        try {
            long loadStart = System.nanoTime();
            File model = BundledAsset.extractOnce(context, MODEL_ASSET);
            try (WhisperEngine engine = WhisperEngine.load(model.getAbsolutePath())) {
                double loadSeconds = secondsSince(loadStart);
                stage = "sample";
                float[] pcm = readSample();
                stage = "transcribe";
                long transcribeStart = System.nanoTime();
                WhisperEngine.Transcript transcript = engine.transcribe(pcm, LanguageAllowList.forEngine(languages));
                String text = transcript.text();
                double transcribeSeconds = secondsSince(transcribeStart);
                double audioSeconds = pcm.length / (double) WavDecoder.SAMPLE_RATE;
                reply.accept(resultEvent(text.trim(), audioSeconds, loadSeconds, transcribeSeconds));
            }
        } catch (IOException | RuntimeException | UnsatisfiedLinkError | OutOfMemoryError e) {
            reply.accept(errorEvent("whisper-selftest " + stage, String.valueOf(e.getMessage())));
        } finally {
            running.set(false);
            AppLog.info("whisper self test ended");
        }
    }

    private float[] readSample() throws IOException {
        try (InputStream input = context.getAssets().open(SAMPLE_ASSET)) {
            return WavDecoder.decode(input);
        }
    }

    private static double secondsSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000_000.0;
    }

    private static JSONObject resultEvent(String text, double audioSeconds, double loadSeconds, double transcribeSeconds) {
        JSONObject json = new JSONObject();
        try {
            json.put("event", "whisper_selftest");
            json.put("text", text);
            json.put("audio_s", audioSeconds);
            json.put("load_s", loadSeconds);
            json.put("transcribe_s", transcribeSeconds);
            json.put("threads", WhisperEngine.THREAD_COUNT);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return json;
    }

    private static JSONObject errorEvent(String where, String message) {
        JSONObject json = new JSONObject();
        try {
            json.put("event", "error");
            json.put("where", where);
            json.put("message", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return json;
    }
}
