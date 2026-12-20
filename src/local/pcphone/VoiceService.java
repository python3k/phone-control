package local.pcphone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class VoiceService extends Service {

    private static final String[] LOGGED_STATES = {
        "muted_by_user", "paused", "listening", "speaking", "speech_paused", "transcribing", "captions_on", "translation_on",
        "audio_route", "car_route", "car_route_blocked_by", "voice_output", "voice_output_reason", "microphone_silent", "phone_microphone_muted",
        "claude_connected", "connected_only", "barge_in", "call_guard", "call_active", "engine", "whisper_model", "whisper_languages", "wait_s",
        "camera_mode", "camera_interval_on", "camera_interval_s"
    };
    private static final int PORT = 47321;
    private static final String CHANNEL_ID = "pcphone";
    private static final int NOTIFICATION_ID = 1;
    private static final long RESTART_DELAY_MS = 250;
    private static final long BUSY_RESTART_DELAY_MS = 1000;
    static final long DEFAULT_WAIT_MS = 1000;
    private static final long MIN_WAIT_MS = 500;
    private static final long MAX_WAIT_MS = 15000;
    private static final long QUEUED_SPEECH_LIMIT_MS = 20000;
    // Provisional: guessed words that count as an interruption when they are the only new word heard while the AI speaks.
    private static final long CLAUDE_LEASE_MS = 60000;
    private static final long WATCHDOG_MS = 5000;
    private static final long ROUTE_CHECK_MS = 3000;
    private static final long SILENT_MICROPHONE_MS = 45000;
    private static final float RMS_MOVE_DB = 0.05f;
    private static final float DIGITAL_SILENCE_DB = -100f;
    private static final long DEAD_CAR_INPUT_MS = 6000;
    private static final long CAR_CHECK_MS = 60000;
    private static final int UNREAD_LIMIT = 20;
    private static final long UNREAD_MAX_AGE_MS = 600000;
    static final String SETTINGS = "settings";
    static final String WAIT_KEY = "wait_ms";
    private static final String CAMERA_INTERVAL_KEY = "camera_interval_s";
    static final String AUDIO_ROUTE_AUTO_KEY = "audio_route_auto";
    static final String CONNECTED_ONLY_KEY = "connected_only";
    static final String BARGE_IN_KEY = "barge_in";
    static final String CALL_GUARD_KEY = "call_guard";
    static final String ENGINE_KEY = "engine";
    static final String MODEL_KEY = "whisper_model";
    static final String LANGUAGES_KEY = "whisper_languages";
    static final String ECHO_CANCELLER_KEY = "echo_canceller";
    static final boolean ECHO_CANCELLER_DEFAULT = true;
    static final String ENGINE_SYSTEM = "system";
    static final String ENGINE_WHISPER = "whisper";
    private static final long REJECTED_CONNECTION_DELAY_MS = 1000;
    static final String ACTION_TOGGLE_MICROPHONE = "local.pcphone.TOGGLE_MICROPHONE";
    private static final long PROCESS_KILL_DELAY_MS = 500;
    static final String ACTION_STOP = "local.pcphone.STOP";
    static final String ACTION_TOGGLE_MUTE = "local.pcphone.TOGGLE_MUTE";
    static final String ACTION_TOGGLE_CONNECTED_ONLY = "local.pcphone.TOGGLE_CONNECTED_ONLY";
    static final String ACTION_SNAPSHOT = "local.pcphone.SNAPSHOT";
    static final String ACTION_SKIP_SPEECH = "local.pcphone.SKIP_SPEECH";
    static final String ACTION_TOGGLE_CAPTIONS = "local.pcphone.TOGGLE_CAPTIONS";
    static final String ACTION_TOGGLE_TRANSLATION = "local.pcphone.TOGGLE_TRANSLATION";
    static final String ACTION_DIAGNOSE_TAP = "local.pcphone.DIAGNOSE_TAP";
    static final String ACTION_CONFIG = "local.pcphone.CONFIG";
    static final String EXTRA_CONFIG_LINE = "line";
    private static final String TARGET_LANGUAGE = "en";
    static final String ACTION_CAPTION_TEXT = "local.pcphone.CAPTION_TEXT";
    static final String EXTRA_TEXT = "text";
    static volatile boolean panelWanted;
    static volatile boolean speakingNow;
    static volatile boolean callModeOnPhoneNow;
    static volatile boolean speechPausedNow;
    static volatile boolean mutedNow = true;
    static volatile int ackSerial;
    static volatile boolean claudeConnectedNow;
    static volatile boolean connectedOnlyNow = true;
    static volatile boolean bargeInNow;
    static volatile boolean running;
    static volatile boolean echoCancellerWanted = ECHO_CANCELLER_DEFAULT;
    static volatile boolean whisperEngineNow;
    static volatile boolean captionsNow;
    static volatile boolean translationNow;
    static volatile boolean diagnoseFixArmedNow;
    static volatile boolean transcribingNow;
    static final String ACTION_TOGGLE_SPEECH_PAUSE = "local.pcphone.TOGGLE_SPEECH_PAUSE";
    static final String ACTION_MODE_CHANGED = "local.pcphone.MODE_CHANGED";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean cameraReceiverRegistered;
    private final CameraFrames cameraFrames = new CameraFrames(this, this::broadcastRaw, this::reportCameraError);
    private final BroadcastReceiver cameraModeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            cameraFrames.cameraChanged();
        }
    };
    private final List<PrintWriter> clients = new CopyOnWriteArrayList<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final WhisperSelfTest whisperSelfTest = new WhisperSelfTest(this, this::broadcastRaw);
    private final WhisperListening whisperListening = new WhisperListening(this, this);
    private final Runnable beginListeningTask = this::beginListening;
    private final Runnable sendPendingPhraseTask = this::sendPendingPhrase;
    private final Runnable publishPanelStateTask = this::publishPanelState;
    private final Runnable speakQueuedNowTask = this::speakQueuedNow;
    private final SelfWordFilter selfWords = new SelfWordFilter();
    private final StringBuilder pendingPhrase = new StringBuilder();

    private SpeechRecognizer recognizer;
    private TextToSpeech textToSpeech;
    private PhoneSpeakerVoice phoneSpeakerVoice;
    private String voiceOutput = "none";
    private String voiceOutputReason = "none";
    private boolean textToSpeechReady;
    private boolean listening;
    private boolean speaking;
    private boolean speechPaused;
    private String speechText = "";
    private int speechOffset;
    private int lastWordOffset;
    private long utteranceCounter;
    private String currentUtteranceId;
    private boolean userMuted = true;
    private boolean captionsOn;
    private boolean translationOn;
    private int translateSerial;
    private boolean paused;
    private boolean userSpeaking;
    private final TranscriptionLight transcriptionLight = new TranscriptionLight();
    private boolean systemRecognizerAwaitingResult;
    private boolean sessionOverlappedSpeech;
    private int subscriberCount;
    private long lastSubscriberAtMs;
    private final List<UnreadPhrase> unreadPhrases = new ArrayList<>();
    private final DiagnoseTaps diagnoseTaps = new DiagnoseTaps();
    private final SilentCallStream silentCallStream = new SilentCallStream();
    private final StateChanges stateChanges = new StateChanges();
    private long nextPhraseId = 1;
    private final Runnable refreshClaudeTask = this::enforceClaudeConnection;
    private final Runnable watchdogTask = this::watchWhisper;
    private int stalls;
    private boolean connectedOnly = true;
    private boolean callGuard = true;
    private boolean callActiveApplied;
    private volatile boolean ownCommunicationMode;
    private CallWatcher callWatcher;
    private String engine = ENGINE_WHISPER;
    private String queuedSpeech;
    private long waitMs = DEFAULT_WAIT_MS;
    private AudioManager audioManager;
    private boolean audioRouteAuto = true;
    private volatile boolean communicationRouteTaken;
    private volatile boolean routeIsCar;
    private int captureRouteRetries;
    private long lastCaptureRestartAtMs;
    private boolean echoExperiment;
    private int echoPartials;
    private boolean microphoneSilent;
    private float lastRmsDb;
    private long digitalSilenceSinceMs;
    private long speechEndedAtMs;
    private CarLinkCheck carLinkCheck;
    private long lastCarCheckAtMs;
    private long lastRmsMoveAtMs;
    private final Runnable routeAndMicrophoneCheckTask = this::checkRouteAndMicrophone;
    private final AudioDeviceCallback audioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            AppLog.info("audio devices added types=" + typesOf(addedDevices));
            refreshAudioRoute();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            AppLog.info("audio devices removed types=" + typesOf(removedDevices));
            refreshAudioRoute();
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        AppLog.info("voice service received action=" + (action == null ? "start" : action));
        if (ACTION_STOP.equals(action)) {
            AppLog.info("voice service is about to stop: Exit button");
            stopSelf();
            return START_NOT_STICKY;
        }
        startInForeground();
        running = true;
        if (recognizer == null) {
            SharedPreferences settings = getSharedPreferences(SETTINGS, MODE_PRIVATE);
            waitMs = settings.getLong(WAIT_KEY, DEFAULT_WAIT_MS);
            cameraFrames.setIntervalSeconds(settings.getInt(CAMERA_INTERVAL_KEY, CameraFrames.DEFAULT_INTERVAL_S));
            cameraFrames.continueNumbering();
            registerReceiver(cameraModeReceiver, new IntentFilter(ACTION_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
            cameraReceiverRegistered = true;
            audioRouteAuto = settings.getBoolean(AUDIO_ROUTE_AUTO_KEY, true);
            connectedOnly = settings.getBoolean(CONNECTED_ONLY_KEY, true);
            bargeInNow = settings.getBoolean(BARGE_IN_KEY, false);
            engine = settings.getString(ENGINE_KEY, ENGINE_WHISPER);
            whisperListening.useModel(settings.getString(MODEL_KEY, WhisperListening.DEFAULT_MODEL));
            String savedLanguages = LanguageAllowList.normalize(settings.getString(LANGUAGES_KEY, LanguageAllowList.AUTO));
            whisperListening.useLanguages(savedLanguages == null ? LanguageAllowList.AUTO : savedLanguages);
            callGuard = settings.getBoolean(CALL_GUARD_KEY, true);
            echoCancellerWanted = settings.getBoolean(ECHO_CANCELLER_KEY, ECHO_CANCELLER_DEFAULT);
            audioManager = getSystemService(AudioManager.class);
            carLinkCheck = new CarLinkCheck(this);
            callWatcher = new CallWatcher(this, () -> ownCommunicationMode, whisperListening::audioSessionId, this::callStateChanged);
            if (callGuard) {
                callWatcher.start();
            }
            createRecognizer();
            createTextToSpeech();
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler);
            refreshAudioRoute();
            mainHandler.postDelayed(routeAndMicrophoneCheckTask, ROUTE_CHECK_MS);
            startServer();
            requestListening();
            publishPanelVisibility(true);
        }
        if (ACTION_CONFIG.equals(action) && intent.hasExtra(EXTRA_CONFIG_LINE)) {
            handleCommand(intent.getStringExtra(EXTRA_CONFIG_LINE));
        }
        handleAction(action);
        return START_STICKY;
    }

    private void handleAction(String action) {
        if (ACTION_TOGGLE_MICROPHONE.equals(action)) {
            toggleMicrophoneAndRoute();
        } else if (ACTION_TOGGLE_MUTE.equals(action)) {
            toggleMute();
        } else if (ACTION_TOGGLE_CONNECTED_ONLY.equals(action)) {
            setConnectedOnly(connectedOnly ? "off" : "on");
        } else if (ACTION_SNAPSHOT.equals(action)) {
            cameraFrames.takeSnapshot();
        } else if (ACTION_SKIP_SPEECH.equals(action)) {
            skipSpeech();
        } else if (ACTION_TOGGLE_SPEECH_PAUSE.equals(action)) {
            toggleSpeechPause();
        } else if (ACTION_TOGGLE_CAPTIONS.equals(action)) {
            toggleCaptions();
        } else if (ACTION_TOGGLE_TRANSLATION.equals(action)) {
            toggleTranslation();
        } else if (ACTION_DIAGNOSE_TAP.equals(action)) {
            requestDiagnose();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        AppLog.info("voice service is stopping");
        running = false;
        captionsNow = false;
        translationNow = false;
        if (audioManager != null) {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            mainHandler.removeCallbacks(routeAndMicrophoneCheckTask);
            giveBackAudioRoute();
        }
        if (carLinkCheck != null) {
            carLinkCheck.close();
        }
        if (callWatcher != null) {
            callWatcher.stop();
        }
        whisperListening.close();
        if (cameraReceiverRegistered) {
            unregisterReceiver(cameraModeReceiver);
        }
        if (recognizer != null) {
            recognizer.destroy();
        }
        if (phoneSpeakerVoice != null) {
            phoneSpeakerVoice.stop();
        }
        if (textToSpeech != null) {
            textToSpeech.shutdown();
        }
        writer.shutdownNow();
        AppLog.info("voice service stopped, the process ends in " + PROCESS_KILL_DELAY_MS + " ms");
        publishPanelVisibility(false);
        super.onDestroy();
        KeyService.disableCurrent();
        new Handler(Looper.getMainLooper()).postDelayed(() -> Process.killProcess(Process.myPid()), PROCESS_KILL_DELAY_MS);
    }

    private void startInForeground() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "PC Phone", NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(channel);
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
    }

    private void updateNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.notify(NOTIFICATION_ID, buildNotification());
    }

    private Notification buildNotification() {
        boolean microphoneOff = paused || userMuted;
        String text = microphoneOff ? "Microphone off" : "Listening on 127.0.0.1:" + PORT;
        String microphoneLabel = microphoneOff ? "Mic on" : "Mic off";
        Notification.Action microphone = new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now), microphoneLabel, serviceIntent(ACTION_TOGGLE_MICROPHONE)).build();
        Notification.Action exit = new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Exit", serviceIntent(ACTION_STOP)).build();
        return new Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("PC Phone")
            .setContentText(text)
            .setSmallIcon(StatusIcon.resource(this))
            .addAction(microphone)
            .addAction(exit)
            .build();
    }

    private PendingIntent serviceIntent(String action) {
        Intent intent = new Intent(this, VoiceService.class).setAction(action);
        return PendingIntent.getService(this, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void setPaused(boolean value) {
        paused = value;
        lastRmsMoveAtMs = 0;
        microphoneSilent = false;
        if (paused) {
            sendPendingPhrase();
            stopListeningNow();
        } else {
            requestListening();
        }
        refreshAudioRoute();
        updateNotification();
        broadcast(event("state"));
    }

    private void createRecognizer() {
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new PhraseListener());
    }

    private void createTextToSpeech() {
        textToSpeech = new TextToSpeech(this, status -> {
            textToSpeechReady = status == TextToSpeech.SUCCESS;
            AppLog.info("text to speech started ready=" + textToSpeechReady);
        });
        textToSpeech.setOnUtteranceProgressListener(new SpeechEndListener());
        phoneSpeakerVoice = new PhoneSpeakerVoice(this, mainHandler, new PhoneVoiceEvents());
    }

    private boolean wantsToListen() {
        return ListeningRule.wantsToListen(userMuted, paused, connectedOnly, claudeAttached(), callActive(), paneOn());
    }

    private boolean callActive() {
        return callGuard && callWatcher != null && callWatcher.callActive();
    }

    private void callStateChanged() {
        broadcast(event("call_guard")
            .put("active", callActive())
            .put("mode", callWatcher.mode())
            .put("mode_set_by_app", callWatcher.modeSetByApp())
            .put("other_call_recording", callWatcher.otherCallRecording())
            .put("silenced_recordings", callWatcher.silencedRecordings())
            .put("route_is_car", routeIsCar));
        applyCallState();
    }

    private void applyCallState() {
        boolean active = callActive();
        if (active == callActiveApplied) {
            return;
        }
        callActiveApplied = active;
        if (active) {
            sendPendingPhrase();
            stopListeningNow();
        } else {
            requestListening();
            refreshAudioRoute();
        }
        broadcast(event("state"));
    }

    private void setCallGuard(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "call-guard must be on or off"));
            return;
        }
        callGuard = value.equals("on");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(CALL_GUARD_KEY, callGuard).apply();
        if (callGuard) {
            callWatcher.start();
        } else {
            callWatcher.stop();
        }
        applyCallState();
        broadcast(event("state"));
    }

    private void requestListening() {
        mainHandler.removeCallbacks(beginListeningTask);
        mainHandler.postDelayed(beginListeningTask, RESTART_DELAY_MS);
    }

    private void beginListening() {
        if (listening || !wantsToListen()) {
            return;
        }
        if (engineIsWhisper()) {
            beginWhisperListening();
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, waitMs);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, waitMs);
        listening = true;
        sessionOverlappedSpeech = speaking;
        recognizer.startListening(intent);
        AppLog.info("delegate to system recognizer: listen");
        broadcast(event("state"));
    }

    private void stopListeningNow() {
        listening = false;
        userSpeaking = false;
        if (engineIsWhisper()) {
            whisperListening.stop();
        } else {
            recognizer.cancel();
        }
    }

    private boolean engineIsWhisper() {
        return ENGINE_WHISPER.equals(engine);
    }

    private String carRouteBlockedBy() {
        return EngineRouteRule.carBlockedBy(audioRouteAuto);
    }

    private void beginWhisperListening() {
        listening = true;
        sessionOverlappedSpeech = false;
        whisperListening.start();
        mainHandler.removeCallbacks(watchdogTask);
        mainHandler.postDelayed(watchdogTask, WATCHDOG_MS);
        broadcast(event("state"));
    }

    private void watchWhisper() {
        mainHandler.removeCallbacks(watchdogTask);
        if (!engineIsWhisper()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (StallDetector.captureStalled(listening, now, whisperListening.lastFrameAtMs())) {
            stalls++;
            broadcast(event("stall")
                .put("what", "capture")
                .put("silent_ms", now - whisperListening.lastFrameAtMs())
                .put("frames", whisperListening.frameCount())
                .put("gated_frames", whisperListening.gatedFrameCount())
                .put("stalls", stalls));
            whisperListening.start();
        }
        if (StallDetector.transcribeStuck(now, whisperListening.busySinceMs())) {
            stalls++;
            broadcast(event("stall")
                .put("what", "transcribe")
                .put("busy_ms", now - whisperListening.busySinceMs())
                .put("stalls", stalls));
            whisperListening.abandonWorker();
        }
        if (listening || whisperListening.transcriptionsInFlight() > 0) {
            mainHandler.postDelayed(watchdogTask, WATCHDOG_MS);
        }
    }

    void whisperCaptureStarted() {
        broadcast(event("capture")
            .put("state", "started")
            .put("input", whisperListening.routedInput())
            .put("input_hands_free", whisperListening.routedInputHandsFree())
            .put("preferred_input", whisperListening.preferredInputRequested()));
    }

    void whisperCaptureEnded(long frames, long gatedFrames, int phrases, float vadMax) {
        String outcome = frames == 0 ? "no_audio" : phrases == 0 ? "no_speech" : "phrases";
        broadcast(event("capture")
            .put("state", "stopped")
            .put("outcome", outcome)
            .put("frames", frames)
            .put("gated_frames", gatedFrames)
            .put("phrases", phrases)
            .put("vad_max", vadMax));
    }

    private void setWhisperModel(String value) {
        if (!WhisperListening.MODELS.contains(value)) {
            broadcast(event("error").put("where", "config").put("message", "model must be base or tiny"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putString(MODEL_KEY, value).apply();
        whisperListening.useModel(value);
        publishPanelState();
        broadcast(event("state"));
    }

    private void setWhisperLanguages(String value) {
        String normalized = LanguageAllowList.normalize(value);
        if (normalized == null) {
            broadcast(event("error").put("where", "config").put("message", "languages must be auto or two- or three-letter codes such as en,nl,fr"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putString(LANGUAGES_KEY, normalized).apply();
        whisperListening.useLanguages(normalized);
        broadcast(event("state"));
    }

    private void setEngine(String value) {
        if (!value.equals(ENGINE_SYSTEM) && !value.equals(ENGINE_WHISPER)) {
            broadcast(event("error").put("where", "config").put("message", "engine must be system or whisper"));
            return;
        }
        if (value.equals(engine)) {
            return;
        }
        sendPendingPhrase();
        stopListeningNow();
        engine = value;
        refreshAudioRoute();
        if (!engineIsWhisper() && paneOn()) {
            captionsOn = false;
            translationOn = false;
            broadcast(event("captions").put("on", false));
            broadcast(event("translation").put("on", false).put("target", TARGET_LANGUAGE));
            enforceClaudeConnection();
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putString(ENGINE_KEY, engine).apply();
        publishPanelState();
        if (!engineIsWhisper()) {
            whisperListening.unloadModel();
        }
        requestListening();
        publishPanelState();
    }

    void whisperSpeechStarted() {
        mainHandler.removeCallbacks(sendPendingPhraseTask);
        userSpeaking = true;
        publishPanelState();
    }

    // Barge-in for Whisper is decided on text: while the AI speaks, WhisperListening transcribes the last seconds
    // now and then, and only words that are not the AI's own (SelfWordFilter) stop the voice.
    void whisperProbe(String text) {
        if (!speaking || !bargeInNow) {
            return;
        }
        boolean user = selfWords.isUser(wordsOf(text));
        broadcast(event("heard_while_speaking").put("text", text).put("final", false).put("user", user));
        if (user) {
            interruptSpeech("voice");
            userSpeaking = true;
            publishPanelState();
        }
    }

    // Barge-in on sound, as on the laptop: in call mode on the phone the echo is removed before the microphone
    // reaches the app, so loud speech while the AI speaks is the user.
    void bargeInBySound() {
        if (!speaking || !bargeInNow) {
            return;
        }
        broadcast(event("heard_while_speaking").put("final", false).put("user", true).put("by", "sound"));
        interruptSpeech("voice");
        userSpeaking = true;
        publishPanelState();
    }

    void transcriptionDispatched() {
        transcriptionLight.dispatched();
        publishPanelState();
    }

    void transcriptionFinished() {
        transcriptionLight.finished();
        publishPanelState();
    }

    void transcriptionsAbandoned() {
        transcriptionLight.reset();
        systemRecognizerAwaitingResult = false;
        publishPanelState();
    }

    private void systemRecognizerFinished() {
        if (systemRecognizerAwaitingResult) {
            systemRecognizerAwaitingResult = false;
            transcriptionFinished();
        }
    }

    void whisperSegmentEnded(boolean stillSpeaking) {
        userSpeaking = stillSpeaking;
        if (!stillSpeaking) {
            schedulePendingPhrase();
        }
        publishPanelState();
    }

    void whisperPhraseDone(String text, String language, String rejectedBecause, double audioSeconds, double transcribeSeconds, int speechMs, boolean heardWhileSpeaking) {
        if (rejectedBecause == null && heardWhileSpeaking) {
            List<String> heardWords = wordsOf(text);
            List<String> userWords = selfWords.userWords(heardWords);
            broadcast(event("heard_while_speaking").put("text", text).put("final", true).put("user", !userWords.isEmpty()));
            if (userWords.isEmpty()) {
                broadcast(event("echo_ignored").put("text", text));
                rejectedBecause = "own_echo";
            } else if (userWords.size() < heardWords.size()) {
                text = String.join(" ", userWords);
            }
        }
        broadcast(event("whisper_phrase")
            .put("audio_s", audioSeconds)
            .put("speech_ms", speechMs)
            .put("language", language)
            .put("transcribe_s", transcribeSeconds)
            .put("accepted", rejectedBecause == null)
            .put("rejected_because", rejectedBecause == null ? "" : rejectedBecause)
            .put("rejected_text", rejectedBecause == null ? "" : text));
        boolean wanted = !paused && (!connectedOnly || claudeAttached());
        if (captionsOn && rejectedBecause == null) {
            showCaption(text);
        } else if (translationOn && rejectedBecause == null) {
            translateOrShow(text, language);
        } else if (wanted && rejectedBecause == null) {
            appendPendingPhrase(text);
        }
        if (!userSpeaking) {
            schedulePendingPhrase();
        }
        trySpeakQueued();
        publishPanelState();
    }

    void whisperRecorderFailed(String message) {
        listening = false;
        userSpeaking = false;
        broadcast(event("error").put("where", "whisper record").put("message", message));
        mainHandler.removeCallbacks(beginListeningTask);
        mainHandler.postDelayed(beginListeningTask, BUSY_RESTART_DELAY_MS);
    }

    void whisperError(String where, String message) {
        broadcast(event("error").put("where", where).put("message", message));
    }

    void whisperMicrophoneLevel(float levelDb) {
        noteMicrophoneLevel(levelDb);
    }

    private void startServer() {
        Thread acceptThread = new Thread(this::acceptClients, "pcphone-accept");
        acceptThread.start();
    }

    private void acceptClients() {
        try (ServerSocket server = new ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))) {
            AppLog.info("command server started port=" + PORT);
            while (!server.isClosed()) {
                Socket socket = server.accept();
                Thread clientThread = new Thread(() -> serveClient(socket), "pcphone-client");
                clientThread.start();
            }
        } catch (IOException e) {
            broadcast(event("error").put("where", "server").put("message", String.valueOf(e.getMessage())));
        }
    }

    private void serveClient(Socket socket) {
        AtomicBoolean subscribed = new AtomicBoolean();
        try (Socket open = socket;
             BufferedReader reader = new BufferedReader(new InputStreamReader(open.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(open.getOutputStream(), StandardCharsets.UTF_8), true)) {
            String firstLine = reader.readLine();
            if (!new AccessToken(this).accepts(firstLine)) {
                AppLog.info("client rejected: wrong token");
                out.println("{\"event\":\"auth\",\"ok\":false}");
                Thread.sleep(REJECTED_CONNECTION_DELAY_MS);
                return;
            }
            out.println("{\"event\":\"auth\",\"ok\":true}");
            clients.add(out);
            AppLog.debug("client connected, clients=" + clients.size());
            mainHandler.post(() -> broadcast(event("state")));
            String line = reader.readLine();
            while (line != null) {
                String command = line;
                if (!AppLogCommand.handles(command.trim())) {
                    AppLog.info("received command: " + LoggableCommand.describe(command));
                }
                if (command.trim().equals("subscribe") && subscribed.compareAndSet(false, true)) {
                    mainHandler.post(() -> changeSubscribers(1));
                }
                if (command.trim().equals("take")) {
                    mainHandler.post(() -> sendUnreadPhrasesTo(out));
                } else if (command.trim().equals("photo") || command.trim().startsWith("photo ")) {
                    String argument = command.trim().substring("photo".length());
                    mainHandler.post(() -> new PhotoCommand(json -> sendTo(out, json)).run(argument));
                } else if (AppLogCommand.handles(command.trim())) {
                    new AppLogCommand(json -> sendTo(out, json)).run(command.trim());
                } else if (SoundSampleCommand.handles(command.trim())) {
                    new SoundSampleCommand(whisperListening, json -> sendTo(out, json)).run(command.trim());
                } else if (SavedPicturesCommand.handles(command.trim())) {
                    new SavedPicturesCommand(this, json -> sendTo(out, json)).run(command.trim());
                } else if (command.trim().startsWith("ack ")) {
                    mainHandler.post(() -> acknowledgePhrasesUpTo(command.trim().substring("ack ".length())));
                } else {
                    mainHandler.post(() -> handleCommand(command));
                }
                line = reader.readLine();
            }
            clients.remove(out);
            AppLog.debug("client disconnected, clients=" + clients.size());
        } catch (IOException e) {
            clients.removeIf(client -> client.checkError());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (subscribed.get()) {
                mainHandler.post(() -> changeSubscribers(-1));
            }
        }
    }

    private void changeSubscribers(int change) {
        subscriberCount += change;
        markClaudeSeen();
        requestListening();
    }

    private void markClaudeSeen() {
        lastSubscriberAtMs = SystemClock.elapsedRealtime();
        publishPanelState();
        mainHandler.removeCallbacks(refreshClaudeTask);
        mainHandler.postDelayed(refreshClaudeTask, CLAUDE_LEASE_MS + 100);
    }

    private boolean claudeAttached() {
        boolean recentlySeen = SystemClock.elapsedRealtime() - lastSubscriberAtMs < CLAUDE_LEASE_MS;
        return subscriberCount > 0 || recentlySeen;
    }

    private boolean claudeConnected() {
        return !paused && claudeAttached();
    }

    private void enforceClaudeConnection() {
        publishPanelState();
        if (!connectedOnly || claudeAttached() || paneOn()) {
            return;
        }
        mainHandler.removeCallbacks(sendPendingPhraseTask);
        pendingPhrase.setLength(0);
        unreadPhrases.clear();
        if (listening) {
            stopListeningNow();
            broadcast(event("state"));
        }
    }

    private void setBargeIn(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "barge-in must be on or off"));
            return;
        }
        bargeInNow = value.equals("on");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(BARGE_IN_KEY, bargeInNow).apply();
        broadcast(event("state"));
    }

    private void setConnectedOnly(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "connected-only must be on or off"));
            return;
        }
        connectedOnly = value.equals("on");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(CONNECTED_ONLY_KEY, connectedOnly).apply();
        if (connectedOnly) {
            enforceClaudeConnection();
        } else {
            requestListening();
        }
        publishPanelState();
    }

    private boolean paneOn() {
        return captionsOn || translationOn;
    }

    private void reopenMicrophoneForEchoSetting() {
        if (listening && engineIsWhisper()) {
            whisperListening.start();
        }
    }

    private void toggleTranslation() {
        if (!translationOn && !engineIsWhisper()) {
            setEngine(ENGINE_WHISPER);
        }
        sendPendingPhrase();
        translationOn = !translationOn;
        captionsOn = false;
        if (translationOn) {
            requestListening();
        } else {
            enforceClaudeConnection();
        }
        broadcast(event("translation").put("on", translationOn).put("target", TARGET_LANGUAGE));
        publishPanelState();
        reopenMicrophoneForEchoSetting();
    }

    private void translateOrShow(String text, String language) {
        if (TARGET_LANGUAGE.equals(language)) {
            showCaption(text);
            return;
        }
        translateSerial++;
        broadcast(event("translate").put("id", translateSerial).put("text", text).put("language", language).put("target", TARGET_LANGUAGE));
    }

    private void toggleCaptions() {
        if (!captionsOn && !engineIsWhisper()) {
            setEngine(ENGINE_WHISPER);
        }
        sendPendingPhrase();
        captionsOn = !captionsOn;
        translationOn = false;
        if (captionsOn) {
            requestListening();
        } else {
            enforceClaudeConnection();
        }
        broadcast(event("captions").put("on", captionsOn));
        publishPanelState();
        reopenMicrophoneForEchoSetting();
    }

    private void showTranslation(String text) {
        if (translationOn && !text.isEmpty()) {
            showCaption(text);
        }
    }

    private void showCaption(String text) {
        Intent caption = new Intent(ACTION_CAPTION_TEXT).setPackage(getPackageName()).putExtra(EXTRA_TEXT, text);
        sendBroadcast(caption);
    }

    private void toggleMicrophoneAndRoute() {
        if (userMuted) {
            toggleMute();
        } else if (paused) {
            setPaused(false);
        } else {
            setPaused(true);
            toggleMute();
        }
    }

    private void toggleMute() {
        userMuted = !userMuted;
        if (userMuted) {
            sendPendingPhrase();
            stopListeningNow();
        } else if (paused) {
            setPaused(false);
        } else {
            requestListening();
        }
        updateNotification();
        keepCallModeWhileMuted();
        broadcast(event("mute").put("by", "user").put("muted", userMuted));
    }

    private void runScreenCommand(String line) {
        AppLog.info("delegate to accessibility service: " + LoggableCommand.describe(line));
        KeyService accessibility = KeyService.current;
        if (accessibility == null) {
            JSONObject json = new JSONObject();
            try {
                json.put("event", "screen").put("ok", false).put("error", "accessibility service is not running");
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            broadcastRaw(json);
            return;
        }
        new ScreenCommands(accessibility, this::broadcastRaw).run(line);
    }

    private void logStateChanges(JSONObject state) {
        for (String name : LOGGED_STATES) {
            logIfChanged(name, state.opt(name));
        }
    }

    private void logIfChanged(String name, Object value) {
        String change = stateChanges.change(name, value);
        if (change != null) {
            AppLog.info(change);
        }
    }

    private static String typesOf(AudioDeviceInfo[] devices) {
        StringBuilder types = new StringBuilder();
        for (AudioDeviceInfo device : devices) {
            types.append(types.length() == 0 ? "" : ",").append(device.getType());
        }
        return types.toString();
    }

    private void sendTo(PrintWriter client, JSONObject json) {
        AppLog.event("sent to one client", json);
        String line = json.toString();
        writeToClients(() -> client.println(line));
    }

    private void writeToClients(Runnable work) {
        try {
            writer.execute(work);
        } catch (RejectedExecutionException serviceIsShuttingDown) {
            return;
        }
    }

    private void broadcastRaw(JSONObject json) {
        AppLog.event("sent to " + clients.size() + " clients", json);
        String line = json.toString();
        writeToClients(() -> {
            for (PrintWriter client : clients) {
                client.println(line);
            }
        });
    }

    private void handleCommand(String line) {
        String trimmed = line.trim();
        if (ScreenCommands.isScreenCommand(trimmed)) {
            runScreenCommand(trimmed);
            return;
        }
        if (WhisperSelfTest.isSelfTestCommand(trimmed)) {
            whisperSelfTest.start(whisperListening.languages());
            return;
        }
        if (trimmed.startsWith("config audio ")) {
            setAudioRouteAuto(trimmed.substring("config audio ".length()).trim());
        } else if (trimmed.equals("audio")) {
            reportAudio();
        } else if (trimmed.startsWith("config languages ")) {
            setWhisperLanguages(trimmed.substring("config languages ".length()));
        } else if (trimmed.startsWith("config model ")) {
            setWhisperModel(trimmed.substring("config model ".length()).trim());
        } else if (trimmed.startsWith("config engine ")) {
            setEngine(trimmed.substring("config engine ".length()).trim());
        } else if (trimmed.startsWith("config echo ")) {
            setEchoExperiment(trimmed.substring("config echo ".length()).trim());
        } else if (trimmed.startsWith("config call-guard ")) {
            setCallGuard(trimmed.substring("config call-guard ".length()).trim());
        } else if (trimmed.startsWith("config barge-in ")) {
            setBargeIn(trimmed.substring("config barge-in ".length()).trim());
        } else if (trimmed.startsWith("config connected-only ")) {
            setConnectedOnly(trimmed.substring("config connected-only ".length()).trim());
        } else if (trimmed.startsWith("config echo-canceller ")) {
            String value = trimmed.substring("config echo-canceller ".length()).trim();
            mainHandler.post(() -> setEchoCanceller(value));
        } else if (trimmed.startsWith("config wait ")) {
            setWait(trimmed.substring("config wait ".length()));
        } else if (trimmed.startsWith("config camera-interval ")) {
            setCameraInterval(trimmed.substring("config camera-interval ".length()));
        } else if (trimmed.startsWith("say ")) {
            mainHandler.post(this::markClaudeSeen);
            speak(trimmed.substring(4));
        } else if (trimmed.startsWith("translation ")) {
            String translated = trimmed.substring("translation ".length());
            int space = translated.indexOf(' ');
            String text = space < 0 ? "" : translated.substring(space + 1).trim();
            mainHandler.post(() -> showTranslation(text));
        } else if (trimmed.equals("received")) {
            ackSerial++;
            sendBroadcast(new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName()));
            broadcast(event("received"));
        } else if (trimmed.equals("stop")) {
            stopSpeaking();
        } else if (trimmed.equals("pause-speech")) {
            if (!speechPaused) {
                toggleSpeechPause();
            }
        } else if (trimmed.equals("resume-speech")) {
            if (speechPaused) {
                toggleSpeechPause();
            }
        } else if (trimmed.equals("pause")) {
            setPaused(true);
        } else if (trimmed.equals("resume")) {
            setPaused(false);
        } else if (trimmed.equals("quit")) {
            AppLog.info("voice service is about to stop: quit command");
            stopSelf();
        }
        broadcast(event("state"));
    }

    private void setAudioRouteAuto(String value) {
        if (!value.equals("auto") && !value.equals("phone")) {
            broadcast(event("error").put("where", "config").put("message", "audio must be auto or phone"));
            return;
        }
        audioRouteAuto = value.equals("auto");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(AUDIO_ROUTE_AUTO_KEY, audioRouteAuto).apply();
        refreshAudioRoute();
    }

    private void refreshAudioRoute() {
        if (callActive()) {
            return;
        }
        boolean wanted = (audioRouteAuto || echoExperiment) && !paused && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        boolean carAllowed = EngineRouteRule.mayUseCar(audioRouteAuto);
        AudioDeviceInfo handsFree = wanted && carAllowed ? findCommunicationDevice(true) : null;
        AudioDeviceInfo target = handsFree != null ? handsFree : (wanted && echoExperiment ? findCommunicationDevice(false) : null);
        if (target == null) {
            giveBackAudioRoute();
            return;
        }
        AudioDeviceInfo current = audioManager.getCommunicationDevice();
        String retakeReason = retakeReason(current, target);
        if (retakeReason == null) {
            return;
        }
        ownCommunicationMode = true;
        audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        boolean accepted = audioManager.setCommunicationDevice(target);
        if (!accepted) {
            ownCommunicationMode = false;
            audioManager.setMode(AudioManager.MODE_NORMAL);
            broadcast(event("error").put("where", "audio").put("message", "the communication device was refused"));
            return;
        }
        communicationRouteTaken = true;
        routeIsCar = handsFree != null;
        captureRouteRetries = 0;
        lastCaptureRestartAtMs = 0;
        speakThrough(AudioAttributes.USAGE_VOICE_COMMUNICATION);
        broadcast(event("route").put("state", "taken").put("device", describe(target)).put("car", routeIsCar).put("retake_reason", retakeReason));
        broadcast(event("state"));
    }

    private void keepCallModeWhileMuted() {
        boolean wanted = communicationRouteTaken && routeIsCar;
        if (wanted == silentCallStream.playing()) {
            return;
        }
        try {
            silentCallStream.play(wanted);
            broadcast(event("silent_call_stream").put("on", wanted));
        } catch (RuntimeException e) {
            broadcast(event("error").put("where", "silent call stream").put("message", String.valueOf(e.getMessage())));
        }
    }

    private String retakeReason(AudioDeviceInfo current, AudioDeviceInfo target) {
        if (!communicationRouteTaken) {
            return "not_taken";
        }
        if (audioManager.getMode() != AudioManager.MODE_IN_COMMUNICATION) {
            return "mode_lost";
        }
        if (current == null) {
            return "device_none";
        }
        boolean sameDevice = current.getType() == target.getType() && current.getAddress().equals(target.getAddress());
        return sameDevice ? null : "device_changed";
    }

    private void checkRouteAndMicrophone() {
        refreshAudioRoute();
        keepCallModeWhileMuted();
        ensureCaptureFollowsRoute();
        long now = SystemClock.elapsedRealtime();
        if (communicationRouteTaken && routeIsCar && now - lastCarCheckAtMs >= CAR_CHECK_MS) {
            lastCarCheckAtMs = now;
            checkCarLink(now);
        }
        boolean flat = listening && !paused && lastRmsMoveAtMs != 0 && now - lastRmsMoveAtMs > SILENT_MICROPHONE_MS;
        boolean deadCarInput = listening && !paused && communicationRouteTaken && routeIsCar
            && digitalSilenceSinceMs != 0 && now - digitalSilenceSinceMs > DEAD_CAR_INPUT_MS;
        if (flat || deadCarInput) {
            microphoneSilent = true;
            lastRmsMoveAtMs = now;
            digitalSilenceSinceMs = 0;
            broadcast(event("microphone_silent").put("seconds", SILENT_MICROPHONE_MS / 1000).put("dead_car_input", deadCarInput));
            if (deadCarInput && !engineIsWhisper()) {
                giveBackAudioRoute();
                refreshAudioRoute();
                broadcast(event("route").put("state", "renegotiated").put("reason", "dead_car_input"));
            }
            stopListeningNow();
            requestListening();
        }
        mainHandler.postDelayed(routeAndMicrophoneCheckTask, ROUTE_CHECK_MS);
    }

    private void checkCarLink(long now) {
        AudioDeviceInfo device = audioManager.getCommunicationDevice();
        boolean deviceIsCar = device != null && isHandsFreeType(device.getType());
        boolean modeHeld = audioManager.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        String link = deviceIsCar ? carLinkCheck.linkState(device.getAddress()) : "not_the_car";
        boolean inputLive = digitalSilenceSinceMs == 0 || now - digitalSilenceSinceMs < DEAD_CAR_INPUT_MS;
        boolean healthy = EngineRouteRule.carLinkHealthy(deviceIsCar, modeHeld, link, inputLive || engineIsWhisper());
        broadcast(event("car_check")
            .put("link", link)
            .put("device", device == null ? "none" : describe(device))
            .put("mode_held", modeHeld)
            .put("phone_microphone_muted", audioManager.isMicrophoneMute())
            .put("input", whisperListening.routedInput())
            .put("input_live", inputLive)
            .put("healthy", healthy));
        if (!healthy) {
            giveBackAudioRoute();
            refreshAudioRoute();
            broadcast(event("route").put("state", "renegotiated").put("reason", inputLive ? link : "dead_car_input"));
        }
    }

    private void ensureCaptureFollowsRoute() {
        if (!engineIsWhisper()) {
            return;
        }
        boolean wantHandsFree = communicationRouteTaken && routeIsCar;
        long now = SystemClock.elapsedRealtime();
        boolean restart = CaptureRouteRule.shouldRestart(listening, wantHandsFree, whisperListening.routedInputHandsFree(), now, lastCaptureRestartAtMs, captureRouteRetries);
        if (!restart) {
            return;
        }
        captureRouteRetries++;
        lastCaptureRestartAtMs = now;
        broadcast(event("route")
            .put("state", "recorder_restart")
            .put("want_hands_free", wantHandsFree)
            .put("input", whisperListening.routedInput())
            .put("retries", captureRouteRetries));
        whisperListening.start();
    }

    private void noteMicrophoneLevel(float rmsdB) {
        long now = SystemClock.elapsedRealtime();
        if (rmsdB > DIGITAL_SILENCE_DB) {
            digitalSilenceSinceMs = 0;
        } else if (digitalSilenceSinceMs == 0) {
            digitalSilenceSinceMs = now;
            broadcast(event("digital_silence")
                .put("ms_since_speech_end", speechEndedAtMs == 0 ? -1 : now - speechEndedAtMs)
                .put("echo_canceller", whisperListening.echoCancellerState()));
        }
        boolean moved = lastRmsMoveAtMs == 0 || Math.abs(rmsdB - lastRmsDb) > RMS_MOVE_DB;
        if (!moved) {
            return;
        }
        lastRmsDb = rmsdB;
        lastRmsMoveAtMs = now;
        if (microphoneSilent) {
            microphoneSilent = false;
            broadcast(event("state"));
        }
    }

    private void giveBackAudioRoute() {
        if (!communicationRouteTaken) {
            return;
        }
        communicationRouteTaken = false;
        silentCallStream.play(false);
        audioManager.clearCommunicationDevice();
        ownCommunicationMode = false;
        audioManager.setMode(AudioManager.MODE_NORMAL);
        speakThrough(AudioAttributes.USAGE_MEDIA);
        captureRouteRetries = 0;
        lastCaptureRestartAtMs = 0;
        broadcast(event("route").put("state", "given_back"));
        broadcast(event("state"));
    }

    private void speakThrough(int usage) {
        if (textToSpeech == null) {
            return;
        }
        AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();
        textToSpeech.setAudioAttributes(attributes);
    }

    static boolean isHandsFreeType(int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    AudioDeviceInfo preferredCaptureDevice() {
        if (!communicationRouteTaken || !routeIsCar) {
            return null;
        }
        for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (isHandsFreeType(device.getType())) {
                return device;
            }
        }
        return null;
    }

    private AudioDeviceInfo findCommunicationDevice(boolean handsFree) {
        for (AudioDeviceInfo device : audioManager.getAvailableCommunicationDevices()) {
            int type = device.getType();
            boolean isHandsFree = isHandsFreeType(type);
            boolean isSpeaker = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            if (handsFree ? isHandsFree : isSpeaker) {
                return device;
            }
        }
        return null;
    }

    private void setEchoCanceller(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "echo-canceller must be on or off"));
            return;
        }
        echoCancellerWanted = value.equals("on");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(ECHO_CANCELLER_KEY, echoCancellerWanted).apply();
        broadcast(event("echo_canceller").put("wanted", echoCancellerWanted));
        if (listening && engineIsWhisper()) {
            whisperListening.start();
        }
    }

    private void setEchoExperiment(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "echo must be on or off"));
            return;
        }
        echoExperiment = value.equals("on");
        refreshAudioRoute();
        callModeOnPhoneNow = echoExperiment;
        AppLog.info("state call_mode_on_phone: " + echoExperiment);
        if (listening && engineIsWhisper()) {
            whisperListening.start();
        }
    }

    private void reportAudio() {
        JSONArray communication = new JSONArray();
        String currentCommunication = "none";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (AudioDeviceInfo device : audioManager.getAvailableCommunicationDevices()) {
                communication.put(describe(device));
            }
            AudioDeviceInfo current = audioManager.getCommunicationDevice();
            currentCommunication = current == null ? "none" : describe(current);
        }
        broadcast(event("audio")
            .put("setting", audioRouteAuto ? "auto" : "phone")
            .put("car_route", communicationRouteTaken && routeIsCar)
            .put("car_route_blocked_by", carRouteBlockedBy())
            .put("voice_output", voiceOutput)
            .put("voice_output_reason", voiceOutputReason)
            .put("audio_mode", audioManager.getMode())
            .put("communication_device", currentCommunication)
            .put("communication_devices", communication)
            .put("outputs", describeAll(audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)))
            .put("inputs", describeAll(audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)))
            .put("recording_devices", describeRecordings()));
    }

    private JSONArray describeRecordings() {
        JSONArray recordings = new JSONArray();
        for (AudioRecordingConfiguration configuration : audioManager.getActiveRecordingConfigurations()) {
            AudioDeviceInfo device = configuration.getAudioDevice();
            recordings.put(device == null ? "unknown" : describe(device));
        }
        return recordings;
    }

    private JSONArray describeAll(AudioDeviceInfo[] devices) {
        JSONArray described = new JSONArray();
        for (AudioDeviceInfo device : devices) {
            described.put(describe(device));
        }
        return described;
    }

    private String describe(AudioDeviceInfo device) {
        return device.getProductName() + " (" + typeName(device.getType()) + ")";
    }

    private String typeName(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
                return "earpiece";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                return "speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_MIC:
                return "built-in microphone";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                return "wired headset";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                return "wired headphones";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                return "bluetooth hands-free";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                return "bluetooth media";
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
                return "bluetooth LE headset";
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
                return "usb";
            default:
                return "type " + type;
        }
    }

    private void setCameraInterval(String seconds) {
        int value;
        try {
            value = Integer.parseInt(seconds.trim());
        } catch (NumberFormatException e) {
            broadcast(event("error").put("where", "config").put("message", "camera-interval must be a whole number of seconds, or 0 for off"));
            return;
        }
        boolean inRange = value == 0 || (value >= CameraFrames.MIN_INTERVAL_S && value <= CameraFrames.MAX_INTERVAL_S);
        if (!inRange) {
            broadcast(event("error").put("where", "config").put("message", "camera-interval must be 0 (off) or between " + CameraFrames.MIN_INTERVAL_S + " and " + CameraFrames.MAX_INTERVAL_S + " seconds"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putInt(CAMERA_INTERVAL_KEY, value).apply();
        cameraFrames.setIntervalSeconds(value);
    }

    private void reportCameraError(String message) {
        broadcast(event("error").put("where", "camera").put("message", message));
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void setWait(String seconds) {
        double value;
        try {
            value = Double.parseDouble(seconds.trim());
        } catch (NumberFormatException e) {
            broadcast(event("error").put("where", "config").put("message", "wait must be a number of seconds"));
            return;
        }
        long millis = Math.round(value * 1000);
        if (millis < MIN_WAIT_MS || millis > MAX_WAIT_MS) {
            broadcast(event("error").put("where", "config").put("message", "wait must be between 0.5 and 15 seconds"));
            return;
        }
        waitMs = millis;
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putLong(WAIT_KEY, waitMs).apply();
    }

    private void requestDiagnose() {
        String request = diagnoseTaps.tap(SystemClock.elapsedRealtime());
        long id = rememberUnreadPhrase(request);
        broadcast(event("phrase").put("text", request).put("id", id).put("from", "wrench"));
        mainHandler.removeCallbacks(publishPanelStateTask);
        if (diagnoseTaps.fixArmed(SystemClock.elapsedRealtime())) {
            mainHandler.postAtTime(publishPanelStateTask, diagnoseTaps.armedUntilMs() + 1);
        }
        publishPanelState();
    }

    private void appendPendingPhrase(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (pendingPhrase.length() > 0) {
            pendingPhrase.append(' ');
        }
        pendingPhrase.append(trimmed);
    }

    private void schedulePendingPhrase() {
        if (pendingPhrase.length() == 0) {
            return;
        }
        mainHandler.removeCallbacks(sendPendingPhraseTask);
        mainHandler.postDelayed(sendPendingPhraseTask, waitMs);
    }

    private void sendPendingPhrase() {
        mainHandler.removeCallbacks(sendPendingPhraseTask);
        String text = pendingPhrase.toString();
        pendingPhrase.setLength(0);
        if (!text.isEmpty()) {
            long id = rememberUnreadPhrase(text);
            broadcast(event("phrase").put("text", text).put("id", id));
        }
        trySpeakQueued();
    }

    private long rememberUnreadPhrase(String text) {
        dropExpiredUnreadPhrases();
        long id = nextPhraseId++;
        unreadPhrases.add(new UnreadPhrase(id, text, SystemClock.elapsedRealtime()));
        while (unreadPhrases.size() > UNREAD_LIMIT) {
            unreadPhrases.remove(0);
        }
        return id;
    }

    private void dropExpiredUnreadPhrases() {
        long now = SystemClock.elapsedRealtime();
        unreadPhrases.removeIf(phrase -> now - phrase.atMs > UNREAD_MAX_AGE_MS);
    }

    private void acknowledgePhrasesUpTo(String idText) {
        long lastId;
        try {
            lastId = Long.parseLong(idText.trim());
        } catch (NumberFormatException e) {
            return;
        }
        unreadPhrases.removeIf(phrase -> phrase.id <= lastId);
        AppLog.info("phrases received by the AI up to id=" + lastId);
    }

    private void sendUnreadPhrasesTo(PrintWriter client) {
        dropExpiredUnreadPhrases();
        if (unreadPhrases.isEmpty()) {
            return;
        }
        List<String> texts = new ArrayList<>();
        for (UnreadPhrase phrase : unreadPhrases) {
            texts.add(phrase.text);
        }
        long oldestAgeSeconds = (SystemClock.elapsedRealtime() - unreadPhrases.get(0).atMs) / 1000;
        long lastId = unreadPhrases.get(unreadPhrases.size() - 1).id;
        String line = event("phrase")
            .put("text", String.join(" ", texts))
            .put("id", lastId)
            .put("queued", true)
            .put("parts", texts.size())
            .put("age_s", oldestAgeSeconds)
            .toString();
        writeToClients(() -> client.println(line));
    }

    private void speak(String text) {
        if (!textToSpeechReady) {
            broadcast(event("error").put("where", "tts").put("message", "not ready"));
            return;
        }
        if (userHoldsFloor()) {
            queuedSpeech = text;
            mainHandler.removeCallbacks(speakQueuedNowTask);
            mainHandler.postDelayed(speakQueuedNowTask, QUEUED_SPEECH_LIMIT_MS);
            AppLog.info("speech waits until the user has finished");
            return;
        }
        startSpeaking(text);
    }

    private boolean userHoldsFloor() {
        return userSpeaking || pendingPhrase.length() > 0 || whisperListening.transcriptionsInFlight() > 0;
    }

    private void trySpeakQueued() {
        if (queuedSpeech != null && !userHoldsFloor()) {
            speakQueuedNow();
        }
    }

    private void speakQueuedNow() {
        mainHandler.removeCallbacks(speakQueuedNowTask);
        String text = queuedSpeech;
        queuedSpeech = null;
        if (text != null) {
            startSpeaking(text);
        }
    }

    private void startSpeaking(String text) {
        AppLog.info("speech is about to start chars=" + text.length());
        speaking = true;
        speechPaused = false;
        echoPartials = 0;
        speechText = text;
        lastWordOffset = 0;
        selfWords.setSpoken(wordsOf(text));
        sessionOverlappedSpeech = listening;
        requestListening();
        textToSpeech.setLanguage(Locale.US);
        speakFrom(0);
    }

    private List<String> wordsOf(String text) {
        return SelfWordFilter.wordsOf(text);
    }

    private void interruptSpeech(String by) {
        currentUtteranceId = null;
        phoneSpeakerVoice.stop();
        textToSpeech.stop();
        speaking = false;
        speechPaused = false;
        broadcast(event("stopped").put("by", by));
        requestListening();
    }

    private void speakFrom(int offset) {
        speechOffset = offset;
        currentUtteranceId = "pcphone-" + (++utteranceCounter);
        if (EngineRouteRule.voiceOnPhoneSpeaker(engineIsWhisper(), communicationRouteTaken)) {
            String refused = phoneSpeakerVoice.start(textToSpeech, speechText, offset, currentUtteranceId);
            if (refused == null) {
                noteVoiceOutput(PhoneSpeakerVoice.OUTPUT_PHONE_SPEAKER, PhoneSpeakerVoice.REASON_WHISPER_ENGINE);
                return;
            }
            noteVoiceOutput(PhoneSpeakerVoice.OUTPUT_MEDIA_FALLBACK, refused);
        } else {
            noteVoiceOutput(communicationRouteTaken ? "communication_route" : "media", communicationRouteTaken && routeIsCar ? "car_route" : engine);
        }
        speakWithTextToSpeech(offset);
    }

    private void speakWithTextToSpeech(int offset) {
        AppLog.info("delegate to text to speech, output=" + voiceOutput);
        Bundle params = new Bundle();
        textToSpeech.speak(speechText.substring(offset), TextToSpeech.QUEUE_FLUSH, params, currentUtteranceId);
    }

    private void noteVoiceOutput(String output, String reason) {
        voiceOutput = output;
        voiceOutputReason = reason;
    }

    private void toggleSpeechPause() {
        if (!speaking) {
            return;
        }
        if (phoneSpeakerVoice.active()) {
            speechPaused = !speechPaused;
            if (speechPaused) {
                phoneSpeakerVoice.pause();
            } else {
                phoneSpeakerVoice.resume();
            }
            broadcast(event(speechPaused ? "speech_paused" : "speech_resumed"));
            return;
        }
        if (speechPaused) {
            speechPaused = false;
            speakFrom(lastWordOffset);
            broadcast(event("speech_resumed"));
        } else {
            speechPaused = true;
            currentUtteranceId = null;
            textToSpeech.stop();
            broadcast(event("speech_paused"));
        }
    }

    private void stopSpeaking() {
        if (queuedSpeech != null) {
            mainHandler.removeCallbacks(speakQueuedNowTask);
            queuedSpeech = null;
            broadcast(event("stopped"));
            return;
        }
        currentUtteranceId = null;
        phoneSpeakerVoice.stop();
        textToSpeech.stop();
        speakingEnded("stopped");
    }

    private void endWhenCurrent(String utteranceId, String eventName) {
        if (utteranceId.equals(currentUtteranceId)) {
            speakingEnded(eventName);
        }
    }

    private void skipSpeech() {
        if (!speaking) {
            return;
        }
        interruptSpeech("button");
    }

    private void publishPanelVisibility(boolean wanted) {
        panelWanted = wanted;
        speakingNow = false;
        speechPausedNow = false;
        Intent changed = new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName());
        sendBroadcast(changed);
    }

    private void speakingEnded(String eventName) {
        speechEndedAtMs = SystemClock.elapsedRealtime();
        speaking = false;
        speechPaused = false;
        broadcast(event(eventName));
        requestListening();
    }

    private void publishPanelState() {
        boolean connected = claudeConnected();
        logIfChanged("claude_connected", connected);
        logIfChanged("speaking", speaking);
        logIfChanged("transcribing", transcriptionLight.busy());
        logIfChanged("user_speaking", userSpeaking);
        boolean unchanged = speaking == speakingNow && speechPaused == speechPausedNow
            && userMuted == mutedNow && connected == claudeConnectedNow && connectedOnly == connectedOnlyNow
            && engineIsWhisper() == whisperEngineNow && paneOn() == captionsNow && translationOn == translationNow
            && diagnoseTaps.fixArmed(SystemClock.elapsedRealtime()) == diagnoseFixArmedNow
            && transcriptionLight.busy() == transcribingNow;
        if (unchanged) {
            return;
        }
        mutedNow = userMuted;
        claudeConnectedNow = connected;
        connectedOnlyNow = connectedOnly;
        whisperEngineNow = engineIsWhisper();
        captionsNow = paneOn();
        translationNow = translationOn;
        diagnoseFixArmedNow = diagnoseTaps.fixArmed(SystemClock.elapsedRealtime());
        transcribingNow = transcriptionLight.busy();
        speakingNow = speaking;
        speechPausedNow = speechPaused;
        Intent changed = new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName());
        sendBroadcast(changed);
    }

    private JSONObjectBuilder event(String name) {
        return new JSONObjectBuilder(name);
    }

    private void broadcast(JSONObjectBuilder builder) {
        builder.put("muted_by_user", userMuted);
        builder.put("captions_on", captionsOn);
        builder.put("translation_on", translationOn);
        builder.put("listening", listening);
        builder.put("speaking", speaking);
        builder.put("speech_paused", speechPaused);
        builder.put("paused", paused);
        builder.put("wait_s", waitMs / 1000.0);
        builder.put("audio_route", audioRouteAuto ? "auto" : "phone");
        builder.put("car_route", communicationRouteTaken && routeIsCar);
        builder.put("car_route_blocked_by", carRouteBlockedBy());
        builder.put("voice_output", voiceOutput);
        builder.put("voice_output_reason", voiceOutputReason);
        builder.put("echo_experiment", echoExperiment);
        builder.put("echo_partials", echoPartials);
        builder.put("microphone_silent", microphoneSilent);
        builder.put("phone_microphone_muted", audioManager != null && audioManager.isMicrophoneMute());
        builder.put("claude_connected", claudeConnected());
        builder.put("connected_only", connectedOnly);
        builder.put("barge_in", bargeInNow);
        builder.put("call_guard", callGuard);
        builder.put("call_active", callActive());
        builder.put("build_version", BuildVersion.of(this));
        builder.put("engine", engine);
        builder.put("whisper_model", whisperListening.model());
        builder.put("whisper_languages", whisperListening.languages());
        builder.put("echo_canceller", whisperListening.echoCancellerState());
        builder.put("camera_mode", CameraService.modeOn());
        builder.put("camera_interval_s", cameraFrames.intervalSeconds());
        builder.put("camera_interval_on", cameraFrames.intervalOn());
        builder.put("camera_frames", cameraFrames.frameCount());
        builder.put("camera_last_failure", cameraFrames.lastFailure());
        builder.put("camera_start_error", CameraService.lastStartError);
        builder.put("camera_test_route", CameraEye.route.name());
        builder.put("camera_test_result", CameraEye.lastResult);
        builder.put("stalls", stalls);
        builder.put("capture_frames", whisperListening.frameCount());
        builder.put("capture_gated_frames", whisperListening.gatedFrameCount());
        builder.put("capture_vad_max", whisperListening.vadMax());
        builder.put("capture_input", whisperListening.routedInput());
        builder.put("capture_input_hands_free", whisperListening.routedInputHandsFree());
        builder.put("capture_route_retries", captureRouteRetries);
        builder.put("transcriptions_in_flight", whisperListening.transcriptionsInFlight());
        builder.put("transcribing", transcriptionLight.busy());
        builder.put("transcriptions_dispatched_in_flight", transcriptionLight.inFlight());
        publishPanelState();
        String line = builder.toString();
        logStateChanges(builder.json);
        AppLog.event("sent to " + clients.size() + " clients", builder.json);
        writeToClients(() -> {
            for (PrintWriter client : clients) {
                client.println(line);
            }
        });
    }

    private static final class JSONObjectBuilder {

        private final JSONObject json = new JSONObject();

        JSONObjectBuilder(String name) {
            put("event", name);
        }

        JSONObjectBuilder put(String key, Object value) {
            try {
                json.put(key, value);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            return this;
        }

        @Override
        public String toString() {
            return json.toString();
        }
    }

    private static final class UnreadPhrase {

        private final long id;
        private final String text;
        private final long atMs;

        UnreadPhrase(long id, String text, long atMs) {
            this.id = id;
            this.text = text;
            this.atMs = atMs;
        }
    }

    private final class PhraseListener implements RecognitionListener {

        @Override
        public void onResults(Bundle results) {
            AppLog.info("back from system recognizer: results");
            systemRecognizerFinished();
            listening = false;
            userSpeaking = false;
            boolean overlapped = speaking || sessionOverlappedSpeech;
            sessionOverlappedSpeech = false;
            ArrayList<String> candidates = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            String heard = candidates == null || candidates.isEmpty() ? "" : candidates.get(0);
            if (!heard.isEmpty() && overlapped) {
                List<String> userWords = selfWords.userWords(wordsOf(heard));
                boolean user = !userWords.isEmpty();
                broadcast(event("heard_while_speaking").put("text", heard).put("final", true).put("user", user));
                if (user) {
                    if (speaking && bargeInNow) {
                        interruptSpeech("voice");
                    }
                    heard = String.join(" ", userWords);
                } else {
                    broadcast(event("echo_ignored").put("text", heard));
                    heard = "";
                }
            }
            appendPendingPhrase(heard);
            schedulePendingPhrase();
            trySpeakQueued();
            publishPanelState();
            requestListening();
        }

        @Override
        public void onError(int error) {
            AppLog.info("back from system recognizer: error " + error);
            systemRecognizerFinished();
            listening = false;
            userSpeaking = false;
            sessionOverlappedSpeech = false;
            publishPanelState();
            boolean ordinary = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            if (!ordinary) {
                broadcast(event("error").put("where", "recognizer").put("code", error));
            }
            schedulePendingPhrase();
            boolean busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY;
            long delay = busy ? BUSY_RESTART_DELAY_MS : RESTART_DELAY_MS;
            trySpeakQueued();
            mainHandler.removeCallbacks(beginListeningTask);
            mainHandler.postDelayed(beginListeningTask, delay);
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
        }

        @Override
        public void onBeginningOfSpeech() {
            mainHandler.removeCallbacks(sendPendingPhraseTask);
            if (!speaking) {
                userSpeaking = true;
            }
            publishPanelState();
        }

        @Override
        public void onRmsChanged(float rmsdB) {
            noteMicrophoneLevel(rmsdB);
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            ArrayList<String> partial = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            boolean recognisedText = partial != null && !partial.isEmpty() && !partial.get(0).trim().isEmpty();
            if (recognisedText && !systemRecognizerAwaitingResult) {
                systemRecognizerAwaitingResult = true;
                transcriptionDispatched();
            }
            if (!speaking) {
                return;
            }
            if (partial == null || partial.isEmpty()) {
                return;
            }
            echoPartials++;
            String heard = partial.get(0);
            boolean user = selfWords.isUser(wordsOf(heard));
            if (user) {
                broadcast(event("heard_while_speaking").put("text", heard).put("final", false).put("user", true));
            }
            if (!user || !bargeInNow) {
                return;
            }
            interruptSpeech("voice");
            userSpeaking = true;
            publishPanelState();
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    }

    private final class SpeechEndListener extends UtteranceProgressListener {

        @Override
        public void onStart(String utteranceId) {
        }

        @Override
        public void onRangeStart(String utteranceId, int start, int end, int frame) {
            if (utteranceId.equals(currentUtteranceId)) {
                lastWordOffset = speechOffset + start;
            }
        }

        @Override
        public void onDone(String utteranceId) {
            if (utteranceId.startsWith(PhoneSpeakerVoice.FILE_PREFIX)) {
                mainHandler.post(() -> phoneSpeakerVoice.fileDone(utteranceId, true));
                return;
            }
            mainHandler.post(() -> endWhenCurrent(utteranceId, "spoke"));
            AppLog.info("back from text to speech: spoken");
        }

        @Override
        public void onError(String utteranceId) {
            if (utteranceId.startsWith(PhoneSpeakerVoice.FILE_PREFIX)) {
                mainHandler.post(() -> phoneSpeakerVoice.fileDone(utteranceId, false));
                return;
            }
            mainHandler.post(() -> endWhenCurrent(utteranceId, "spoke_failed"));
            AppLog.info("back from text to speech: failed");
        }
    }

    private final class PhoneVoiceEvents implements PhoneSpeakerVoice.Listener {

        @Override
        public void phoneVoiceFinished(String utteranceId) {
            endWhenCurrent(utteranceId, "spoke");
        }

        @Override
        public void phoneVoiceFailed(String utteranceId, int resumeOffset, String reason) {
            if (utteranceId == null || !utteranceId.equals(currentUtteranceId)) {
                return;
            }
            noteVoiceOutput(PhoneSpeakerVoice.OUTPUT_MEDIA_FALLBACK, reason);
            speechOffset = resumeOffset;
            speakWithTextToSpeech(resumeOffset);
        }

        @Override
        public void phoneVoiceRouted(String output, String reason) {
            noteVoiceOutput(output, reason);
        }
    }
}
