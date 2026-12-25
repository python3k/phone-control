package local.pcphone;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentFilter;
import android.view.WindowManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Display;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.widget.Toast;
import android.view.accessibility.AccessibilityEvent;

public class KeyService extends AccessibilityService {

    private final BroadcastReceiver modeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (VoiceService.ACTION_CAPTION_TEXT.equals(intent.getAction())) {
                String text = intent.getStringExtra(VoiceService.EXTRA_TEXT);
                captionPane.addPhrase(text == null ? "" : text);
                return;
            }
            refreshPanel();
            if (CameraFrames.ACTION_FRAME_TAKEN.equals(intent.getAction())) {
                if (CameraService.floatingShown()) {
                    cameraPreview.flashShutter();
                }
            }
        }
    };

    private static final long SCREEN_REDRAW_MS = 150;

    static volatile KeyService current;
    static volatile String foregroundPackage = "";

    private ControlPanel panel;
    private final HandsLight hands = new HandsLight();
    private final HandsLight eyes = new HandsLight();
    private BorderPulse borderPulse;
    private ScreenDrawing screenDrawing;
    private final Handler handsHandler = new Handler(Looper.getMainLooper());
    private final Runnable handsCheck = this::applyHands;
    private CameraEye cameraEye;
    private CameraPreview cameraPreview;
    private CaptionPane captionPane;

    @Override
    protected void onServiceConnected() {
        current = this;
        AppLog.info("accessibility service started");
        WindowManager windowManager = getSystemService(WindowManager.class);
        cameraEye = new CameraEye(this, windowManager);
        captionPane = new CaptionPane(this, windowManager);
        borderPulse = new BorderPulse(this, windowManager);
        screenDrawing = new ScreenDrawing(this, windowManager);
        screenDrawing.attach();
        cameraPreview = new CameraPreview(this, windowManager, () -> panel.leftEdgeOfExpandedPanel(), () -> panel.bubbleCenterY(), () -> panel.topEdgeOfExpandedPanel(), () -> panel.bubbleCenterX());
        panel = new ControlPanel(
            this,
            windowManager,
            () -> sendToVoiceService(VoiceService.ACTION_TOGGLE_MUTE),
            () -> sendToVoiceService(VoiceService.ACTION_TOGGLE_SOUND),
            cameraEye::toggle,
            cameraEye::cycleRoute,
            this::toggleCameraInterval,
            cameraEye::snapshot,
            this::openTermux,
            () -> sendToVoiceService(VoiceService.ACTION_TOGGLE_CAPTIONS),
            this::openSettings,
            this::takeScreenshotWithoutOverlays,
            () -> sendToVoiceService(VoiceService.ACTION_DIAGNOSE_TAP),
            () -> sendToVoiceService(VoiceService.ACTION_TOGGLE_VISION),
            () -> sendToVoiceService(VoiceService.ACTION_TOGGLE_TRANSLATION));
        IntentFilter changes = new IntentFilter(VoiceService.ACTION_MODE_CHANGED);
        changes.addAction(CameraFrames.ACTION_FRAME_TAKEN);
        changes.addAction(VoiceService.ACTION_CAPTION_TEXT);
        registerReceiver(modeReceiver, changes, Context.RECEIVER_NOT_EXPORTED);
        refreshPanel();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        AppLog.info("accessibility service is stopping");
        current = null;
        unregisterReceiver(modeReceiver);
        cameraEye.hideStrip();
        cameraPreview.hide();
        screenDrawing.detach();
        captionPane.setVisible(false);
        panel.hide();
        return super.onUnbind(intent);
    }

    static void disableCurrent() {
        KeyService service = current;
        if (service != null) {
            service.disableSelf();
        }
    }

    private void openSettings() {
        startActivity(SettingsActivity.opening(this));
    }

    private void openTermux() {
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.setClassName("com.termux", "com.termux.app.TermuxActivity");
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(launch);
        } catch (ActivityNotFoundException notInstalled) {
            Toast.makeText(this, "Termux is not installed", Toast.LENGTH_SHORT).show();
        }
    }

    private void takeScreenshotWithoutOverlays() {
        setOverlaysHidden(true);
        new Handler(Looper.getMainLooper()).postDelayed(this::captureScreen, SCREEN_REDRAW_MS);
    }

    private void captureScreen() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                setOverlaysHidden(false);
                HardwareBuffer buffer = result.getHardwareBuffer();
                Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                Bitmap picture = hardware.copy(Bitmap.Config.ARGB_8888, false);
                buffer.close();
                new Thread(() -> saveToGallery(picture)).start();
            }

            @Override
            public void onFailure(int errorCode) {
                setOverlaysHidden(false);
                Toast.makeText(KeyService.this, "Screenshot failed (" + errorCode + ")", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setOverlaysHidden(boolean hidden) {
        panel.setHiddenForScreenshot(hidden);
        captionPane.setHiddenForScreenshot(hidden);
        cameraPreview.setHiddenForScreenshot(hidden);
        screenDrawing.setHiddenForScreenshot(hidden);
    }

    private void saveToGallery(Bitmap picture) {
        String name = "Screenshot_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + "_PC.png";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Screenshots");
        ContentResolver resolver = getContentResolver();
        Uri saved = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        boolean ok = false;
        if (saved != null) {
            try (OutputStream out = resolver.openOutputStream(saved)) {
                ok = out != null && picture.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (IOException writeFailed) {
                ok = false;
            }
        }
        picture.recycle();
        boolean copied = ok;
        new Handler(Looper.getMainLooper()).post(() -> reportScreenshot(copied, saved));
    }

    private void reportScreenshot(boolean saved, Uri picture) {
        if (!saved) {
            Toast.makeText(this, "Screenshot could not be saved", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = ClipData.newUri(getContentResolver(), "Screenshot", picture);
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, "Screenshot saved and copied", Toast.LENGTH_SHORT).show();
    }

    private void toggleCameraInterval() {
        CameraFrames frames = CameraFrames.current;
        if (frames != null) {
            frames.toggleInterval();
        }
    }

    void screenActionStarted(ScreenActionKind kind) {
        handsHandler.post(() -> {
            lightFor(kind).started(System.currentTimeMillis());
            applyHands();
        });
    }

    void screenActionFinished(ScreenActionKind kind, boolean screenshotTaken) {
        handsHandler.post(() -> {
            lightFor(kind).finished(System.currentTimeMillis());
            applyHands();
            if (screenshotTaken && borderPulse != null) {
                borderPulse.play();
            }
        });
    }

    private HandsLight lightFor(ScreenActionKind kind) {
        return kind == ScreenActionKind.LOOKING ? eyes : hands;
    }

    private void applyHands() {
        handsHandler.removeCallbacks(handsCheck);
        long now = System.currentTimeMillis();
        if (panel != null) {
            panel.setHandsState(hands.lit(now) ? ControlPanel.Hands.ACTING : ControlPanel.Hands.IDLE);
            panel.setEyesLit(eyes.lit(now));
        }
        long wait = soonest(hands.recheckInMs(now), eyes.recheckInMs(now));
        if (wait > 0) {
            handsHandler.postDelayed(handsCheck, wait + 50);
        }
    }

    private static long soonest(long first, long second) {
        if (first == 0) {
            return second;
        }
        return second == 0 ? first : Math.min(first, second);
    }

    private void refreshPanel() {
        boolean speaking = VoiceService.speakingNow;
        CameraFrames frames = CameraFrames.current;
        panel.setCameraState(CameraService.floatingShown(), frames != null && frames.intervalOn());
        panel.setVisionState(VisionMode.shared.on(), VisionMode.shared.translationOn());
        cameraEye.syncStrip();
        cameraPreview.showWhileCameraIsOn();
        panel.setPaneState(VoiceService.captionsNow);
        panel.setDiagnoseState(VoiceService.diagnoseFixArmedNow);
        panel.setTranscriptionState(VoiceService.transcribingNow);
        panel.setSoundState(VoiceService.soundOnNow);
        captionPane.setVisible(VoiceService.captionsNow);
        panel.setState(speaking, VoiceService.mutedNow, VoiceService.ackSerial, VoiceService.claudeConnectedNow);
        if (VoiceService.panelWanted) {
            panel.show();
        } else {
            panel.hide();
        }
    }

    private void sendToVoiceService(String action) {
        AppLog.info("panel button, delegate to voice service action=" + action);
        Intent intent = new Intent(this, VoiceService.class).setAction(action);
        startService(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        CharSequence packageName = event.getPackageName();
        boolean windowChanged = event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        if (windowChanged && packageName != null) {
            foregroundPackage = packageName.toString();
        }
    }

    @Override
    public void onInterrupt() {
    }
}
