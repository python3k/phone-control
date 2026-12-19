package local.pcphone;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class CallWatcher {

    static final int NO_SESSION = -1;

    private final Context context;
    private final AudioManager audioManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BooleanSupplier modeSetByApp;
    private final IntSupplier ownRecordingSession;
    private final Runnable onChange;
    private final AudioManager.OnModeChangedListener modeListener = mode -> evaluate();
    private final AudioManager.AudioRecordingCallback recordingCallback = new AudioManager.AudioRecordingCallback() {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configurations) {
            evaluate();
        }
    };
    private boolean watching;
    private boolean active;
    private int mode = AudioManager.MODE_NORMAL;
    private boolean otherCallRecording;
    private int silencedRecordings;

    CallWatcher(Context context, BooleanSupplier modeSetByApp, IntSupplier ownRecordingSession, Runnable onChange) {
        this.context = context;
        this.audioManager = context.getSystemService(AudioManager.class);
        this.modeSetByApp = modeSetByApp;
        this.ownRecordingSession = ownRecordingSession;
        this.onChange = onChange;
    }

    void start() {
        if (watching) {
            return;
        }
        watching = true;
        audioManager.addOnModeChangedListener(context.getMainExecutor(), modeListener);
        audioManager.registerAudioRecordingCallback(recordingCallback, handler);
        evaluate();
    }

    void stop() {
        if (!watching) {
            return;
        }
        watching = false;
        audioManager.removeOnModeChangedListener(modeListener);
        audioManager.unregisterAudioRecordingCallback(recordingCallback);
        active = false;
        mode = AudioManager.MODE_NORMAL;
        otherCallRecording = false;
        silencedRecordings = 0;
    }

    boolean callActive() {
        return active;
    }

    int mode() {
        return mode;
    }

    boolean modeSetByApp() {
        return modeSetByApp.getAsBoolean();
    }

    boolean otherCallRecording() {
        return otherCallRecording;
    }

    int silencedRecordings() {
        return silencedRecordings;
    }

    void evaluate() {
        if (!watching) {
            return;
        }
        int nowMode = audioManager.getMode();
        int ownSession = ownRecordingSession.getAsInt();
        boolean nowOther = false;
        int nowSilenced = 0;
        for (AudioRecordingConfiguration configuration : audioManager.getActiveRecordingConfigurations()) {
            if (configuration.isClientSilenced()) {
                nowSilenced++;
            }
            boolean ownRecording = ownSession != NO_SESSION && configuration.getClientAudioSessionId() == ownSession;
            if (!ownRecording && CallRule.isCallSource(configuration.getClientAudioSource())) {
                nowOther = true;
            }
        }
        boolean nowActive = CallRule.callActive(nowMode, modeSetByApp.getAsBoolean(), nowOther);
        boolean changed = nowMode != mode || nowOther != otherCallRecording || nowSilenced != silencedRecordings || nowActive != active;
        mode = nowMode;
        otherCallRecording = nowOther;
        silencedRecordings = nowSilenced;
        active = nowActive;
        if (changed) {
            onChange.run();
        }
    }
}
