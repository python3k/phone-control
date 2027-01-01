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
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecordingConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class VoiceService extends Service {

    private static final String[] LOGGED_STATES = {
        "muted_by_user", "paused", "listening", "speaking", "transcribing", "captions_on",
        "audio_route", "car_route", "car_route_blocked_by", "voice_output", "voice_output_reason", "microphone_silent", "phone_microphone_muted",
        "claude_connected", "barge_in", "call_guard", "call_active", "whisper_model", "whisper_languages", "wait_s",
        "camera_mode", "camera_interval_on", "camera_interval_s", "camera_source", "vision_on", "translation_on",
        "ar_anchor", "ar_mode", "ar_draw"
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
    private static final long RENEGOTIATE_PAUSE_MS = 2000; // provisional: how long the car link stays released before it is taken again
    static final String CAR_SILENT_NOTE = "The car microphone stays silent; I switched to the phone's microphone and loudspeaker.";
    private static final int UNREAD_LIMIT = 20;
    private static final long UNREAD_MAX_AGE_MS = 600000;
    static final String SETTINGS = "settings";
    static final String WAIT_KEY = "wait_ms";
    private static final String CAMERA_INTERVAL_KEY = "camera_interval_s";
    private static final String CAMERA_SOURCE_KEY = "camera_source";
    static final String AUDIO_ROUTE_AUTO_KEY = "audio_route_auto";
    static final String BARGE_IN_KEY = "barge_in";
    static final String RICH_TEXT_KEY = "rich_text";
    static final String CALL_GUARD_KEY = "call_guard";
    static final String MODEL_KEY = "whisper_model";
    static final String LANGUAGES_KEY = "whisper_languages";
    static final String ECHO_CANCELLER_KEY = "echo_canceller";
    static final boolean ECHO_CANCELLER_DEFAULT = true;
    static final String AR_ANCHOR_KEY = "ar_anchor";
    static final boolean AR_ANCHOR_DEFAULT = false;
    private static final long REJECTED_CONNECTION_DELAY_MS = 1000;
    static final String ACTION_TOGGLE_MICROPHONE = "local.pcphone.TOGGLE_MICROPHONE";
    private static final long PROCESS_KILL_DELAY_MS = 500;
    static final String ACTION_STOP = "local.pcphone.STOP";
    static final String ACTION_TOGGLE_MUTE = "local.pcphone.TOGGLE_MUTE";
    static final String ACTION_TOGGLE_SOUND = "local.pcphone.TOGGLE_SOUND";
    static final String ACTION_SNAPSHOT = "local.pcphone.SNAPSHOT";
    static final String ACTION_TOGGLE_VISION = "local.pcphone.TOGGLE_VISION";
    static final String ACTION_TOGGLE_TRANSLATION = "local.pcphone.TOGGLE_TRANSLATION";
    static final String ACTION_TOGGLE_CAPTIONS = "local.pcphone.TOGGLE_CAPTIONS";
    static final String ACTION_DIAGNOSE_TAP = "local.pcphone.DIAGNOSE_TAP";
    static final String ACTION_CONFIG = "local.pcphone.CONFIG";
    static final String EXTRA_CONFIG_LINE = "line";
    static final String ACTION_DELETE_MESSAGE = "local.pcphone.DELETE_MESSAGE";
    static final String ACTION_DELETE_MESSAGES = "local.pcphone.DELETE_MESSAGES";
    static final String ACTION_CLEAR_CHATS = "local.pcphone.CLEAR_CHATS";
    static final String ACTION_RENAME_CONVERSATION = "local.pcphone.RENAME_CONVERSATION";
    static final String ACTION_DELETE_CONVERSATION = "local.pcphone.DELETE_CONVERSATION";
    static final String ACTION_SEND_TYPED = "local.pcphone.SEND_TYPED";
    // The NPC view's prompt bar: the text goes to the session that showed the figure (EXTRA_NPC_MODEL, its hash;
    // SessionDirectory.figurePromptTarget) as a typed turn, tagged NPC_PROMPT_TAG; npcPromptReply hears how it went.
    static final String ACTION_SEND_NPC_PROMPT = "local.pcphone.SEND_NPC_PROMPT";
    static final String NPC_PROMPT_TAG = "[npc] ";
    // The same from the AR camera pane's figure (EXTRA_NPC_VIEW "ar"), so the AI knows to steer that one (npc target ar).
    static final String NPC_AR_PROMPT_TAG = "[npc ar] ";
    static final String EXTRA_NPC_VIEW = "npc_prompt_view";
    static final String EXTRA_NPC_MODEL = "npc_prompt_model";

    // Main thread: taken is false when nobody could get the text, so the prompt bar keeps it.
    interface NpcPromptReply {
        void answer(boolean taken, String message);
    }

    static volatile NpcPromptReply npcPromptReply;
    static final String ACTION_PICK_OFFLINE = "local.pcphone.PICK_OFFLINE";
    static final String ACTION_NEW_CONVERSATION = "local.pcphone.NEW_CONVERSATION";
    static final String ACTION_LINK_CONVERSATION = "local.pcphone.LINK_CONVERSATION";
    static final String EXTRA_TAB_ID = "tab";
    static final String EXTRA_THREAD = "thread";
    static final String EXTRA_NAME = "name";
    static final String EXTRA_SUGGESTED = "suggested";
    static final String ONLY_THE_USER_CLEARS = "only the user can delete chat messages or clear the chat history, in the app";
    static final String EXTRA_SESSION_ID = "session";
    static final String EXTRA_MESSAGE_ID = "message";
    static final String EXTRA_MESSAGE_IDS = "messages";
    static final String ACTION_CAPTION_TEXT = "local.pcphone.CAPTION_TEXT";
    static final String EXTRA_TEXT = "text";
    static volatile boolean panelWanted;
    static volatile boolean speakingNow;
    static volatile boolean callModeOnPhoneNow;
    static volatile boolean mutedNow = true;
    static volatile boolean soundOnNow;
    static volatile int ackSerial;
    static volatile boolean claudeConnectedNow;
    static volatile boolean bargeInNow;
    static volatile boolean richTextNow = true;
    static volatile boolean running;
    static volatile boolean echoCancellerWanted = ECHO_CANCELLER_DEFAULT;
    static volatile boolean captionsNow;
    static volatile boolean diagnoseFixArmedNow;
    static volatile boolean transcribingNow;
    static final String ACTION_MODE_CHANGED = "local.pcphone.MODE_CHANGED";
    static final String ACTION_SESSIONS_CHANGED = "local.pcphone.SESSIONS_CHANGED";
    static volatile List<SessionDirectory.Session> sessionsNow = Collections.emptyList();
    static volatile String offlineTargetNow = SessionDirectory.OFFLINE_NOTES;
    private static final String SESSIONS_FILE = "conversations.txt";
    private static final long SESSIONS_SAVE_DELAY_MS = 1000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String visionSessionId;
    private boolean cameraReceiverRegistered;
    private final CameraFrames cameraFrames = new CameraFrames(this, this::broadcastRaw, this::reportCameraError);
    private final BroadcastReceiver cameraModeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            cameraFrames.cameraChanged();
            VisionMode.shared.cameraChanged();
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

    private boolean started;
    private SpeechSynthesizer textToSpeech;
    private PhoneSpeakerVoice phoneSpeakerVoice;
    private String voiceOutput = "none";
    private String voiceOutputReason = "none";
    private boolean listening;
    private boolean speaking;
    private String speechText = "";
    private int speechOffset;
    private long utteranceCounter;
    private String currentUtteranceId;
    private boolean userMuted = true;
    // Sound out (the voice) is its own switch, apart from the microphone; off at every start (speaker-switch mockup S2 + P1).
    private boolean soundOn;
    private boolean captionsOn;
    private boolean paused;
    private boolean userSpeaking;
    private final TranscriptionLight transcriptionLight = new TranscriptionLight();
    private int subscriberCount;
    private long lastSubscriberAtMs;
    private final List<UnreadPhrase> unreadPhrases = new ArrayList<>();
    private final QueuedDelivery queuedDelivery = new QueuedDelivery();
    private final DiagnoseTaps diagnoseTaps = new DiagnoseTaps();
    private final SilentCallStream silentCallStream = new SilentCallStream();
    private final StateChanges stateChanges = new StateChanges();
    private long nextPhraseId = 1;
    private SessionDirectory sessions = new SessionDirectory(CLAUDE_LEASE_MS);
    private final AlertLimiter alertLimiter = new AlertLimiter();
    private final Map<PrintWriter, String> clientSessions = new ConcurrentHashMap<>();
    private final ExecutorService sessionStore = Executors.newSingleThreadExecutor();
    private final Runnable saveSessionsTask = this::saveSessions;
    private final Runnable refreshSessionsTask = this::enforceClaudeConnection;
    private final Runnable refreshClaudeTask = this::enforceClaudeConnection;
    private final Runnable watchdogTask = this::watchWhisper;
    private int stalls;
    private boolean callGuard = true;
    private boolean callActiveApplied;
    private volatile boolean ownCommunicationMode;
    private CallWatcher callWatcher;
    private String queuedSpeech;
    private long waitMs = DEFAULT_WAIT_MS;
    private AudioManager audioManager;
    private boolean audioRouteAuto = true;
    private volatile boolean communicationRouteTaken;
    private volatile boolean routeIsCar;
    private int captureRouteRetries;
    private long lastCaptureRestartAtMs;
    private boolean echoExperiment;
    private boolean microphoneSilent;
    private float lastRmsDb;
    private long digitalSilenceSinceMs;
    private final CarInputRule carInputRule = new CarInputRule();
    // Not saved: after the car microphone stayed silent, the phone's microphone and loudspeaker are used until the car
    // is gone (no hands-free device) or the user sets config audio again.
    private boolean carFallback;
    private long carReleasedUntilMs;
    private String lastPlaybackUsages = "";
    private long speechEndedAtMs;
    private CarLinkCheck carLinkCheck;
    private long lastCarCheckAtMs;
    private long lastRmsMoveAtMs;
    private final Runnable routeAndMicrophoneCheckTask = this::checkRouteAndMicrophone;
    // Evidence only: which kinds of sound play (a navigation prompt, media) while the car route is held. Without extra
    // permissions Android gives the usage of each player but not which app it belongs to; PC Phone's own players count.
    private final AudioManager.AudioPlaybackCallback playbackCallback = new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configurations) {
            logPlaybackUsages(configurations);
        }
    };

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
        ViewBlend.load(this);
        AppLog.info("voice service received action=" + (action == null ? "start" : action));
        if (ACTION_STOP.equals(action)) {
            AppLog.info("voice service is about to stop: Exit button");
            stopSelf();
            return START_NOT_STICKY;
        }
        startInForeground();
        running = true;
        if (!started) {
            started = true;
            DrawingBoard.shared.listen((target, reason) -> broadcast(event("draw_cleared").put("target", target.code).put("reason", reason)));
            VisionMode.shared.start(this);
            NpcStage.shared.start(this);
            NpcAnimCommand.broadcaster = this::broadcastRaw;
            SharedPreferences settings = getSharedPreferences(SETTINGS, MODE_PRIVATE);
            waitMs = settings.getLong(WAIT_KEY, DEFAULT_WAIT_MS);
            cameraFrames.setIntervalSource(CameraSource.forInterval(settings.getString(CAMERA_SOURCE_KEY, CameraSource.INTERVAL_DEFAULT.code())));
            cameraFrames.setIntervalSeconds(settings.getInt(CAMERA_INTERVAL_KEY, CameraInterval.DEFAULT_S));
            cameraFrames.continueNumbering();
            loadSessions();
            ChatModelFiles.clearUploads(this);
            registerReceiver(cameraModeReceiver, new IntentFilter(ACTION_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
            cameraReceiverRegistered = true;
            audioRouteAuto = settings.getBoolean(AUDIO_ROUTE_AUTO_KEY, true);
            bargeInNow = settings.getBoolean(BARGE_IN_KEY, false);
            richTextNow = settings.getBoolean(RICH_TEXT_KEY, true);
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
            createTextToSpeech();
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler);
            audioManager.registerAudioPlaybackCallback(playbackCallback, mainHandler);
            refreshAudioRoute();
            mainHandler.postDelayed(routeAndMicrophoneCheckTask, ROUTE_CHECK_MS);
            startServer();
            requestListening();
            publishPanelVisibility(true);
        }
        if (ACTION_CONFIG.equals(action) && intent.hasExtra(EXTRA_CONFIG_LINE)) {
            handleCommand(intent.getStringExtra(EXTRA_CONFIG_LINE));
        }
        if (ACTION_SEND_TYPED.equals(action)) {
            sendTypedTurn(intent.getStringExtra(EXTRA_SESSION_ID), String.valueOf(intent.getStringExtra(EXTRA_TEXT)).trim(),
                intent.getLongExtra(EXTRA_THREAD, SessionDirectory.MAIN_CHAT));
        }
        if (ACTION_SEND_NPC_PROMPT.equals(action)) {
            refreshSessions();
            long now = System.currentTimeMillis();
            String target = sessions.figurePromptTarget(intent.getStringExtra(EXTRA_NPC_MODEL), now);
            String text = String.valueOf(intent.getStringExtra(EXTRA_TEXT)).trim();
            NpcPromptReply reply = npcPromptReply;
            npcPromptReply = null;
            boolean taken = target != null && !text.isEmpty();
            String message = "Not sent: no conversation to send it to. Select one in the chat menu.";
            if (taken) {
                message = sessions.green(target, now) ? "Sent to " + sessions.nameOf(target)
                    : sessions.nameOf(target) + " is offline: it gets this when it connects again";
                sendTypedTurn(target, npcPromptTag(intent.getStringExtra(EXTRA_NPC_VIEW)) + text, SessionDirectory.MAIN_CHAT);
            } else {
                AppLog.info("npc prompt not sent: no session showed this figure, none selected");
            }
            if (reply != null) {
                reply.answer(taken, message);
            }
        }
        if (ACTION_PICK_OFFLINE.equals(action)) {
            sessions.pickOffline(intent.getStringExtra(EXTRA_SESSION_ID));
            publishSessions();
        }
        if (ACTION_DELETE_MESSAGE.equals(action) || ACTION_DELETE_MESSAGES.equals(action)) {
            deleteForUser(intent.getStringExtra(EXTRA_SESSION_ID), ACTION_DELETE_MESSAGES.equals(action)
                ? intent.getLongArrayExtra(EXTRA_MESSAGE_IDS) : new long[] {intent.getLongExtra(EXTRA_MESSAGE_ID, 0)});
        }
        if (ACTION_CLEAR_CHATS.equals(action)) {
            sessions.clearHistory(System.currentTimeMillis());
            publishSessions();
            AppLog.info("chat history cleared by the user");
        }
        if (ACTION_RENAME_CONVERSATION.equals(action)) {
            renameForUser(intent.getStringExtra(EXTRA_SESSION_ID), intent.getStringExtra(EXTRA_NAME));
        }
        if (ACTION_DELETE_CONVERSATION.equals(action)) {
            deleteConversationForUser(intent.getStringExtra(EXTRA_SESSION_ID));
        }
        if (ACTION_NEW_CONVERSATION.equals(action)) {
            startDetachedForUser(intent.getStringExtra(EXTRA_SESSION_ID), intent.getStringExtra(EXTRA_NAME),
                intent.getBooleanExtra(EXTRA_SUGGESTED, false));
        }
        if (ACTION_LINK_CONVERSATION.equals(action)) {
            linkForUser(intent.getStringExtra(EXTRA_SESSION_ID), intent.getStringExtra(EXTRA_TAB_ID));
        }
        handleAction(action);
        return START_STICKY;
    }

    private void handleAction(String action) {
        if (ACTION_TOGGLE_MICROPHONE.equals(action)) {
            toggleMicrophoneAndRoute();
        } else if (ACTION_TOGGLE_MUTE.equals(action)) {
            toggleMute(true);
        } else if (ACTION_TOGGLE_SOUND.equals(action)) {
            setSound(!soundOn, "switched on the floating panel");
        } else if (ACTION_SNAPSHOT.equals(action)) {
            cameraFrames.takeSnapshot();
        } else if (ACTION_TOGGLE_VISION.equals(action)) {
            reportVisionRefusal(VisionMode.shared.setOn(!VisionMode.shared.on(), "switched on the floating panel"));
        } else if (ACTION_TOGGLE_TRANSLATION.equals(action)) {
            reportVisionRefusal(VisionMode.shared.setTranslation(!VisionMode.shared.translationOn(), "switched on the floating panel"));
        } else if (ACTION_TOGGLE_CAPTIONS.equals(action)) {
            toggleCaptions();
        } else if (ACTION_DIAGNOSE_TAP.equals(action)) {
            requestDiagnose();
        }
    }

    private void reportVisionRefusal(String refusal) {
        if (refusal != null) {
            reportCameraError(refusal);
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
        DrawingBoard.shared.listen(null);
        VisionMode.shared.setOn(false, "the app quits");
        VisionMode.shared.clear("the app quits");
        NpcStage.shared.clear("the app quits");
        captionsNow = false;
        if (audioManager != null) {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            audioManager.unregisterAudioPlaybackCallback(playbackCallback);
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
        if (phoneSpeakerVoice != null) {
            phoneSpeakerVoice.stop();
        }
        if (textToSpeech != null) {
            textToSpeech.shutdown();
        }
        writer.shutdownNow();
        mainHandler.removeCallbacks(saveSessionsTask);
        saveSessions();
        sessionStore.shutdown();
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
        AlertNotifier.dropOldChannel(this);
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

    private void createTextToSpeech() {
        textToSpeech = new AndroidSpeechSynthesizer(this, new SpeechEndListener());
        phoneSpeakerVoice = new PhoneSpeakerVoice(this, mainHandler, new PhoneVoiceEvents());
    }

    private boolean wantsToListen() {
        return ListeningRule.wantsToListen(userMuted, paused, callActive());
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
        beginWhisperListening();
    }

    private void stopListeningNow() {
        listening = false;
        userSpeaking = false;
        whisperListening.stop();
    }

    private void stopListeningKeepingSpeech() {
        listening = false;
        userSpeaking = false;
        whisperListening.stopKeepingSpeech();
    }

    private String carRouteBlockedBy() {
        return carFallback ? EngineRouteRule.BLOCKED_BY_SILENT_CAR_MICROPHONE : EngineRouteRule.carBlockedBy(audioRouteAuto);
    }

    private void beginWhisperListening() {
        listening = true;
        whisperListening.start();
        mainHandler.removeCallbacks(watchdogTask);
        mainHandler.postDelayed(watchdogTask, WATCHDOG_MS);
        broadcast(event("state"));
    }

    private void watchWhisper() {
        mainHandler.removeCallbacks(watchdogTask);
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
        publishPanelState();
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
        boolean wanted = !paused;
        if (captionsOn && rejectedBecause == null) {
            showCaption(text);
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
        AtomicReference<String> sessionId = new AtomicReference<>(SessionDirectory.UNNAMED);
        AtomicReference<String> sessionName = new AtomicReference<>(SessionDirectory.UNNAMED);
        AtomicBoolean explicitName = new AtomicBoolean();
        AtomicBoolean sessionOpened = new AtomicBoolean();
        AtomicReference<PrintWriter> visionListener = new AtomicReference<>();
        ModelUpload models = new ModelUpload(ChatModelFiles.uploadFolder(this));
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
            clientSessions.put(out, SessionDirectory.UNNAMED);
            AppLog.debug("client connected, clients=" + clients.size());
            mainHandler.post(() -> broadcast(event("state")));
            ImageUpload upload = new ImageUpload();
            String line = reader.readLine();
            while (line != null) {
                String command = line;
                if (ImageUpload.handles(command)) {
                    upload.accept(command);
                    line = reader.readLine();
                    continue;
                }
                if (ModelUpload.handles(command)) {
                    models.accept(command);
                    line = reader.readLine();
                    continue;
                }
                if (!AppLogCommand.handles(command.trim())) {
                    AppLog.info("received command: " + LoggableCommand.describe(command));
                }
                if (command.trim().startsWith("hello ")) {
                    String[] parts = command.trim().split(" ", 4);
                    String id = parts.length > 1 ? parts[1] : SessionDirectory.UNNAMED;
                    sessionId.set(id);
                    explicitName.set(parts.length > 2 && parts[2].equals("1"));
                    sessionName.set(parts.length > 3 ? parts[3] : SessionDirectory.defaultName(null, id));
                    clientSessions.put(out, id);
                    line = reader.readLine();
                    continue;
                }
                if (command.trim().equals("subscribe") && subscribed.compareAndSet(false, true)) {
                    if (!SessionDirectory.UNNAMED.equals(sessionId.get()) && sessionOpened.compareAndSet(false, true)) {
                        String id = sessionId.get();
                        String name = sessionName.get();
                        boolean explicit = explicitName.get();
                        mainHandler.post(() -> sessionConnectionOpened(id, name, explicit));
                    }
                    mainHandler.post(() -> changeSubscribers(1));
                }
                String sid = sessionId.get();
                mainHandler.post(() -> sessionSeen(sid));
                if (command.trim().startsWith("edit ")) {
                    String[] parts = command.trim().split(" ", 3);
                    RichSay rich = RichSay.decode(parts.length > 2 ? parts[2] : "");
                    boolean views = ChatImages.hasViews(rich.text);
                    ImageUpload.Taken taken = upload.take(views);
                    ModelUpload.Taken model = models.take(views);
                    String problem = taken.problem != null ? taken.problem : model.problem;
                    if (problem != null) {
                        model.discard();
                        sendTo(out, event("error").put("where", "edit").put("message", problem).json);
                    } else {
                        Map<String, byte[]> images = imagesByHash(taken.images);
                        String text = ChatModels.withStoredNames(ChatImages.withStoredNames(rich.text, new ArrayList<>(images.keySet())), model.hashes());
                        mainHandler.post(() -> editFrom(out, sid, parts[1], text, rich.plain, images, model.models));
                    }
                } else if (command.trim().startsWith("say-rich ")) {
                    RichSay rich = RichSay.decode(command.trim().substring("say-rich ".length()));
                    boolean views = ChatImages.hasViews(rich.text);
                    ImageUpload.Taken taken = upload.take(views);
                    ModelUpload.Taken model = models.take(views);
                    String problem = taken.problem != null ? taken.problem : model.problem;
                    if (problem != null) {
                        model.discard();
                        sendTo(out, event("error").put("where", "say").put("message", problem).json);
                    } else {
                        Map<String, byte[]> images = imagesByHash(taken.images);
                        String text = ChatModels.withStoredNames(ChatImages.withStoredNames(rich.text, new ArrayList<>(images.keySet())), model.hashes());
                        mainHandler.post(() -> sayFrom(out, sid, text, !rich.plain, rich.spoken, rich.thread, images, model.models));
                    }
                } else if (command.trim().startsWith("say ")) {
                    upload.take(false);
                    models.take(false);
                    String text = command.trim().substring(4);
                    mainHandler.post(() -> sayFrom(out, sid, text, false, "", SessionDirectory.MAIN_CHAT, Collections.emptyMap(), Collections.emptyList()));
                } else if (command.trim().equals("received")) {
                    mainHandler.post(() -> {
                        sessions.markBusy(sid, System.currentTimeMillis());
                        publishSessions();
                        handleCommand("received");
                    });
                } else if (command.trim().equals("idle")) {
                    mainHandler.post(() -> {
                        sessions.clearBusy(sid);
                        publishSessions();
                    });
                } else if (command.trim().equals("sessions")) {
                    mainHandler.post(() -> sendTo(out, sessionsJson()));
                } else if (command.trim().equals("take")) {
                    mainHandler.post(() -> sendUnreadPhrasesTo(out));
                } else if (command.trim().equals("photo") || command.trim().startsWith("photo ")) {
                    String argument = command.trim().substring("photo".length());
                    mainHandler.post(() -> new PhotoCommand(json -> sendTo(out, json)).run(argument));
                } else if (AppLogCommand.handles(command.trim())) {
                    new AppLogCommand(json -> sendTo(out, json)).run(command.trim());
                } else if (SoundSampleCommand.handles(command.trim())) {
                    new SoundSampleCommand(whisperListening, json -> sendTo(out, json)).run(command.trim());
                } else if (NotifyCommand.handles(command.trim())) {
                    String notifyLine = command.trim();
                    mainHandler.post(() -> notifyFrom(out, sid, notifyLine));
                } else if (JobCommand.handles(command.trim())) {
                    new JobCommand(this, json -> sendTo(out, json)).run(command.trim());
                } else if (SavedPicturesCommand.handles(command.trim())) {
                    new SavedPicturesCommand(this, json -> sendTo(out, json)).run(command.trim());
                } else if (command.trim().equals("vision-listen")) {
                    if (SessionDirectory.UNNAMED.equals(sid)) {
                        sendTo(out, event("error").put("where", "vision-listen").put("message", "run it inside a Claude session").json);
                    } else if (visionListener.compareAndSet(null, out)) {
                        mainHandler.post(() -> VisionMode.shared.listenerOpened(out, sid, json -> sendTo(out, json), sessions.selected()));
                    }
                } else if (VisionCommand.handles(command.trim())) {
                    String visionLine = command.trim();
                    mainHandler.post(() -> new VisionCommand(json -> sendTo(out, json)).run(visionLine));
                } else if (NpcAnimCommand.handles(command.trim())) {
                    String animLine = command.trim();
                    mainHandler.post(() -> new NpcAnimCommand(this, json -> sendTo(out, json)).run(animLine));
                } else if (NpcCommand.handles(command.trim())) {
                    String npcLine = command.trim();
                    mainHandler.post(() -> new NpcCommand(this, json -> sendTo(out, json)).run(npcLine));
                } else if (ArProbeCommand.handles(command.trim())) {
                    String probeLine = command.trim();
                    mainHandler.post(() -> new ArProbeCommand(this, json -> sendTo(out, json)).run(probeLine));
                } else if (DrawCommand.handles(command.trim())) {
                    String drawLine = command.trim();
                    mainHandler.post(() -> new DrawCommand(json -> sendTo(out, json)).run(drawLine));
                } else if (command.trim().startsWith("ack ")) {
                    mainHandler.post(() -> acknowledgePhrasesUpTo(sid, command.trim().substring("ack ".length())));
                } else {
                    mainHandler.post(() -> handleCommand(command));
                }
                line = reader.readLine();
            }
            clients.remove(out);
            clientSessions.remove(out);
            AppLog.debug("client disconnected, clients=" + clients.size());
        } catch (IOException e) {
            clients.removeIf(client -> client.checkError());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            models.discard();
            clientSessions.keySet().removeIf(client -> !clients.contains(client));
            if (subscribed.get()) {
                mainHandler.post(() -> changeSubscribers(-1));
            }
            PrintWriter listener = visionListener.get();
            if (listener != null) {
                mainHandler.post(() -> VisionMode.shared.listenerClosed(listener, sessions.selected()));
            }
            if (sessionOpened.get()) {
                String closedId = sessionId.get();
                mainHandler.post(() -> sessionConnectionClosed(closedId));
            }
        }
    }

    private void changeSubscribers(int change) {
        subscriberCount += change;
        markClaudeSeen();
        refreshAudioRoute();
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
        return (subscriberCount > 0 || recentlySeen) && sessions.selectedReachable(System.currentTimeMillis());
    }

    // A reply is spoken only while the sound switch is on and the selected conversation is connected; it always
    // appears as text in the chat as well. The microphone does not take part.
    private boolean voiceCallOn() {
        return soundOn && claudeConnected();
    }

    private void setSound(boolean on, String why) {
        if (on == soundOn) {
            return;
        }
        soundOn = on;
        AppLog.info("sound " + (on ? "on" : "off") + ": " + why);
        if (!on && (speaking || queuedSpeech != null)) {
            stopSpeaking();
        }
        refreshAudioRoute();
        publishPanelState();
        broadcast(event("sound").put("on", soundOn));
    }

    // The microphone switch is the app's own state, shown both in the conversation page's list and on the floating
    // panel (userMuted). It works without an AI: what is said then waits in the queue. A switch to another
    // conversation turns it off.
    private void setMicrophone(boolean on, String why) {
        setMicrophone(on, why, false);
    }

    private void setMicrophone(boolean on, String why, boolean byUser) {
        if (on == !userMuted) {
            return;
        }
        AppLog.info("microphone " + (on ? "on" : "off") + ": " + why);
        if (!on && !byUser) {
            mainHandler.removeCallbacks(sendPendingPhraseTask);
            pendingPhrase.setLength(0);
        }
        toggleMute(byUser);
        refreshAudioRoute();
        publishSessions();
    }

    private boolean claudeConnected() {
        return !paused && claudeAttached();
    }

    private void sessionConnectionOpened(String id, String name, boolean explicitName) {
        sessions.connectionOpened(id, name, explicitName, System.currentTimeMillis());
        AppLog.info("session connected id=" + id);
        refreshSessions();
        refreshAudioRoute();
        requestListening();
    }

    private void sessionConnectionClosed(String id) {
        sessions.connectionClosed(id, System.currentTimeMillis());
        AppLog.info("session connection closed id=" + id);
        enforceClaudeConnection();
    }

    private void sessionSeen(String id) {
        if (!sessions.known(id)) {
            return;
        }
        sessions.seen(id, System.currentTimeMillis());
        mainHandler.removeCallbacks(refreshSessionsTask);
        mainHandler.postDelayed(refreshSessionsTask, CLAUDE_LEASE_MS + 100);
    }

    private void refreshSessions() {
        String dropped = sessions.refreshSelection(System.currentTimeMillis());
        if (dropped != null) {
            requeueWaitingTurns(phrase -> dropped.equals(phrase.sessionId));
            AppLog.info("selected session went grey: its waiting turns are queued for it id=" + dropped);
        }
        publishSessions();
    }

    // One call at a time, owned by the selected conversation: switching ends the previous one completely (its
    // unfinished and waiting turns, the microphone and the car call) before the new conversation's call starts.
    private void closeCallOf(String sessionId) {
        AppLog.info("conversation switched: the call of the previous one is closed id=" + sessionId);
        setMicrophone(false, "switched to another conversation");
        mainHandler.removeCallbacks(sendPendingPhraseTask);
        pendingPhrase.setLength(0);
        unreadPhrases.removeIf(phrase -> sessionId.equals(phrase.sessionId));
        if (speaking || queuedSpeech != null) {
            stopSpeaking();
        }
        if (listening) {
            stopListeningNow();
        }
        giveBackAudioRoute();
    }

    // A typed turn goes the same way as a spoken one, to the selected conversation only, and is marked typed. The
    // microphone being muted or paused does not stop it; a grey or missing selection does.
    // Claude switches the lens only when the user asks; the app applies it exactly as the lens button does.
    private void cameraLens(String name) {
        CameraService camera = CameraService.current;
        if (name.isEmpty()) {
            broadcast(event("camera_lens").put("lens", camera == null ? "" : CameraService.lens.plainName()));
            return;
        }
        CameraLens wanted = CameraLens.named(name);
        if (wanted == null) {
            broadcast(event("error").put("where", "camera lens").put("message", "say wide, ultrawide or tele"));
            return;
        }
        if (camera == null) {
            broadcast(event("error").put("where", "camera lens").put("message", "the camera is off: the user switches it on"));
            return;
        }
        AppLog.info("camera lens asked by Claude: " + wanted.label);
        camera.switchLens(wanted);
        broadcast(event("camera_lens").put("lens", wanted.plainName()));
    }

    // Only the conversation page sends here, naming the conversation it shows. A turn typed in a thread reaches Claude
    // as [typed] [thread:ID] text, ID being the thread's first message. Without a connected AI the turn is queued.
    private void sendTypedTurn(String target, String text, long threadOf) {
        refreshSessions();
        long now = System.currentTimeMillis();
        if (SessionDirectory.OFFLINE_NOTES.equals(target)) {
            sessions.ensureOfflineNotes(now);
        }
        if (text.isEmpty() || !sessions.known(target)) {
            broadcast(event("error").put("where", "chat-send").put("message", "no such conversation"));
            return;
        }
        String problem = threadOf == SessionDirectory.MAIN_CHAT ? null : sessions.threadProblem(target, threadOf);
        if (problem != null) {
            broadcast(event("error").put("where", "chat-thread").put("message", problem));
            return;
        }
        if (!deliversNow(target, now)) {
            queueTurn(target, text, true, threadOf);
            return;
        }
        String thread = threadOf == SessionDirectory.MAIN_CHAT ? "" : "[thread:" + threadOf + "] ";
        long id = rememberUnreadPhrase("[typed] " + thread + text, target);
        sessions.addMessage(target, SessionDirectory.FROM_USER, text, true, id, false, false, threadOf, now);
        publishSessions();
        AppLog.info("typed turn handed to session id=" + target + (thread.isEmpty() ? "" : " in thread " + threadOf)
            + " (" + text.length() + " chars)");
        JSONObjectBuilder phrase = event("phrase").put("text", text).put("id", id).put("typed", true);
        if (threadOf != SessionDirectory.MAIN_CHAT) {
            phrase.put("thread", threadOf);
        }
        broadcastTo(phrase, target);
    }

    // A connected tab with nothing queued gets the turn at once; otherwise it queues behind the earlier ones.
    private boolean deliversNow(String target, long now) {
        return sessions.green(target, now) && sessions.queuedCount(target) == 0;
    }

    private void queueTurn(String target, String text, boolean typed, long threadOf) {
        long now = System.currentTimeMillis();
        if (SessionDirectory.detached(target)) {
            if (SessionDirectory.OFFLINE_NOTES.equals(target)) {
                sessions.addOfflineNote(text, typed, threadOf, now);
            } else {
                sessions.addNote(target, text, typed, threadOf, now);
            }
            AppLog.info((typed ? "typed" : "spoken") + " turn kept in detached conversation id=" + target + ", never sent ("
                + text.length() + " chars)");
            publishSessions();
            saveSessionsNow();
            return;
        }
        long id = nextPhraseId++;
        if (sessions.addQueued(target, text, typed, id, threadOf, now) <= 0) {
            broadcast(event("error").put("where", "queue").put("message", "no such conversation"));
            return;
        }
        AppLog.info((typed ? "typed" : "spoken") + " turn queued for session id=" + target + " (" + text.length() + " chars)");
        publishSessions();
        saveSessionsNow();
        if (sessions.green(target, now)) {
            offerQueued(target);
        }
    }

    // A listen of the tab that is already reading gets the queued turns it was not offered yet (a take gets them all).
    private void offerQueued(String sessionId) {
        for (SessionDirectory.Message message : queuedDelivery.offer(sessions.queued(sessionId), false)) {
            broadcastTo(queuedPhrase(message), sessionId);
        }
    }

    private JSONObjectBuilder queuedPhrase(SessionDirectory.Message message) {
        JSONObjectBuilder phrase = event("phrase").put("text", message.text).put("id", message.phraseId)
            .put("queued_at", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(message.atMs)));
        if (message.typed) {
            phrase.put("typed", true);
        }
        if (message.inThread()) {
            phrase.put("thread", message.threadOf);
        }
        return phrase;
    }

    // Turns handed over but not acknowledged wait in the queue again, for the tab they were meant for.
    private void requeueWaitingTurns(java.util.function.Predicate<UnreadPhrase> which) {
        boolean queued = false;
        for (UnreadPhrase phrase : unreadPhrases) {
            if (which.test(phrase)) {
                queued |= sessions.requeue(phrase.sessionId, phrase.id);
            }
        }
        unreadPhrases.removeIf(which);
        if (queued) {
            publishSessions();
            saveSessionsNow();
        }
    }

    // Only the user's Execute brings a scheduled job here. It goes to the session the job names, selected or not, as a
    // typed turn marked [scheduled job], and shows in that session's chat; an offline session gets nothing.
    private void deliverScheduledJob(String occurrenceText) {
        long occurrenceId;
        try {
            occurrenceId = Long.parseLong(occurrenceText);
        } catch (NumberFormatException e) {
            return;
        }
        JobAgenda.load(this, store -> {
            Occurrence occurrence = store.occurrence(occurrenceId);
            return occurrence == null || !occurrence.status.open() ? null : store.job(occurrence.jobId);
        }, job -> {
            if (job == null) {
                return;
            }
            refreshSessions();
            long now = System.currentTimeMillis();
            String target = sessions.greenIdNamed(job.targetSession, now);
            if (target == null) {
                AppLog.info("scheduled job not delivered: its session is not connected, occurrence=" + occurrenceId);
                JobAgenda.reportDelivery(this, occurrenceId, false, job.targetSession);
                return;
            }
            String text = job.delivered();
            long id = rememberUnreadPhrase("[typed] " + text, target);
            sessions.addMessage(target, SessionDirectory.FROM_USER, text, true, id, false, now);
            publishSessions();
            AppLog.info("scheduled job handed to session id=" + target + " (" + text.length() + " chars)");
            broadcastTo(event("phrase").put("text", text).put("id", id).put("typed", true), target);
            JobAgenda.act(this, occurrenceId, OccurrenceStatus.EXECUTED, 0);
            JobAgenda.reportDelivery(this, occurrenceId, true, job.targetSession);
        });
    }

    // The new message's id goes back first (said), so Claude can edit it or answer in its thread later.
    private void sayFrom(PrintWriter out, String sessionId, String text, boolean markdown, String spoken, long threadOf,
                         Map<String, byte[]> images, List<ModelUpload.Model> models) {
        long now = System.currentTimeMillis();
        refreshSessions();
        String problem = threadOf == SessionDirectory.MAIN_CHAT ? null : sessions.threadProblem(sessionId, threadOf);
        if (problem != null) {
            sendTo(out, event("error").put("where", "say").put("message", problem).json);
            new ModelUpload.Taken(models, null).discard();
            return;
        }
        boolean selected = sessions.maySpeak(sessionId);
        boolean spokenNow = selected && voiceCallOn();
        storeImages(images);
        storeModels(models);
        long id = sessions.addMessage(sessionId, SessionDirectory.FROM_CLAUDE, text, false, -1, spokenNow, markdown, threadOf, now);
        publishSessions();
        if (id > 0) {
            sendTo(out, event("said").put("id", id).json);
        }
        if (!selected) {
            sendTo(out, event("not_spoken").put("reason", "not_selected").json);
            return;
        }
        markClaudeSeen();
        if (!spokenNow) {
            sendTo(out, event("not_spoken").put("reason", "sound_off").json);
            return;
        }
        speak(!spoken.isEmpty() ? spoken : markdown ? SpokenText.of(text) : text);
    }

    // pcphone notify: a nudge from an AI to the user, kept in that session's chat too and spoken while a voice call is
    // on. Only a tap on it acts, and only to show the conversation.
    private void notifyFrom(PrintWriter out, String callerId, String line) {
        NotifyRequest request;
        try {
            request = NotifyCommand.decode(line);
        } catch (IllegalArgumentException e) {
            sendTo(out, notifyRefused(e.getMessage()));
            return;
        }
        refreshSessions();
        long now = System.currentTimeMillis();
        String target = request.session.isEmpty() ? callerId : sessions.idNamed(request.session, now);
        if (target == null || !sessions.known(target)) {
            sendTo(out, notifyRefused(request.session.isEmpty()
                ? "no conversation: run it inside a Claude session that listens, or give --session NAME"
                : "no session named " + request.session + ", see pcphone sessions"));
            return;
        }
        String name = sessions.nameOf(target);
        String tag = AlertNotifier.tagOf(target, request.key());
        if (request.clear != null) {
            boolean cleared = AlertNotifier.clear(this, tag);
            alertLimiter.forget(target, request.key());
            sendTo(out, event("notify").put("ok", true).put("op", "clear").put("cleared", cleared).json);
            return;
        }
        String blocked = AlertNotifier.blocked(this);
        if (blocked != null) {
            sendTo(out, notifyRefused(blocked));
            return;
        }
        AlertLimiter.Decision decision = alertLimiter.decide(target, request.key(), request.content(),
            AlertNotifier.shown(this, tag), now);
        if (decision.kind == AlertLimiter.Kind.REFUSED) {
            AppLog.info("alert from " + name + " refused: rate limit");
            sendTo(out, notifyRefused(decision.problem));
            return;
        }
        if (decision.kind == AlertLimiter.Kind.UNCHANGED) {
            sendTo(out, event("notify").put("ok", true).put("op", "show").put("unchanged", true).put("tag", request.key()).json);
            return;
        }
        AlertNotifier.show(this, target, name, request);
        long chatId = sessions.addAlert(target, request.chatNote(), now);
        publishSessions();
        boolean spoken = voiceCallOn() && !userMuted;
        if (spoken) {
            speak(request.spokenFrom(name));
        }
        AppLog.info("alert from " + name + " shown" + (spoken ? " and spoken" : ""));
        sendTo(out, event("notify").put("ok", true).put("op", "show").put("session", name).put("tag", request.key())
            .put("chat_id", chatId).put("spoken", spoken).json);
    }

    private JSONObject notifyRefused(String message) {
        return event("notify").put("ok", false).put("message", message).json;
    }

    // Replaces the text of one of Claude's own messages in place; nothing is spoken.
    private void editFrom(PrintWriter out, String sessionId, String idText, String newText, boolean plain, Map<String, byte[]> images,
                          List<ModelUpload.Model> models) {
        long id;
        try {
            id = Long.parseLong(idText.trim());
        } catch (NumberFormatException e) {
            sendTo(out, event("error").put("where", "edit").put("message", "give the message id that pcphone say printed").json);
            new ModelUpload.Taken(models, null).discard();
            return;
        }
        if (newText.trim().isEmpty()) {
            sendTo(out, event("error").put("where", "edit").put("message", "the new text is empty").json);
            new ModelUpload.Taken(models, null).discard();
            return;
        }
        storeImages(images);
        storeModels(models);
        SessionDirectory.EditResult result = sessions.edit(sessionId, id, newText, !plain, System.currentTimeMillis());
        AppLog.info("message edit id=" + id + ": " + result);
        if (result == SessionDirectory.EditResult.EDITED) {
            publishSessions();
        }
        if (result == SessionDirectory.EditResult.EDITED || result == SessionDirectory.EditResult.UNCHANGED) {
            sendTo(out, event("edited").put("id", id).put("changed", result == SessionDirectory.EditResult.EDITED).json);
            return;
        }
        sendTo(out, event("error").put("where", "edit").put("message", editRefusal(result, id)).json);
    }

    // Reached only by the conversation page's Delete or its confirmed trash (this service is not exported), never by a socket command.
    private void deleteForUser(String sessionId, long[] messageIds) {
        if (messageIds == null) {
            return;
        }
        int deleted = 0;
        for (long messageId : messageIds) {
            long undelivered = sessions.undeliveredPhrase(sessionId, messageId);
            SessionDirectory.DeleteResult result = sessions.deleteByUser(sessionId, messageId, System.currentTimeMillis());
            if (messageIds.length == 1) {
                AppLog.info("message delete by the user id=" + messageId + ": " + result);
            }
            if (result != SessionDirectory.DeleteResult.DELETED) {
                continue;
            }
            deleted++;
            if (undelivered >= 0) {
                unreadPhrases.removeIf(phrase -> phrase.id == undelivered && phrase.forSession(sessionId));
            }
        }
        if (messageIds.length != 1) {
            AppLog.info("messages delete by the user: " + deleted + " of " + messageIds.length + " deleted");
        }
        if (deleted > 0) {
            publishSessions();
        }
    }

    // Reached only by the menu's Rename (this service is not exported), never by a socket command.
    private void renameForUser(String sessionId, String wanted) {
        String name = sessions.renameByUser(sessionId, wanted);
        AppLog.info("conversation renamed by the user id=" + sessionId + (name == null ? ": no such conversation" : ""));
        if (name == null) {
            return;
        }
        publishSessions();
        broadcastTo(event("session_renamed").put("name", name).put("by", "user"), sessionId);
    }

    // Reached only by the menu's New conversation, never by a socket command.
    private void startDetachedForUser(String sessionId, String wanted, boolean acceptedSuggestion) {
        String name = sessions.startDetached(sessionId, wanted, acceptedSuggestion, System.currentTimeMillis());
        AppLog.info("new detached conversation by the user id=" + sessionId + (name == null ? ": refused" : ""));
        if (name == null) {
            return;
        }
        publishSessions();
        saveSessionsNow();
    }

    // Reached only by the menu's Link, never by a socket command. Earlier messages stay history; the tab is selected,
    // as a tap on its row would.
    private void linkForUser(String detachedId, String tabId) {
        long now = System.currentTimeMillis();
        refreshSessions();
        SessionDirectory.LinkResult result = sessions.linkByUser(detachedId, tabId, now);
        AppLog.info("conversation id=" + detachedId + " linked by the user to tab id=" + tabId + ": " + result);
        if (result != SessionDirectory.LinkResult.LINKED) {
            broadcast(event("error").put("where", "link").put("message", result.toString().toLowerCase(Locale.ROOT)));
            return;
        }
        publishSessions();
        saveSessionsNow();
        for (SessionDirectory.Session session : sessionsNow) {
            if (session.id.equals(tabId) && session.userNamed) {
                broadcastTo(event("session_renamed").put("name", session.name).put("by", "user"), tabId);
            }
        }
        handleCommand("select " + tabId);
    }

    // Reached only by the menu's Delete (this service is not exported), never by a socket command.
    private void deleteConversationForUser(String sessionId) {
        boolean wasSelected = sessionId != null && sessionId.equals(sessions.selected());
        SessionDirectory.ConversationDeleteResult result = sessions.deleteConversationByUser(sessionId, System.currentTimeMillis());
        AppLog.info("conversation delete by the user id=" + sessionId + ": " + result);
        if (result != SessionDirectory.ConversationDeleteResult.DELETED) {
            return;
        }
        unreadPhrases.removeIf(phrase -> sessionId.equals(phrase.sessionId));
        if (wasSelected) {
            setMicrophone(false, "the selected conversation was deleted");
        }
        publishSessions();
        mainHandler.removeCallbacks(saveSessionsTask);
        saveSessions();
    }

    private static String editRefusal(SessionDirectory.EditResult result, long id) {
        switch (result) {
            case DELETED:
                return "message " + id + " was deleted by the user; a deleted message cannot be edited";
            case NO_CONVERSATION:
                return "no conversation: run this inside the Claude session that wrote the message";
            case OTHER_CONVERSATION:
                return "message " + id + " belongs to another conversation; only the session that wrote it may edit it";
            case NOT_CLAUDES:
                return "message " + id + " is the user's; only Claude's own messages can be edited";
            default:
                return "no message " + id + " in this conversation";
        }
    }

    private String selectedSessionName() {
        String id = sessions.selected();
        if (id == null) {
            return "";
        }
        for (SessionDirectory.Session session : sessionsNow) {
            if (session.id.equals(id)) {
                return session.name;
            }
        }
        return id;
    }

    // Vision objects belong to the selected conversation: once another one is selected, or none (it went offline or
    // was deleted), the session has ended and they go.
    private void endVisionSessionIfSwitched() {
        String selected = sessions.selected();
        if (visionSessionId != null && !visionSessionId.equals(selected)) {
            VisionMode.shared.clear("the conversation changed");
            NpcStage.shared.clear("the conversation changed");
        }
        visionSessionId = selected;
    }

    private JSONObject sessionsJson() {
        JSONObjectBuilder builder = event("sessions");
        org.json.JSONArray list = new org.json.JSONArray();
        for (SessionDirectory.Session session : sessions.newestFirst(System.currentTimeMillis())) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", session.id).put("name", session.name).put("green", session.green)
                    .put("selected", session.selected).put("messages", session.messages.size())
                    .put("queued", sessions.queuedCount(session.id)).put("detached", SessionDirectory.detached(session.id));
            } catch (org.json.JSONException e) {
                continue;
            }
            list.put(item);
        }
        builder.put("sessions", list);
        return builder.json;
    }

    private JSONObject queuedPerConversation() {
        JSONObject counts = new JSONObject();
        for (SessionDirectory.Session session : sessionsNow) {
            int waiting = sessions.queuedCount(session.id);
            if (waiting > 0) {
                try {
                    counts.put(session.name + " (" + session.id + ")", waiting);
                } catch (JSONException e) {
                    continue;
                }
            }
        }
        return counts;
    }

    private void saveSessionsNow() {
        mainHandler.removeCallbacks(saveSessionsTask);
        saveSessions();
    }

    private void publishSessions() {
        endVisionSessionIfSwitched();
        offlineTargetNow = sessions.offlineTarget();
        VisionMode.shared.selectionChanged(sessions.selected());
        sessionsNow = Collections.unmodifiableList(sessions.newestFirst(System.currentTimeMillis()));
        sendBroadcast(new Intent(ACTION_SESSIONS_CHANGED).setPackage(getPackageName()));
        mainHandler.removeCallbacks(saveSessionsTask);
        mainHandler.postDelayed(saveSessionsTask, SESSIONS_SAVE_DELAY_MS);
    }

    // Hashed on the client's reader thread, not the main thread: up to ViewSet.MAX_BYTES per message.
    private static Map<String, byte[]> imagesByHash(List<byte[]> images) {
        Map<String, byte[]> byHash = new LinkedHashMap<>();
        for (byte[] image : images) {
            byHash.put(ChatImages.hash(image), image);
        }
        if (!byHash.isEmpty()) {
            AppLog.info("chat images received: " + images.size());
        }
        return byHash;
    }

    // Queued on the store's thread before the message that names them exists, so a later save's sweep never misses them.
    private void storeImages(Map<String, byte[]> images) {
        if (images.isEmpty()) {
            return;
        }
        File folder = ChatImageFiles.folder(this);
        sessionStore.execute(() -> ChatImageFiles.write(folder, images));
    }

    // As storeImages: moved into the image folder on the store's thread before the message that names them exists.
    private void storeModels(List<ModelUpload.Model> models) {
        if (models.isEmpty()) {
            return;
        }
        File folder = ChatImageFiles.folder(this);
        sessionStore.execute(() -> ChatModelFiles.place(folder, models));
        AppLog.info("chat 3D files received: " + models.size());
    }

    private void saveSessions() {
        String text = sessions.encode();
        Set<String> images = sessions.storedImages();
        File imageFolder = ChatImageFiles.folder(this);
        File target = new File(getFilesDir(), SESSIONS_FILE);
        File temporary = new File(getFilesDir(), SESSIONS_FILE + ".tmp");
        sessionStore.execute(() -> {
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                stream.write(text.getBytes(StandardCharsets.UTF_8));
                stream.getFD().sync();
            } catch (IOException e) {
                AppLog.info("conversations not saved: " + e.getMessage());
                return;
            }
            if (!temporary.renameTo(target)) {
                AppLog.info("conversations not saved: rename failed");
                return;
            }
            ChatImageFiles.sweep(imageFolder, images);
        });
    }

    private void loadSessions() {
        File file = new File(getFilesDir(), SESSIONS_FILE);
        if (file.exists()) {
            try {
                sessions = SessionDirectory.decode(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), CLAUDE_LEASE_MS);
                sessions.renumberQueued(() -> nextPhraseId++);
            } catch (IOException e) {
                AppLog.info("conversations not loaded: " + e.getMessage());
            }
        }
        publishSessions();
    }

    private void enforceClaudeConnection() {
        refreshSessions();
        refreshAudioRoute();
        publishPanelState();
        if (claudeAttached()) {
            return;
        }
        requeueWaitingTurns(phrase -> true);
    }

    // Off is the fallback when rich messages show wrongly: every message is then shown as its plain source text.
    private void setRichText(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "rich-text must be on or off"));
            return;
        }
        richTextNow = value.equals("on");
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(RICH_TEXT_KEY, richTextNow).apply();
        publishSessions();
        broadcast(event("state"));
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

    private boolean paneOn() {
        return captionsOn;
    }

    private void reopenMicrophoneForEchoSetting() {
        if (listening) {
            whisperListening.start();
        }
    }

    private void toggleCaptions() {
        sendPendingPhrase();
        captionsOn = !captionsOn;
        if (captionsOn) {
            requestListening();
        } else {
            enforceClaudeConnection();
        }
        broadcast(event("captions").put("on", captionsOn));
        publishPanelState();
        reopenMicrophoneForEchoSetting();
    }

    private void showCaption(String text) {
        Intent caption = new Intent(ACTION_CAPTION_TEXT).setPackage(getPackageName()).putExtra(EXTRA_TEXT, text);
        sendBroadcast(caption);
    }

    private void toggleMicrophoneAndRoute() {
        if (userMuted) {
            toggleMute(true);
        } else if (paused) {
            setPaused(false);
        } else {
            setPaused(true);
            toggleMute(true);
        }
    }

    private void toggleMute(boolean byUser) {
        userMuted = !userMuted;
        if (userMuted) {
            sendPendingPhrase();
            if (ListeningRule.keepsSpeechOnMute(byUser, paused)) {
                stopListeningKeepingSpeech();
            } else {
                stopListeningNow();
            }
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
        ScreenActionKind kind = ScreenActionKind.of(line);
        if (kind == ScreenActionKind.NEITHER) {
            new ScreenCommands(accessibility, this::broadcastRaw).run(line);
            return;
        }
        accessibility.screenActionStarted(kind);
        new ScreenCommands(accessibility, json -> {
            boolean screenshotTaken = "shot".equals(json.optString("command")) && json.optBoolean("ok");
            accessibility.screenActionFinished(kind, screenshotTaken);
            broadcastRaw(json);
        }).run(line);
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
        } else if (trimmed.startsWith("config echo ")) {
            setEchoExperiment(trimmed.substring("config echo ".length()).trim());
        } else if (trimmed.startsWith("config call-guard ")) {
            setCallGuard(trimmed.substring("config call-guard ".length()).trim());
        } else if (trimmed.startsWith("config rich-text ")) {
            setRichText(trimmed.substring("config rich-text ".length()).trim());
        } else if (trimmed.startsWith("config barge-in ")) {
            setBargeIn(trimmed.substring("config barge-in ".length()).trim());
        } else if (trimmed.startsWith("config echo-canceller ")) {
            String value = trimmed.substring("config echo-canceller ".length()).trim();
            mainHandler.post(() -> setEchoCanceller(value));
        } else if (trimmed.startsWith("config wait ")) {
            setWait(trimmed.substring("config wait ".length()));
        } else if (trimmed.startsWith("config camera-interval ")) {
            setCameraInterval(trimmed.substring("config camera-interval ".length()));
        } else if (trimmed.startsWith("config camera-source ")) {
            setCameraSource(trimmed.substring("config camera-source ".length()).trim());
        } else if (trimmed.startsWith("config ar-anchor ")) {
            setArAnchor(trimmed.substring("config ar-anchor ".length()).trim());
        } else if (trimmed.startsWith("config ar-gpu ")) {
            setArGpu(trimmed.substring("config ar-gpu ".length()).trim());
        } else if (trimmed.startsWith("config ar-occlusion ")) {
            setArOcclusion(trimmed.substring("config ar-occlusion ".length()).trim());
        } else if (trimmed.startsWith("config camera-steady ")) {
            setCameraSteady(trimmed.substring("config camera-steady ".length()).trim());
        } else if (trimmed.startsWith("config ar-steady ")) {
            setArSteady(trimmed.substring("config ar-steady ".length()).trim());
        } else if (trimmed.startsWith("config figure-builder ")) {
            setFigureBuilder(trimmed.substring("config figure-builder ".length()).trim());
        } else if (trimmed.startsWith("config " + NpcMeshSettings.PREFIX)) {
            setNpcMesh(trimmed.substring("config ".length()).trim());
        } else if (trimmed.startsWith("config npc-view-fade ")) {
            setViewFade(trimmed.substring("config npc-view-fade ".length()).trim());
        } else if (trimmed.startsWith("config figure-file-up ")) {
            setFigureFileUp(trimmed.substring("config figure-file-up ".length()).trim());
        } else if (trimmed.startsWith("config " + FigureTextureSettings.COMMAND + " ")) {
            setFigureTexture(trimmed.substring(("config " + FigureTextureSettings.COMMAND + " ").length()).trim());
        } else if (trimmed.startsWith("config depth-")) {
            setDepth(trimmed.substring("config depth-".length()).trim());
        } else if (trimmed.startsWith("config hull-")) {
            setHull(trimmed.substring("config hull-".length()).trim());
        } else if (trimmed.startsWith("config mesh-")) {
            setMesh(trimmed.substring("config mesh-".length()).trim());
        } else if (trimmed.startsWith("config debug-log ")) {
            setDebugLog(trimmed.substring("config debug-log ".length()).trim());
        } else if (trimmed.startsWith("config npc-")) {
            setNpcGround(trimmed.substring("config ".length()).trim());
        } else if (trimmed.startsWith("say ")) {
            mainHandler.post(this::markClaudeSeen);
            speak(trimmed.substring(4));
        } else if (trimmed.equals("camera lens") || trimmed.startsWith("camera lens ")) {
            cameraLens(trimmed.substring("camera lens".length()).trim());
        } else if (trimmed.startsWith("select ")) {
            String previous = sessions.selected();
            boolean found = sessions.select(trimmed.substring("select ".length()).trim());
            if (found && previous != null && !previous.equals(sessions.selected())) {
                closeCallOf(previous);
            }
            publishSessions();
            enforceClaudeConnection();
            refreshAudioRoute();
            requestListening();
            broadcast(event(found ? "session_selected" : "error").put("where", "select").put("selected_session", selectedSessionName()));
        } else if (trimmed.equals("sound on") || trimmed.equals("sound off")) {
            setSound(trimmed.endsWith("on"), "sound command");
        } else if (trimmed.equals("microphone on") || trimmed.equals("microphone off")) {
            setMicrophone(trimmed.endsWith("on"), "switched in the conversation page", true);
        } else if (trimmed.startsWith("job-deliver ")) {
            deliverScheduledJob(trimmed.substring("job-deliver ".length()).trim());
        } else if (trimmed.equals("clear-chats")) {
            broadcast(event("error").put("where", "clear-chats").put("message", ONLY_THE_USER_CLEARS));
        } else if (trimmed.equals("received")) {
            ackSerial++;
            sendBroadcast(new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName()));
            broadcast(event("received"));
        } else if (trimmed.equals("stop")) {
            stopSpeaking();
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
        endCarFallback("config audio " + value);
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(AUDIO_ROUTE_AUTO_KEY, audioRouteAuto).apply();
        refreshAudioRoute();
    }

    private void refreshAudioRoute() {
        if (callActive() || SystemClock.elapsedRealtime() < carReleasedUntilMs) {
            return;
        }
        if (carFallback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && findCommunicationDevice(true) == null) {
            endCarFallback("the car is gone");
        }
        // The car call link is open while the microphone is on (with or without an AI) or the sound is on for a
        // connected conversation: the car speakers are reachable only through it, so with sound on it is held.
        boolean voiceCallOn = !userMuted || (soundOn && claudeAttached()) || paneOn();
        boolean routeAuto = audioRouteAuto && !carFallback;
        boolean wanted = (routeAuto || echoExperiment) && !paused && voiceCallOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        boolean carAllowed = EngineRouteRule.mayUseCar(routeAuto);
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
            if (deadCarInput) {
                handleDeadCarInput(now);
            } else {
                stopListeningNow();
                requestListening();
            }
        }
        mainHandler.postDelayed(routeAndMicrophoneCheckTask, ROUTE_CHECK_MS);
    }

    private void checkCarLink(long now) {
        AudioDeviceInfo device = audioManager.getCommunicationDevice();
        boolean deviceIsCar = device != null && isHandsFreeType(device.getType());
        boolean modeHeld = audioManager.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        String link = deviceIsCar ? carLinkCheck.linkState(device.getAddress()) : "not_the_car";
        boolean inputLive = digitalSilenceSinceMs == 0 || now - digitalSilenceSinceMs < DEAD_CAR_INPUT_MS;
        boolean linkHealthy = EngineRouteRule.carLinkHealthy(deviceIsCar, modeHeld, link);
        boolean healthy = EngineRouteRule.carInputHealthy(linkHealthy, inputLive, listening && !paused);
        broadcast(event("car_check")
            .put("link", link)
            .put("device", device == null ? "none" : describe(device))
            .put("mode_held", modeHeld)
            .put("phone_microphone_muted", audioManager.isMicrophoneMute())
            .put("input", whisperListening.routedInput())
            .put("input_live", inputLive)
            .put("healthy", healthy));
        if (!linkHealthy) {
            giveBackAudioRoute();
            refreshAudioRoute();
            broadcast(event("route").put("state", "renegotiated").put("reason", link));
        } else if (!healthy) {
            handleDeadCarInput(now);
        }
    }

    // The car microphone gives only zeros: restart the recorder once, then release and retake the car link (what cured
    // it by hand), then fall back to the phone (CarInputRule).
    private void handleDeadCarInput(long now) {
        digitalSilenceSinceMs = 0;
        CarInputRule.Action action = carInputRule.onDeadInput(now);
        if (action == CarInputRule.Action.FALL_BACK_TO_PHONE) {
            fallBackToPhone();
            return;
        }
        stopListeningNow();
        if (action == CarInputRule.Action.RENEGOTIATE) {
            int attempt = carInputRule.renegotiationsInWindow();
            AppLog.info("route renegotiated reason=dead_car_input attempt=" + attempt);
            giveBackAudioRoute();
            carReleasedUntilMs = now + RENEGOTIATE_PAUSE_MS;
            mainHandler.postDelayed(() -> {
                if (!running) {
                    return;
                }
                refreshAudioRoute();
                keepCallModeWhileMuted();
                requestListening();
            }, RENEGOTIATE_PAUSE_MS);
            broadcast(event("route").put("state", "renegotiated").put("reason", "dead_car_input").put("attempt", attempt));
            return;
        }
        requestListening();
    }

    private void fallBackToPhone() {
        carFallback = true;
        AppLog.info("car microphone stays silent after " + carInputRule.renegotiationsInWindow()
            + " renegotiations: the phone's microphone and loudspeaker are used");
        stopListeningNow();
        giveBackAudioRoute();
        refreshAudioRoute();
        requestListening();
        broadcast(event("route").put("state", "phone_fallback").put("reason", "dead_car_input").put("message", CAR_SILENT_NOTE));
        String selected = sessions.selected();
        if (selected != null && sessions.addAlert(selected, "[PC Phone] " + CAR_SILENT_NOTE, System.currentTimeMillis()) > 0) {
            publishSessions();
        }
        if (soundOn) {
            speak(CAR_SILENT_NOTE);
        }
    }

    private void endCarFallback(String why) {
        carInputRule.inputLive();
        if (!carFallback) {
            return;
        }
        carFallback = false;
        AppLog.info("the car route may be used again: " + why);
        broadcast(event("route").put("state", "car_allowed_again").put("reason", why));
    }

    private void logPlaybackUsages(List<AudioPlaybackConfiguration> configurations) {
        if (!communicationRouteTaken || !routeIsCar) {
            lastPlaybackUsages = "";
            return;
        }
        TreeSet<String> usages = new TreeSet<>();
        for (AudioPlaybackConfiguration configuration : configurations) {
            AudioAttributes attributes = configuration.getAudioAttributes();
            if (attributes != null) {
                usages.add(usageName(attributes.getUsage()));
            }
        }
        String now = usages.isEmpty() ? "none" : String.join(",", usages);
        if (!now.equals(lastPlaybackUsages)) {
            lastPlaybackUsages = now;
            AppLog.info("playback while the car route is held: " + now);
            broadcast(event("playback").put("usages", now));
        }
    }

    private static String usageName(int usage) {
        switch (usage) {
            case AudioAttributes.USAGE_MEDIA: return "media";
            case AudioAttributes.USAGE_VOICE_COMMUNICATION: return "voice_communication";
            case AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING: return "voice_signalling";
            case AudioAttributes.USAGE_ALARM: return "alarm";
            case AudioAttributes.USAGE_NOTIFICATION: return "notification";
            case AudioAttributes.USAGE_NOTIFICATION_RINGTONE: return "ringtone";
            case AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY: return "accessibility";
            case AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE: return "navigation_guidance";
            case AudioAttributes.USAGE_ASSISTANCE_SONIFICATION: return "sonification";
            case AudioAttributes.USAGE_GAME: return "game";
            case AudioAttributes.USAGE_ASSISTANT: return "assistant";
            default: return "usage_" + usage;
        }
    }

    private void ensureCaptureFollowsRoute() {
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
            if (communicationRouteTaken && routeIsCar) {
                carInputRule.inputLive();
            }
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
        textToSpeech.useAudioUsage(usage);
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
        if (listening) {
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
        if (listening) {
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
        if (!CameraInterval.allowed(value)) {
            broadcast(event("error").put("where", "config").put("message", "camera-interval must be 0 (off) or between " + CameraInterval.MIN_S + " and " + CameraInterval.MAX_S + " seconds"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putInt(CAMERA_INTERVAL_KEY, value).apply();
        cameraFrames.setIntervalSeconds(value);
    }

    static boolean arAnchorOn(Context context) {
        return context.getSharedPreferences(SETTINGS, MODE_PRIVATE).getBoolean(AR_ANCHOR_KEY, AR_ANCHOR_DEFAULT);
    }

    private void setArAnchor(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "ar-anchor must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(AR_ANCHOR_KEY, value.equals("on")).apply();
        AppLog.info("AR anchoring switched " + value);
        CameraService.arSettingChanged();
        broadcast(event("state"));
    }

    private void setArGpu(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "ar-gpu must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(ArDrawSettings.GPU_KEY, value.equals("on")).apply();
        AppLog.info("AR drawing switched to " + ArDrawSettings.drawCode(value.equals("on")));
        CameraService.arDrawChanged();
        broadcast(event("state"));
    }

    // config figure-builder views|hull|depth|triposr: how the 3D+ button turns pictures into a 3D figure by default.
    private void setFigureBuilder(String value) {
        FigureBuilders.Kind kind = FigureBuilders.Kind.of(value);
        if (kind == null) {
            broadcast(event("error").put("where", "config").put("message", "figure-builder must be views, hull, depth or triposr"));
            return;
        }
        FigureBuilders.store(this, kind);
        AppLog.info("figure builder " + kind.code());
        broadcast(event("state"));
    }

    // config npc-view-fade 0..1: how much of each step between two views of a 3D+ figure is cross-faded.
    private void setViewFade(String value) {
        double fade;
        try {
            fade = Double.parseDouble(value);
        } catch (NumberFormatException wrong) {
            fade = Double.NaN;
        }
        if (Double.isNaN(fade) || fade < 0 || fade > 1) {
            broadcast(event("error").put("where", "config").put("message", "npc-view-fade must be a number from 0 to 1"));
            return;
        }
        ViewBlend.store(this, fade);
        AppLog.info("npc view fade " + ViewBlend.fade);
        broadcast(event("state"));
    }

    // config figure-file-up y|z: the up axis of 3D files (OBJ, PLY) given to the 3D+ button.
    private void setFigureFileUp(String value) {
        MeshFit.Up up = MeshFit.Up.of(value);
        if (up == null) {
            broadcast(event("error").put("where", "config").put("message", "figure-file-up must be y or z"));
            return;
        }
        MeshFit.store(this, up);
        AppLog.info("figure file up " + up.code());
        broadcast(event("state"));
    }

    // config figure-texture 4096|2048: the longer side of a textured 3D file's picture on the graphics chip.
    private void setFigureTexture(String value) {
        String error = FigureTextureSettings.set(this, value);
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        broadcast(event("state"));
    }

    // config mesh-grid auto|64..256, mesh-threads 1..4, mesh-min-mb 800..6000, mesh-model FOLDER
    private void setMesh(String rest) {
        String[] parts = rest.split("\\s+", 2);
        String value = parts.length > 1 ? parts[1].trim() : "";
        String error = null;
        switch (parts[0]) {
            case "grid":
                int grid = MeshSettings.parseGrid(value);
                if (grid < 0) {
                    error = "mesh-grid must be auto or " + MeshSettings.GRID_MIN + " to " + MeshSettings.GRID_MAX;
                } else {
                    MeshSettings.store(this, MeshSettings.GRID_KEY, grid);
                }
                break;
            case "threads":
                int threads = MeshSettings.parseThreads(value);
                if (threads < 0) {
                    error = "mesh-threads must be 1 to " + MeshSettings.THREADS_MAX;
                } else {
                    MeshSettings.store(this, MeshSettings.THREADS_KEY, threads);
                }
                break;
            case "min-mb":
                long minMb = MeshSettings.parseMinMb(value);
                if (minMb < 0) {
                    error = "mesh-min-mb must be " + MeshSettings.MIN_MB_LOWEST + " to " + MeshSettings.MIN_MB_HIGHEST;
                } else {
                    MeshSettings.store(this, MeshSettings.MIN_MB_KEY, minMb);
                }
                break;
            case "model":
                if (value.isEmpty()) {
                    error = "mesh-model needs a folder";
                } else {
                    MeshSettings.store(this, MeshSettings.MODEL_KEY, value);
                }
                break;
            default:
                error = "say config mesh-grid, mesh-threads, mesh-min-mb or mesh-model";
        }
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        AppLog.info("mesh setting " + parts[0] + " " + value);
        broadcast(event("state"));
    }

    // config depth-model FOLDER | depth-precision int8|fp32: where the depth fusion builder reads Depth Anything V2 Small
    // and which of its files it tries first.
    private void setDepth(String rest) {
        String[] parts = rest.split("\\s+", 2);
        String value = parts.length > 1 ? parts[1].trim() : "";
        String error = null;
        if (parts[0].equals("model")) {
            if (value.isEmpty()) {
                error = "depth-model needs a folder";
            } else {
                DepthSettings.store(this, DepthSettings.MODEL_KEY, value);
            }
        } else if (parts[0].equals("precision")) {
            DepthSettings.Precision precision = DepthSettings.Precision.of(value);
            if (precision == null) {
                error = "depth-precision must be int8 or fp32";
            } else {
                DepthSettings.store(this, DepthSettings.PRECISION_KEY, precision.code());
            }
        } else {
            error = "say config depth-model or depth-precision";
        }
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        AppLog.info("depth setting " + parts[0] + " " + value);
        broadcast(event("state"));
    }

    // config hull-grid 64..192 | hull-tolerance 1..4: the visual hull's voxel cells over the height and how many views
    // must agree before a voxel is carved.
    private void setHull(String rest) {
        String[] parts = rest.split("\\s+", 2);
        String value = parts.length > 1 ? parts[1].trim() : "";
        String error = null;
        if (parts[0].equals("grid")) {
            int grid = HullSettings.parseGrid(value);
            if (grid < 0) {
                error = "hull-grid must be " + HullSettings.GRID_MIN + " to " + HullSettings.GRID_MAX;
            } else {
                HullSettings.store(this, HullSettings.GRID_KEY, grid);
            }
        } else if (parts[0].equals("tolerance")) {
            int tolerance = HullSettings.parseTolerance(value);
            if (tolerance < 0) {
                error = "hull-tolerance must be " + HullSettings.TOLERANCE_MIN + " to " + HullSettings.TOLERANCE_MAX;
            } else {
                HullSettings.store(this, HullSettings.TOLERANCE_KEY, tolerance);
            }
        } else {
            error = "say config hull-grid or hull-tolerance";
        }
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        AppLog.info("hull setting " + parts[0] + " " + value);
        broadcast(event("state"));
    }

    private void setDebugLog(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "debug-log must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(AppLog.DEBUG_LINES_KEY, value.equals("on")).apply();
        AppLog.debugLines(value.equals("on"));
        AppLog.info("diagnostic log lines switched " + value);
        broadcast(event("state"));
    }

    private void setArOcclusion(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "ar-occlusion must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(ArDrawSettings.OCCLUSION_KEY, value.equals("on")).apply();
        AppLog.info("AR occlusion switched " + value);
        CameraService.arDrawChanged();
        broadcast(event("state"));
    }

    // Hidden switches for figures with a mesh: config npc-mesh-live on|off, npc-mesh-shade on|off.
    private void setNpcMesh(String line) {
        int space = line.indexOf(' ');
        String command = space < 0 ? line : line.substring(0, space);
        String value = space < 0 ? "" : line.substring(space + 1).trim();
        String error = NpcMeshSettings.set(this, command, value);
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        broadcast(event("state"));
    }

    // Hidden debug switches: config npc-shadow off|soft|core, npc-feet-trim on|off, npc-light on|off, npc-ground-debug on|off.
    private void setNpcGround(String line) {
        int space = line.indexOf(' ');
        String command = space < 0 ? line : line.substring(0, space);
        String value = space < 0 ? "" : line.substring(space + 1).trim();
        String error = NpcGroundSettings.set(this, command, value);
        if (error != null) {
            broadcast(event("error").put("where", "config").put("message", error));
            return;
        }
        broadcast(event("state"));
    }

    private void setCameraSteady(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "camera-steady must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(CameraSteady.KEY, value.equals("on")).apply();
        AppLog.info("camera stabilization switched " + value + " (applies when the camera opens next)");
        broadcast(event("state"));
    }

    private void setArSteady(String value) {
        if (!value.equals("on") && !value.equals("off")) {
            broadcast(event("error").put("where", "config").put("message", "ar-steady must be on or off"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putBoolean(ArDrawSettings.STEADY_KEY, value.equals("on")).apply();
        AppLog.info("AR steady picture switched " + value);
        CameraService.arDrawChanged();
        broadcast(event("state"));
    }

    private void setCameraSource(String code) {
        CameraSource source = CameraSource.fromCode(code);
        if (source == null) {
            broadcast(event("error").put("where", "config").put("message", "camera-source must be preview or photo"));
            return;
        }
        getSharedPreferences(SETTINGS, MODE_PRIVATE).edit().putString(CAMERA_SOURCE_KEY, source.code()).apply();
        cameraFrames.setIntervalSource(source);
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
        refreshSessions();
        String target = sessions.selected();
        long id = rememberUnreadPhrase(request, target);
        broadcastTo(event("phrase").put("text", request).put("id", id).put("from", "wrench"), target);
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
            refreshSessions();
            String target = sessions.turnTarget(System.currentTimeMillis());
            if (!deliversNow(target, System.currentTimeMillis())) {
                queueTurn(target, text, false, SessionDirectory.MAIN_CHAT);
                trySpeakQueued();
                return;
            }
            long id = rememberUnreadPhrase(text, target);
            sessions.addMessage(target, SessionDirectory.FROM_USER, text, false, id, false, System.currentTimeMillis());
            publishSessions();
            broadcastTo(event("phrase").put("text", text).put("id", id), target);
        }
        trySpeakQueued();
    }

    private long rememberUnreadPhrase(String text, String sessionId) {
        dropExpiredUnreadPhrases();
        long id = nextPhraseId++;
        unreadPhrases.add(new UnreadPhrase(id, text, SystemClock.elapsedRealtime(), sessionId));
        while (unreadPhrases.size() > UNREAD_LIMIT) {
            unreadPhrases.remove(0);
        }
        return id;
    }

    private void dropExpiredUnreadPhrases() {
        long now = SystemClock.elapsedRealtime();
        unreadPhrases.removeIf(phrase -> now - phrase.atMs > UNREAD_MAX_AGE_MS);
    }

    private void acknowledgePhrasesUpTo(String sessionId, String idText) {
        long lastId;
        try {
            lastId = Long.parseLong(idText.trim());
        } catch (NumberFormatException e) {
            return;
        }
        unreadPhrases.removeIf(phrase -> phrase.id <= lastId && phrase.forSession(sessionId));
        List<Long> leftTheQueue = sessions.markDelivered(sessionId, lastId);
        publishSessions();
        if (!leftTheQueue.isEmpty()) {
            queuedDelivery.forget(leftTheQueue);
            saveSessionsNow();
            AppLog.info("queued turns delivered to session id=" + sessionId + " up to id=" + lastId);
        }
        AppLog.info("phrases received by the AI up to id=" + lastId);
    }

    // A listen that starts reading takes everything waiting for its tab, oldest first: queued turns one by one, the
    // unread phrases in between joined as before.
    private void sendUnreadPhrasesTo(PrintWriter client) {
        dropExpiredUnreadPhrases();
        String sessionId = clientSessions.get(client);
        List<UnreadPhrase> mine = new ArrayList<>();
        List<Long> mineIds = new ArrayList<>();
        for (UnreadPhrase phrase : unreadPhrases) {
            if (phrase.forSession(sessionId)) {
                mine.add(phrase);
                mineIds.add(phrase.id);
            }
        }
        List<SessionDirectory.Message> queued = queuedDelivery.offer(sessions.queued(sessionId), true);
        for (QueuedDelivery.Step step : QueuedDelivery.takeOrder(queued, mineIds)) {
            if (step.queued != null) {
                sendTo(client, queuedPhrase(step.queued).json);
                continue;
            }
            List<UnreadPhrase> run = new ArrayList<>();
            for (int index : step.unread) {
                run.add(mine.get(index));
            }
            sendJoinedPhrases(client, run);
        }
    }

    private void sendJoinedPhrases(PrintWriter client, List<UnreadPhrase> run) {
        List<String> texts = new ArrayList<>();
        for (UnreadPhrase phrase : run) {
            texts.add(phrase.text);
        }
        long oldestAgeSeconds = (SystemClock.elapsedRealtime() - run.get(0).atMs) / 1000;
        long lastId = run.get(run.size() - 1).id;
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
        if (textToSpeech == null || !textToSpeech.ready()) {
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
        publishPanelState();
        speechText = text;
        selfWords.setSpoken(wordsOf(text));
        requestListening();
        textToSpeech.useLanguage(Locale.US);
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
        publishPanelState();
        broadcast(event("stopped").put("by", by));
        requestListening();
    }

    private void speakFrom(int offset) {
        speechOffset = offset;
        currentUtteranceId = "pcphone-" + (++utteranceCounter);
        if (EngineRouteRule.voiceOnPhoneSpeaker(communicationRouteTaken)) {
            String refused = phoneSpeakerVoice.start(textToSpeech, speechText, offset, currentUtteranceId);
            if (refused == null) {
                noteVoiceOutput(PhoneSpeakerVoice.OUTPUT_PHONE_SPEAKER, PhoneSpeakerVoice.REASON_WHISPER_ENGINE);
                return;
            }
            noteVoiceOutput(PhoneSpeakerVoice.OUTPUT_MEDIA_FALLBACK, refused);
        } else {
            noteVoiceOutput(communicationRouteTaken ? "communication_route" : "media", communicationRouteTaken && routeIsCar ? "car_route" : "whisper");
        }
        speakWithTextToSpeech(offset);
    }

    private void speakWithTextToSpeech(int offset) {
        AppLog.info("delegate to text to speech, output=" + voiceOutput);
        textToSpeech.speak(speechText.substring(offset), currentUtteranceId);
    }

    private void noteVoiceOutput(String output, String reason) {
        voiceOutput = output;
        voiceOutputReason = reason;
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

    private void publishPanelVisibility(boolean wanted) {
        panelWanted = wanted;
        speakingNow = false;
        Intent changed = new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName());
        sendBroadcast(changed);
    }

    private void speakingEnded(String eventName) {
        speechEndedAtMs = SystemClock.elapsedRealtime();
        speaking = false;
        broadcast(event(eventName));
        requestListening();
    }

    private void publishPanelState() {
        boolean connected = claudeConnected();
        logIfChanged("claude_connected", connected);
        logIfChanged("speaking", speaking);
        logIfChanged("transcribing", transcriptionLight.busy());
        logIfChanged("user_speaking", userSpeaking);
        boolean unchanged = speaking == speakingNow
            && soundOn == soundOnNow
            && userMuted == mutedNow && connected == claudeConnectedNow
            && paneOn() == captionsNow
            && diagnoseTaps.fixArmed(SystemClock.elapsedRealtime()) == diagnoseFixArmedNow
            && transcriptionLight.busy() == transcribingNow;
        if (unchanged) {
            return;
        }
        mutedNow = userMuted;
        soundOnNow = soundOn;
        claudeConnectedNow = connected;
        captionsNow = paneOn();
        diagnoseFixArmedNow = diagnoseTaps.fixArmed(SystemClock.elapsedRealtime());
        transcribingNow = transcriptionLight.busy();
        speakingNow = speaking;
        Intent changed = new Intent(ACTION_MODE_CHANGED).setPackage(getPackageName());
        sendBroadcast(changed);
    }

    private JSONObjectBuilder event(String name) {
        return new JSONObjectBuilder(name);
    }

    private void broadcast(JSONObjectBuilder builder) {
        broadcastTo(builder, null);
    }

    // sessionOnly null sends to every client; otherwise only to the connections of that session
    private void broadcastTo(JSONObjectBuilder builder, String sessionOnly) {
        builder.put("muted_by_user", userMuted);
        builder.put("sound_on", soundOn);
        builder.put("captions_on", captionsOn);
        builder.put("listening", listening);
        builder.put("speaking", speaking);
        builder.put("paused", paused);
        builder.put("wait_s", waitMs / 1000.0);
        builder.put("audio_route", audioRouteAuto ? "auto" : "phone");
        builder.put("car_fallback", carFallback);
        builder.put("car_route", communicationRouteTaken && routeIsCar);
        builder.put("car_route_blocked_by", carRouteBlockedBy());
        builder.put("voice_output", voiceOutput);
        builder.put("voice_output_reason", voiceOutputReason);
        builder.put("echo_experiment", echoExperiment);
        builder.put("microphone_silent", microphoneSilent);
        builder.put("phone_microphone_muted", audioManager != null && audioManager.isMicrophoneMute());
        builder.put("claude_connected", claudeConnected());
        builder.put("selected_session", selectedSessionName());
        builder.put("barge_in", bargeInNow);
        builder.put("rich_text", richTextNow);
        builder.put("call_guard", callGuard);
        builder.put("call_active", callActive());
        builder.put("build_version", BuildVersion.of(this));
        builder.put("whisper_model", whisperListening.model());
        builder.put("whisper_languages", whisperListening.languages());
        builder.put("echo_canceller", whisperListening.echoCancellerState());
        builder.put("camera_mode", CameraService.modeOn());
        builder.put("camera_interval_s", cameraFrames.intervalSeconds());
        builder.put("camera_interval_on", cameraFrames.intervalOn());
        builder.put("camera_source", cameraFrames.intervalSource().code());
        builder.put("camera_frame_size", CameraService.frameSize());
        builder.put("camera_lens", CameraService.modeOn() ? CameraService.lens.plainName() : "");
        builder.put("camera_frames", cameraFrames.frameCount());
        builder.put("camera_last_failure", cameraFrames.lastFailure());
        builder.put("camera_start_error", CameraService.lastStartError);
        builder.put("camera_test_route", CameraEye.route.name());
        builder.put("camera_test_result", CameraEye.lastResult);
        builder.put("draw_shapes", new JSONObject(DrawingBoard.shared.counts()));
        builder.put("vision_on", VisionMode.shared.on());
        builder.put("translation_on", VisionMode.shared.translationOn());
        builder.put("vision_queue", VisionMode.shared.waiting());
        builder.put("vision_busy", VisionMode.shared.busy());
        builder.put("vision_known", VisionMode.shared.known());
        builder.put("vision_dropped", VisionMode.shared.dropped());
        builder.put("vision_listener", VisionMode.shared.listenerPresent());
        builder.put("ar_anchor", arAnchorOn(this));
        builder.put("ar_mode", ArStatus.mode().code);
        builder.put("ar_reason", ArStatus.reason());
        builder.put("ar_anchors", ArStatus.anchors());
        builder.put("ar_draw", ArDrawSettings.drawCode(ArDrawSettings.gpuOn(this)));
        builder.put("ar_preview", CameraService.arPreviewPath());
        builder.put("ar_occlusion", ArDrawSettings.occlusionOn(this));
        builder.put("ar_steady", ArDrawSettings.steadyOn(this));
        builder.put("npc_shadow", NpcGroundSettings.shadow);
        builder.put("npc_feet_trim", NpcGroundSettings.feetTrim);
        builder.put("npc_light", NpcGroundSettings.light);
        builder.put("camera_steady", CameraSteady.on(this));
        builder.put("debug_log", AppLog.debugLinesOn());
        builder.put("camera_stabilization", CameraSteady.applied);
        builder.put("npc_pending", NpcStage.shared.pendingNow());
        builder.put("npc_placed", NpcStage.shared.placedCount());
        builder.put("npc_cutout_ms", NpcStage.shared.cutoutMs());
        builder.put("figure_builder", FigureBuilders.stored(this).code());
        HullSettings hull = HullSettings.stored(this);
        builder.put("hull_grid", hull.grid);
        builder.put("hull_tolerance", hull.tolerance);
        DepthSettings depth = DepthSettings.stored(this);
        builder.put("depth_model", depth.folder);
        builder.put("depth_precision", depth.precision.code());
        builder.put("npc_view_fade", ViewBlend.fade);
        builder.put("npc_views", NpcStage.shared.viewCountsText());
        builder.put("npc_build_pct", NpcStage.shared.buildPercent());
        builder.put("figure_file_up", MeshFit.stored(this).code());
        builder.put("figure_texture_px", FigureTextureSettings.stored(this));
        builder.put("npc_3d_source", NpcStage.shared.buildSource());
        builder.put("npc_3d_builder", NpcStage.shared.buildBuilder());
        builder.put("npc_3d_triangles", NpcStage.shared.buildTriangles());
        builder.put("npc_3d_views", NpcStage.shared.buildViews());
        builder.put("npc_mesh_live", NpcMeshSettings.live);
        builder.put("npc_mesh_shade", NpcMeshSettings.shade);
        builder.put("npc_figure_modes", NpcStage.shared.figureModesText());
        builder.put("mesh_queue", NpcMeshes.shared.waitingCount());
        builder.put("mesh_building", NpcMeshes.shared.buildingText());
        builder.put("mesh_grid", MeshSettings.grid(this) == MeshSettings.GRID_AUTO ? "auto" : String.valueOf(MeshSettings.grid(this)));
        builder.put("mesh_threads", MeshSettings.threads(this));
        builder.put("mesh_min_mb", MeshSettings.minMb(this));
        builder.put("mesh_model", MeshSettings.modelSetting(this));
        builder.put("mesh_model_found", MeshSettings.modelFolder(this) != null);
        builder.put("stalls", stalls);
        builder.put("queued_messages", queuedPerConversation());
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
        AppLog.event("sent to " + (sessionOnly == null ? clients.size() + " clients" : "session " + sessionOnly), builder.json);
        writeToClients(() -> {
            for (PrintWriter client : clients) {
                if (sessionOnly == null || sessionOnly.equals(clientSessions.get(client))) {
                    client.println(line);
                }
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
        private final String sessionId;

        UnreadPhrase(long id, String text, long atMs, String sessionId) {
            this.id = id;
            this.text = text;
            this.atMs = atMs;
            this.sessionId = sessionId;
        }

        boolean forSession(String session) {
            return sessionId == null || sessionId.equals(session);
        }
    }

    private final class SpeechEndListener implements SpeechSynthesizer.Listener {

        @Override
        public void done(String utteranceId) {
            if (utteranceId.startsWith(PhoneSpeakerVoice.FILE_PREFIX)) {
                mainHandler.post(() -> phoneSpeakerVoice.fileDone(utteranceId, true));
                return;
            }
            mainHandler.post(() -> endWhenCurrent(utteranceId, "spoke"));
            AppLog.info("back from text to speech: spoken");
        }

        @Override
        public void failed(String utteranceId) {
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

    // The prompt bar's tag: which NPC the user means (NpcTarget.view of the controls that sent it).
    static String npcPromptTag(String view) {
        return NpcTarget.AR.equals(view) ? NPC_AR_PROMPT_TAG : NPC_PROMPT_TAG;
    }
}
