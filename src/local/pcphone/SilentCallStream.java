package local.pcphone;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

final class SilentCallStream {

    private static final int SAMPLE_RATE = 16000;
    private static final int LOOP_FRAMES = SAMPLE_RATE;

    private AudioTrack track;

    boolean playing() {
        return track != null;
    }

    void play(boolean wanted) {
        if (wanted == playing()) {
            return;
        }
        if (wanted) {
            start();
        } else {
            stop();
        }
    }

    private void start() {
        AudioTrack silent = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setAudioFormat(new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(LOOP_FRAMES * 2)
            .build();
        silent.write(new short[LOOP_FRAMES], 0, LOOP_FRAMES);
        silent.setLoopPoints(0, LOOP_FRAMES, -1);
        silent.play();
        track = silent;
    }

    private void stop() {
        track.stop();
        track.release();
        track = null;
    }
}
