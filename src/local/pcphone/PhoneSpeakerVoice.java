package local.pcphone;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class PhoneSpeakerVoice {

    static final String FILE_PREFIX = "pcphone-file-";
    static final String OUTPUT_PHONE_SPEAKER = "phone_speaker";
    static final String OUTPUT_MEDIA_FALLBACK = "media_fallback";
    static final String REASON_WHISPER_ENGINE = "engine_whisper";
    static final String REASON_ANDROID_TOO_OLD = "android_too_old";
    static final String REASON_NO_PHONE_SPEAKER = "no_phone_speaker";
    static final String REASON_SYNTHESIS_FAILED = "synthesis_failed";
    static final String REASON_PLAYER_FAILED = "player_failed";
    static final String REASON_PREFERRED_DEVICE_REFUSED = "preferred_device_refused";
    static final String REASON_SPEAKER_NOT_HONOURED = "speaker_not_honoured";

    interface Listener {
        void phoneVoiceFinished(String utteranceId);
        void phoneVoiceFailed(String utteranceId, int resumeOffset, String reason);
        void phoneVoiceRouted(String output, String reason);
    }

    private final Context context;
    private final Handler mainHandler;
    private final Listener listener;
    private TextToSpeech textToSpeech;
    private String text;
    private String utteranceId;
    private List<int[]> sentences = new ArrayList<>();
    private boolean[] ready = new boolean[0];
    private int playing = -1;
    private int generation;
    private boolean paused;
    private MediaPlayer player;
    private AudioDeviceInfo speaker;

    PhoneSpeakerVoice(Context context, Handler mainHandler, Listener listener) {
        this.context = context;
        this.mainHandler = mainHandler;
        this.listener = listener;
    }

    String start(TextToSpeech textToSpeech, String text, int from, String utteranceId) {
        stop();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return REASON_ANDROID_TOO_OLD;
        }
        speaker = findPhoneSpeaker();
        if (speaker == null) {
            return REASON_NO_PHONE_SPEAKER;
        }
        this.textToSpeech = textToSpeech;
        this.text = text;
        this.utteranceId = utteranceId;
        sentences = SpeechSentences.split(text, from);
        ready = new boolean[sentences.size()];
        playing = 0;
        paused = false;
        if (sentences.isEmpty()) {
            int emptyGeneration = generation;
            mainHandler.post(() -> finishIfCurrent(emptyGeneration));
            return null;
        }
        if (!synthesize(0)) {
            stop();
            return REASON_SYNTHESIS_FAILED;
        }
        synthesize(1);
        return null;
    }

    boolean active() {
        return utteranceId != null;
    }

    void fileDone(String fileUtteranceId, boolean ok) {
        int[] parsed = parse(fileUtteranceId);
        if (parsed == null || parsed[0] != generation || !active()) {
            return;
        }
        int index = parsed[1];
        AppLog.info("back from text to speech: sentence " + index + " ok=" + ok);
        if (!ok) {
            fail(index, REASON_SYNTHESIS_FAILED);
            return;
        }
        ready[index] = true;
        if (index == playing && player == null && !paused) {
            play(index);
        }
    }

    void pause() {
        paused = true;
        if (player != null && player.isPlaying()) {
            player.pause();
        }
    }

    void resume() {
        paused = false;
        if (player != null) {
            player.start();
            return;
        }
        if (playing >= 0 && playing < ready.length && ready[playing]) {
            play(playing);
        }
    }

    void stop() {
        generation++;
        utteranceId = null;
        paused = false;
        playing = -1;
        releasePlayer();
        deleteFiles();
    }

    private boolean synthesize(int index) {
        if (index >= sentences.size()) {
            return true;
        }
        int[] range = sentences.get(index);
        String sentence = text.substring(range[0], range[1]);
        int result = textToSpeech.synthesizeToFile(sentence, new Bundle(), fileFor(index), FILE_PREFIX + generation + "-" + index);
        AppLog.info("delegate to text to speech: sentence " + index + " accepted=" + (result == TextToSpeech.SUCCESS));
        return result == TextToSpeech.SUCCESS;
    }

    private void play(int index) {
        int playGeneration = generation;
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
            player.setDataSource(fileFor(index).getAbsolutePath());
            boolean accepted = player.setPreferredDevice(speaker);
            if (!accepted) {
                fail(index, REASON_PREFERRED_DEVICE_REFUSED);
                return;
            }
            player.setOnCompletionListener(done -> mainHandler.post(() -> sentenceDone(playGeneration, index)));
            player.setOnErrorListener((failed, what, extra) -> {
                mainHandler.post(() -> {
                    if (playGeneration == generation) {
                        fail(index, REASON_PLAYER_FAILED);
                    }
                });
                return true;
            });
            player.prepare();
            player.start();
            synthesize(index + 1);
            AppLog.info("phone speaker started sentence " + index);
        } catch (IOException | RuntimeException e) {
            fail(index, REASON_PLAYER_FAILED);
        }
    }

    private void sentenceDone(int playGeneration, int index) {
        if (playGeneration != generation) {
            return;
        }
        reportRoute();
        AppLog.info("phone speaker finished sentence " + index);
        releasePlayer();
        fileFor(index).delete();
        playing = index + 1;
        if (playing >= sentences.size()) {
            finishIfCurrent(playGeneration);
            return;
        }
        if (ready[playing] && !paused) {
            play(playing);
        }
    }

    private void reportRoute() {
        AudioDeviceInfo routed = player.getRoutedDevice();
        if (routed == null || routed.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            listener.phoneVoiceRouted(OUTPUT_PHONE_SPEAKER, REASON_WHISPER_ENGINE);
            return;
        }
        listener.phoneVoiceRouted(OUTPUT_MEDIA_FALLBACK, REASON_SPEAKER_NOT_HONOURED);
    }

    private void finishIfCurrent(int finishedGeneration) {
        if (finishedGeneration != generation || !active()) {
            return;
        }
        String finished = utteranceId;
        stop();
        listener.phoneVoiceFinished(finished);
    }

    private void fail(int index, String reason) {
        AppLog.info("phone speaker failed sentence " + index + ": " + reason);
        String failed = utteranceId;
        int resumeOffset = index < sentences.size() ? sentences.get(index)[0] : text.length();
        stop();
        listener.phoneVoiceFailed(failed, resumeOffset, reason);
    }

    private void releasePlayer() {
        if (player == null) {
            return;
        }
        player.release();
        player = null;
    }

    private void deleteFiles() {
        File[] files = context.getCacheDir().listFiles((folder, name) -> name.startsWith("voice-"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            file.delete();
        }
    }

    private File fileFor(int index) {
        return new File(context.getCacheDir(), "voice-" + generation + "-" + index + ".wav");
    }

    private AudioDeviceInfo findPhoneSpeaker() {
        AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                return device;
            }
        }
        return null;
    }

    private static int[] parse(String fileUtteranceId) {
        if (fileUtteranceId == null || !fileUtteranceId.startsWith(FILE_PREFIX)) {
            return null;
        }
        String[] parts = fileUtteranceId.substring(FILE_PREFIX.length()).split("-");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1])};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
