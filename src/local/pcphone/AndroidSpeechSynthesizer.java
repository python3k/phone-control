package local.pcphone;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.util.Locale;

final class AndroidSpeechSynthesizer implements SpeechSynthesizer {

    private final TextToSpeech textToSpeech;
    private volatile boolean ready;

    AndroidSpeechSynthesizer(Context context, Listener listener) {
        textToSpeech = new TextToSpeech(context, status -> {
            ready = status == TextToSpeech.SUCCESS;
            AppLog.info("text to speech started ready=" + ready);
        });
        textToSpeech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
            }

            @Override
            public void onDone(String utteranceId) {
                listener.done(utteranceId);
            }

            @Override
            public void onError(String utteranceId) {
                listener.failed(utteranceId);
            }
        });
    }

    @Override
    public boolean ready() {
        return ready;
    }

    @Override
    public void useLanguage(Locale language) {
        textToSpeech.setLanguage(language);
    }

    @Override
    public void useAudioUsage(int usage) {
        AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();
        textToSpeech.setAudioAttributes(attributes);
    }

    @Override
    public void speak(String text, String utteranceId) {
        textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), utteranceId);
    }

    @Override
    public boolean synthesizeToFile(String text, File file, String utteranceId) {
        return textToSpeech.synthesizeToFile(text, new Bundle(), file, utteranceId) == TextToSpeech.SUCCESS;
    }

    @Override
    public void stop() {
        textToSpeech.stop();
    }

    @Override
    public void shutdown() {
        textToSpeech.shutdown();
    }
}
