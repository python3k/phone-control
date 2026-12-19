package local.pcphone;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.Map;

final class ControlPanel {

    private static final int BUBBLE_DP = 52;
    private static final int ICON_DP = 28;
    private static final int OPTION_DP = 44;
    private static final int OPTION_ICON_DP = 24;
    private static final int GAP_DP = 8;
    private static final int DOT_DP = 8;
    private static final int DOT_BOTTOM_MARGIN_DP = 3;
    private static final int DOT_TOP_MARGIN_DP = 3;
    private static final int TRANSCRIBING_ORANGE = 0xFFFF9800;
    private static final int TRANSCRIPTION_DOT_DP = 10;
    private static final int TRANSCRIBED_GREY = 0xFF9E9E9E;
    private static final int MARGIN_DP = 12;
    private static final int NEAR_DP = BUBBLE_DP / 2 + GAP_DP + OPTION_DP / 2;
    private static final int LEFT_SPAN_DP = NEAR_DP + OPTION_DP / 2 - BUBBLE_DP / 2;
    private static final int RIGHT_SPAN_DP = NEAR_DP + OPTION_DP / 2 - BUBBLE_DP / 2;
    private static final int UP_SPAN_DP = NEAR_DP + OPTION_DP / 2 - BUBBLE_DP / 2;
    private static final int DOWN_SPAN_DP = 3 * NEAR_DP + OPTION_DP / 2 - BUBBLE_DP / 2;
    private static final int DRAG_SLOP_FACTOR = 2;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final int RED = 0xE6C62828;
    private static final int PRESSED_COLOR = 0xE68E0000;
    private static final int DOT_OFF = 0xFF9E9E9E;
    private static final int DOT_CONNECTED = 0xFF43A047;
    private static final int DOT_BRIGHT = 0xFFB2FF59; // provisional: the bright end of the receipt pulse, settle on the phone
    private static final int DOT_GLOW_DP = 2;
    private static final long OPEN_ANIMATION_MS = 220; // provisional: how long the buttons take to fly out of the bubble and back
    private static final long ACK_PULSE_MS = 5000; // provisional: how long the dot pulses after the AI received a request
    private static final int ACK_PULSE_CYCLES = 4; // provisional: bright and back to normal this many times in that time
    private static final int ENGINE_RING = 0xFFE65100;
    private static final int ENGINE_RING_DP = 3;
    private static final String PREFERENCES = "control_panel";
    private static final String PREFERENCE_X = "bubble_x";
    private static final String PREFERENCE_Y = "bubble_y";

    private final Context context;
    private final WindowManager windowManager;
    private final Runnable onMuteSwitch;
    private final Runnable onSpeechPause;
    private final Runnable onSpeechStop;
    private final Runnable onConnectedOnlySwitch;
    private final Runnable onCameraEye;
    private final Runnable onCameraEyeLongPress;
    private final Runnable onSnapshot;
    private final Runnable onOpenTermux;
    private final Runnable onToggleCaptions;
    private final Runnable onToggleTranslation;
    private final Runnable onOpenSettings;
    private final Runnable onCameraInterval;
    private final Runnable onQuit;
    private final Runnable onScreenshot;
    private final Runnable onDiagnose;
    private final Handler touchHandler = new Handler(Looper.getMainLooper());
    private final float density;
    private final FrameLayout root;
    private final FrameLayout bubble;
    private final GlyphView bubbleIcon;
    private final GlyphView muteIcon;
    private final GlyphView connectedOnlyIcon;
    private final GlyphView speechPauseIcon;
    private final GlyphView eyeIcon;
    private final FrameLayout eye;
    private final GlyphView intervalIcon;
    private final FrameLayout interval;
    private final FrameLayout snapshot;
    private final FrameLayout screenshot;
    private final FrameLayout diagnose;
    private final FrameLayout termux;
    private final FrameLayout captions;
    private final GlyphView captionsIcon;
    private final FrameLayout translation;
    private final GlyphView translationIcon;
    private final FrameLayout settings;
    private final FrameLayout mute;
    private final FrameLayout connectedOnlySwitch;
    private final FrameLayout speechPause;
    private final FrameLayout speechStop;
    private final FrameLayout quit;
    private final View listeningDot;
    private final View transcriptionDot;
    private final ValueAnimator ackPulse = ValueAnimator.ofFloat(0f, 1f);
    private final ArgbEvaluator colours = new ArgbEvaluator();
    private WindowManager.LayoutParams params;
    private boolean shown;
    private boolean expanded;
    private float openFraction;
    private ValueAnimator openAnimation;
    private final Map<View, int[]> optionOffsets = new HashMap<>();
    private boolean speaking;
    private boolean speechPaused;
    private boolean muted;
    private int lastAckSerial;
    private float ackBrightness;
    private boolean claudeConnected;
    private boolean connectedOnly = true;
    private boolean whisperEngine;
    private boolean cameraOn;
    private boolean cameraIntervalOn;
    private boolean captionsOn;
    private boolean translationOn;
    private boolean diagnoseFixArmed;
    private boolean transcribing;
    private boolean eyeLongPressFired;
    private boolean dragging;
    private int anchorX;
    private int anchorY;
    private int shownX;
    private int shownY;
    private float startRawX;
    private float startRawY;
    private float lastRawX;
    private float lastRawY;

    ControlPanel(Context context, WindowManager windowManager, Runnable onMuteSwitch, Runnable onSpeechPause,
                 Runnable onSpeechStop, Runnable onConnectedOnlySwitch, Runnable onCameraEye, Runnable onCameraEyeLongPress, Runnable onCameraInterval, Runnable onSnapshot, Runnable onOpenTermux, Runnable onToggleCaptions, Runnable onToggleTranslation, Runnable onOpenSettings, Runnable onScreenshot, Runnable onDiagnose, Runnable onQuit) {
        this.context = context;
        this.windowManager = windowManager;
        this.onMuteSwitch = onMuteSwitch;
        this.onSpeechPause = onSpeechPause;
        this.onSpeechStop = onSpeechStop;
        this.onConnectedOnlySwitch = onConnectedOnlySwitch;
        this.onCameraEye = onCameraEye;
        this.onCameraEyeLongPress = onCameraEyeLongPress;
        this.onSnapshot = onSnapshot;
        this.onOpenTermux = onOpenTermux;
        this.onToggleCaptions = onToggleCaptions;
        this.onToggleTranslation = onToggleTranslation;
        this.onOpenSettings = onOpenSettings;
        this.onCameraInterval = onCameraInterval;
        this.onQuit = onQuit;
        this.onScreenshot = onScreenshot;
        this.onDiagnose = onDiagnose;
        this.density = context.getResources().getDisplayMetrics().density;
        root = new FrameLayout(context);
        bubble = new FrameLayout(context);
        bubble.setBackground(circle(RED));
        bubbleIcon = new GlyphView(context);
        bubbleIcon.setGlyph(GlyphView.Glyph.ROBOT);
        bubble.addView(bubbleIcon, new FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER));
        muteIcon = new GlyphView(context);
        mute = option(muteIcon);
        connectedOnlyIcon = new GlyphView(context);
        connectedOnlySwitch = option(connectedOnlyIcon);
        speechPauseIcon = new GlyphView(context);
        speechPause = option(speechPauseIcon);
        eyeIcon = new GlyphView(context);
        eye = option(eyeIcon);
        intervalIcon = new GlyphView(context);
        interval = option(intervalIcon);
        GlyphView snapshotIcon = new GlyphView(context);
        snapshotIcon.setGlyph(GlyphView.Glyph.SNAPSHOT);
        snapshot = option(snapshotIcon);
        GlyphView termuxIcon = new GlyphView(context);
        termuxIcon.setGlyph(GlyphView.Glyph.TERMINAL);
        termux = option(termuxIcon);
        captionsIcon = new GlyphView(context);
        captions = option(captionsIcon);
        translationIcon = new GlyphView(context);
        translation = option(translationIcon);
        GlyphView settingsIcon = new GlyphView(context);
        settingsIcon.setGlyph(GlyphView.Glyph.COG);
        settings = option(settingsIcon);
        GlyphView screenshotIcon = new GlyphView(context);
        screenshotIcon.setGlyph(GlyphView.Glyph.SCREENSHOT);
        screenshot = option(screenshotIcon);
        GlyphView diagnoseIcon = new GlyphView(context);
        diagnoseIcon.setGlyph(GlyphView.Glyph.WRENCH);
        diagnose = option(diagnoseIcon);
        GlyphView speechStopIcon = new GlyphView(context);
        speechStopIcon.setGlyph(GlyphView.Glyph.STOP);
        speechStop = option(speechStopIcon);
        GlyphView quitIcon = new GlyphView(context);
        quitIcon.setGlyph(GlyphView.Glyph.POWER);
        quit = option(quitIcon);
        listeningDot = new View(context);
        FrameLayout.LayoutParams dotLayout = new FrameLayout.LayoutParams(dp(DOT_DP), dp(DOT_DP), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dotLayout.bottomMargin = dp(DOT_BOTTOM_MARGIN_DP);
        bubble.addView(listeningDot, dotLayout);
        transcriptionDot = new View(context);
        FrameLayout.LayoutParams transcriptionLayout = new FrameLayout.LayoutParams(dp(TRANSCRIPTION_DOT_DP), dp(TRANSCRIPTION_DOT_DP), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        transcriptionLayout.topMargin = dp(DOT_TOP_MARGIN_DP);
        bubble.addView(transcriptionDot, transcriptionLayout);
        ackPulse.setDuration(ACK_PULSE_MS);
        ackPulse.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            ackBrightness = 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * ACK_PULSE_CYCLES * progress);
            applyDot();
        });
        ackPulse.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                ackBrightness = 0f;
                applyDot();
            }
        });
        bubble.setOnTouchListener((view, motion) -> onBubbleTouch(motion));
        root.setOnTouchListener((view, motion) -> onTouchAroundPanel(motion));
        mute.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onMuteSwitch));
        connectedOnlySwitch.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onConnectedOnlySwitch));
        speechPause.setOnTouchListener((view, motion) -> onTapTouch(view, motion, speaking, onSpeechPause));
        speechStop.setOnTouchListener((view, motion) -> onTapTouch(view, motion, speaking, onSpeechStop));
        eye.setOnTouchListener((view, motion) -> onEyeTouch(view, motion));
        interval.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onCameraInterval));
        snapshot.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onSnapshot));
        termux.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onOpenTermux));
        captions.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onToggleCaptions));
        translation.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onToggleTranslation));
        settings.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onOpenSettings));
        screenshot.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onScreenshot));
        diagnose.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onDiagnose));
        quit.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onQuit));
        root.addView(mute);
        root.addView(connectedOnlySwitch);
        root.addView(speechPause);
        root.addView(speechStop);
        root.addView(eye);
        root.addView(interval);
        root.addView(snapshot);
        root.addView(termux);
        root.addView(captions);
        root.addView(translation);
        root.addView(settings);
        root.addView(screenshot);
        root.addView(diagnose);
        root.addView(quit);
        root.addView(bubble);
        applyLook();
    }

    void show() {
        if (shown) {
            return;
        }
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        SharedPreferences preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        int defaultX = screen.width() - dp(BUBBLE_DP) - dp(RIGHT_SPAN_DP) - dp(MARGIN_DP);
        anchorX = preferences.getInt(PREFERENCE_X, defaultX);
        anchorY = preferences.getInt(PREFERENCE_Y, screen.height() / 2);
        keepInsideScreen();
        shownX = anchorX;
        shownY = anchorY;
        params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;
        windowManager.addView(root, params);
        shown = true;
        relayout();
    }

    void setHiddenForScreenshot(boolean hidden) {
        root.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    void hide() {
        if (!shown) {
            return;
        }
        ackPulse.cancel();
        if (openAnimation != null) {
            openAnimation.cancel();
        }
        windowManager.removeView(root);
        shown = false;
        expanded = false;
        openFraction = 0f;
    }

    void setState(boolean speaking, boolean speechPaused, boolean muted, int ackSerial, boolean claudeConnected, boolean connectedOnly, boolean whisperEngine) {
        this.speaking = speaking;
        this.speechPaused = speechPaused;
        this.muted = muted;
        boolean received = ackSerial != lastAckSerial;
        lastAckSerial = ackSerial;
        this.claudeConnected = claudeConnected;
        this.connectedOnly = connectedOnly;
        this.whisperEngine = whisperEngine;
        applyLook();
        relayout();
        if (received && claudeConnected && shown) {
            ackPulse.cancel();
            ackPulse.start();
        }
    }

    void setPaneState(boolean captionsShown, boolean translating) {
        captionsOn = captionsShown && !translating;
        translationOn = translating;
        applyLook();
    }

    void setTranscriptionState(boolean busy) {
        if (busy == transcribing && transcriptionDot.getBackground() != null) {
            return;
        }
        transcribing = busy;
        applyTranscriptionDot();
    }

    private void applyTranscriptionDot() {
        GradientDrawable dot = circle(transcribing ? TRANSCRIBING_ORANGE : TRANSCRIBED_GREY);
        dot.setStroke(dp(1), 0xFFFFFFFF);
        transcriptionDot.setBackground(dot);
    }

    void setDiagnoseState(boolean fixArmed) {
        diagnoseFixArmed = fixArmed;
        applyLook();
    }

    void setCameraState(boolean on, boolean intervalOn) {
        cameraOn = on;
        cameraIntervalOn = intervalOn;
        applyLook();
    }

    private void applyLook() {
        GradientDrawable bubbleShape = circle(RED);
        if (whisperEngine) {
            bubbleShape.setStroke(dp(ENGINE_RING_DP), ENGINE_RING);
        }
        bubble.setBackground(bubbleShape);
        boolean narrating = speaking && !speechPaused;
        bubbleIcon.setGlyph(narrating ? GlyphView.Glyph.WAVES : GlyphView.Glyph.ROBOT);
        bubbleIcon.setAnimated(narrating);
        speechPauseIcon.setGlyph(speechPaused ? GlyphView.Glyph.PLAY : GlyphView.Glyph.PAUSE);
        muteIcon.setGlyph(muted ? GlyphView.Glyph.MICROPHONE_OFF : GlyphView.Glyph.MICROPHONE);
        eyeIcon.setGlyph(cameraOn ? GlyphView.Glyph.EYE : GlyphView.Glyph.EYE_OFF);
        intervalIcon.setGlyph(cameraIntervalOn ? GlyphView.Glyph.INTERVAL : GlyphView.Glyph.INTERVAL_OFF);
        interval.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        snapshot.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        captionsIcon.setGlyph(captionsOn ? GlyphView.Glyph.CAPTIONS : GlyphView.Glyph.CAPTIONS_OFF);
        translationIcon.setGlyph(translationOn ? GlyphView.Glyph.TRANSLATE : GlyphView.Glyph.TRANSLATE_OFF);
        captions.setAlpha(whisperEngine ? 1f : DISABLED_ALPHA);
        translation.setAlpha(whisperEngine ? 1f : DISABLED_ALPHA);
        connectedOnlyIcon.setGlyph(connectedOnly ? GlyphView.Glyph.SHIELD_ON : GlyphView.Glyph.SHIELD_OFF);
        GradientDrawable diagnoseShape = circle(RED);
        if (diagnoseFixArmed) {
            diagnoseShape.setStroke(dp(ENGINE_RING_DP), ENGINE_RING);
        }
        diagnose.setBackground(diagnoseShape);
        applyDot();
        speechPause.setAlpha(speaking ? 1f : DISABLED_ALPHA);
        speechStop.setAlpha(speaking ? 1f : DISABLED_ALPHA);
    }

    private void applyDot() {
        int connectedColour = (Integer) colours.evaluate(ackBrightness, DOT_CONNECTED, DOT_BRIGHT);
        GradientDrawable dot = circle(claudeConnected ? connectedColour : DOT_OFF);
        dot.setStroke(dp(1) + (int) (ackBrightness * dp(DOT_GLOW_DP)), 0xFFFFFFFF);
        listeningDot.setBackground(dot);
    }

    private void relayout() {
        if (!shown) {
            return;
        }
        int visibility = showingPanel() ? View.VISIBLE : View.GONE;
        mute.setVisibility(visibility);
        connectedOnlySwitch.setVisibility(visibility);
        speechPause.setVisibility(visibility);
        speechStop.setVisibility(visibility);
        eye.setVisibility(visibility);
        interval.setVisibility(visibility);
        snapshot.setVisibility(visibility);
        termux.setVisibility(visibility);
        captions.setVisibility(visibility);
        translation.setVisibility(visibility);
        settings.setVisibility(visibility);
        screenshot.setVisibility(visibility);
        diagnose.setVisibility(visibility);
        quit.setVisibility(visibility);
        place(bubble, 0, 0, BUBBLE_DP);
        place(connectedOnlySwitch, -NEAR_DP, 0, OPTION_DP);
        place(quit, NEAR_DP, 0, OPTION_DP);
        place(eye, 0, -NEAR_DP, OPTION_DP);
        place(interval, -NEAR_DP, -NEAR_DP, OPTION_DP);
        place(snapshot, NEAR_DP, -NEAR_DP, OPTION_DP);
        place(mute, 0, NEAR_DP, OPTION_DP);
        place(speechPause, -NEAR_DP, NEAR_DP, OPTION_DP);
        place(speechStop, NEAR_DP, NEAR_DP, OPTION_DP);
        place(termux, 0, 2 * NEAR_DP, OPTION_DP);
        place(captions, NEAR_DP, 2 * NEAR_DP, OPTION_DP);
        place(translation, -NEAR_DP, 2 * NEAR_DP, OPTION_DP);
        place(settings, 0, 3 * NEAR_DP, OPTION_DP);
        place(screenshot, -NEAR_DP, 3 * NEAR_DP, OPTION_DP);
        place(diagnose, NEAR_DP, 3 * NEAR_DP, OPTION_DP);
        shownX = showingPanel() ? expandedBubbleX() : anchorX;
        shownY = showingPanel() ? expandedBubbleY() : anchorY;
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        params.x = shownX + dp(BUBBLE_DP) / 2 - screen.width() / 2;
        params.y = shownY + dp(BUBBLE_DP) / 2 + windowCentreBelowBubble() - screen.height() / 2;
        params.width = dp(showingPanel() ? LEFT_SPAN_DP + BUBBLE_DP + RIGHT_SPAN_DP : BUBBLE_DP);
        params.height = dp(showingPanel() ? UP_SPAN_DP + BUBBLE_DP + DOWN_SPAN_DP : BUBBLE_DP);
        windowManager.updateViewLayout(root, params);
        applyOpenFraction();
    }

    private int windowCentreBelowBubble() {
        return showingPanel() ? dp(DOWN_SPAN_DP - UP_SPAN_DP) / 2 : 0;
    }

    int leftEdgeOfExpandedPanel() {
        return expandedBubbleX() - dp(LEFT_SPAN_DP);
    }

    int topEdgeOfExpandedPanel() {
        return expandedBubbleY() - dp(UP_SPAN_DP);
    }

    int bubbleCenterX() {
        return expandedBubbleX() + dp(BUBBLE_DP) / 2;
    }

    int bubbleCenterY() {
        return shownY + dp(BUBBLE_DP) / 2;
    }

    private void place(View view, int centerOffsetXDp, int centerOffsetYDp, int sizeDp) {
        if (view != bubble) {
            optionOffsets.put(view, new int[] {centerOffsetXDp, centerOffsetYDp});
        }
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER);
        view.setLayoutParams(layout);
    }

    private void keepInsideScreen() {
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        int margin = dp(MARGIN_DP);
        int largest = dp(BUBBLE_DP) + margin;
        anchorX = Math.max(margin, Math.min(screen.width() - largest, anchorX));
        anchorY = Math.max(margin, Math.min(screen.height() - largest, anchorY));
    }

    private int expandedBubbleX() {
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        int minimumX = dp(MARGIN_DP) + dp(LEFT_SPAN_DP);
        int maximumX = screen.width() - dp(BUBBLE_DP) - dp(MARGIN_DP) - dp(RIGHT_SPAN_DP);
        return Math.max(minimumX, Math.min(maximumX, anchorX));
    }

    private int expandedBubbleY() {
        Rect screen = windowManager.getMaximumWindowMetrics().getBounds();
        int minimumY = dp(MARGIN_DP) + dp(UP_SPAN_DP);
        int maximumY = screen.height() - dp(BUBBLE_DP) - dp(MARGIN_DP) - dp(DOWN_SPAN_DP);
        return Math.max(minimumY, Math.min(maximumY, anchorY));
    }

    private FrameLayout option(GlyphView icon) {
        FrameLayout view = new FrameLayout(context);
        view.setBackground(circle(RED));
        view.addView(icon, new FrameLayout.LayoutParams(dp(OPTION_ICON_DP), dp(OPTION_ICON_DP), Gravity.CENTER));
        view.setVisibility(View.GONE);
        return view;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        return shape;
    }

    private int dp(int value) {
        return (int) (value * density);
    }

    private boolean onBubbleTouch(MotionEvent motion) {
        int action = motion.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragging = false;
            startRawX = motion.getRawX();
            startRawY = motion.getRawY();
            lastRawX = startRawX;
            lastRawY = startRawY;
        } else if (action == MotionEvent.ACTION_MOVE) {
            moveWhenDragged(motion);
        } else if (action == MotionEvent.ACTION_UP) {
            if (dragging) {
                savePosition();
            } else {
                toggleExpanded();
            }
        } else if (action == MotionEvent.ACTION_CANCEL && dragging) {
            savePosition();
        }
        return true;
    }

    private void moveWhenDragged(MotionEvent motion) {
        float totalX = motion.getRawX() - startRawX;
        float totalY = motion.getRawY() - startRawY;
        float slop = ViewConfiguration.get(context).getScaledTouchSlop() * DRAG_SLOP_FACTOR;
        boolean movedFarEnough = Math.abs(totalX) > slop || Math.abs(totalY) > slop;
        if (!dragging && movedFarEnough) {
            dragging = true;
        }
        if (dragging) {
            if (showingPanel()) {
                anchorX = shownX;
                anchorY = shownY;
            }
            anchorX += (int) (motion.getRawX() - lastRawX);
            anchorY += (int) (motion.getRawY() - lastRawY);
            keepInsideScreen();
            relayout();
        }
        lastRawX = motion.getRawX();
        lastRawY = motion.getRawY();
    }

    private boolean onTouchAroundPanel(MotionEvent motion) {
        boolean outside = motion.getActionMasked() == MotionEvent.ACTION_OUTSIDE;
        if (OutsideTapRule.collapsesPanel(outside, expanded)) {
            toggleExpanded();
        }
        return false;
    }

    private void toggleExpanded() {
        expanded = !expanded;
        if (openAnimation != null) {
            openAnimation.cancel();
        }
        relayout();
        openAnimation = ValueAnimator.ofFloat(openFraction, expanded ? 1f : 0f);
        openAnimation.setDuration(OPEN_ANIMATION_MS);
        openAnimation.setInterpolator(new AccelerateDecelerateInterpolator());
        openAnimation.addUpdateListener(animation -> {
            openFraction = (float) animation.getAnimatedValue();
            applyOpenFraction();
        });
        openAnimation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!expanded && openFraction <= 0f) {
                    relayout();
                }
            }
        });
        openAnimation.start();
    }

    private boolean showingPanel() {
        return expanded || openFraction > 0f;
    }

    private void applyOpenFraction() {
        float windowShift = -windowCentreBelowBubble();
        bubble.setTranslationY(windowShift);
        for (Map.Entry<View, int[]> option : optionOffsets.entrySet()) {
            View view = option.getKey();
            int[] offset = option.getValue();
            view.setTranslationX(dp(offset[0]) * openFraction);
            view.setTranslationY(dp(offset[1]) * openFraction + windowShift);
            view.setScaleX(openFraction);
            view.setScaleY(openFraction);
        }
    }

    private boolean onEyeTouch(View view, MotionEvent motion) {
        int type = motion.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN) {
            view.setBackground(circle(PRESSED_COLOR));
            eyeLongPressFired = false;
            touchHandler.postDelayed(this::fireEyeLongPress, ViewConfiguration.getLongPressTimeout());
        } else if (type == MotionEvent.ACTION_UP) {
            view.setBackground(circle(RED));
            touchHandler.removeCallbacksAndMessages(null);
            if (!eyeLongPressFired) {
                onCameraEye.run();
            }
        } else if (type == MotionEvent.ACTION_CANCEL) {
            view.setBackground(circle(RED));
            touchHandler.removeCallbacksAndMessages(null);
        }
        return true;
    }

    private void fireEyeLongPress() {
        eyeLongPressFired = true;
        onCameraEyeLongPress.run();
    }

    private boolean onTapTouch(View view, MotionEvent motion, boolean enabledNow, Runnable action) {
        int type = motion.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN && enabledNow) {
            view.setBackground(circle(PRESSED_COLOR));
        } else if (type == MotionEvent.ACTION_UP) {
            view.setBackground(circle(RED));
            if (enabledNow) {
                action.run();
            }
        } else if (type == MotionEvent.ACTION_CANCEL) {
            view.setBackground(circle(RED));
        }
        return true;
    }

    private void savePosition() {
        if (showingPanel()) {
            anchorX = shownX;
            anchorY = shownY;
        }
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putInt(PREFERENCE_X, anchorX)
            .putInt(PREFERENCE_Y, anchorY)
            .apply();
    }
}
