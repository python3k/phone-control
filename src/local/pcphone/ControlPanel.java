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
    private static final int FIST_DP = 22;
    private static final int HANDS_GLOW = 0xFFFFC400;
    private static final int EYES_LOOKING = 0xFF2979FF;
    // The robot's mouth fades between red and amber while the voice speaks (speaking-mouth mockup M1_SOLID + AMBER,
    // mouth-animation mockup A1_FADE: about one cycle a second, never fully back to red).
    private static final int MOUTH_SPEAKING = 0xFFFFC400;
    private static final int MOUTH_REST = 0xFFC62828;
    private static final float MOUTH_LOWEST = 0.15f;
    private static final long MOUTH_HALF_CYCLE_MS = 500;
    private static final int HANDS_ACTIVE = 0xFFFF1744;
    enum Hands { IDLE, ACTING }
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
    private static final float BULB_RING_UNITS = 0.43f;
    private static final float BULB_PULSE_UNITS = 0.86f;
    private static final long OPEN_ANIMATION_MS = 220; // provisional: how long the buttons take to fly out of the bubble and back
    private static final long ACK_PULSE_MS = 5000; // provisional: how long the dot pulses after the AI received a request
    private static final int ACK_PULSE_CYCLES = 4; // provisional: bright and back to normal this many times in that time
    private static final int FIX_ARMED_RING = 0xFFE65100;
    private static final int FIX_ARMED_RING_DP = 3;
    private static final int VISION_RING = 0xFFFFD400;
    private static final int VISION_RING_DP = 3;
    private static final String PREFERENCES = "control_panel";
    private static final String PREFERENCE_X = "bubble_x";
    private static final String PREFERENCE_Y = "bubble_y";

    private final Context context;
    private final WindowManager windowManager;
    private final Runnable onMuteSwitch;
    private final Runnable onSoundSwitch;
    private final Runnable onCameraEye;
    private final Runnable onCameraEyeLongPress;
    private final Runnable onSnapshot;
    private final Runnable onOpenTermux;
    private final Runnable onToggleCaptions;
    private final Runnable onOpenSettings;
    private final Runnable onCameraInterval;
    private final Runnable onScreenshot;
    private final Runnable onDiagnose;
    private final Runnable onVision;
    private final Runnable onTranslation;
    private final Handler touchHandler = new Handler(Looper.getMainLooper());
    private final float density;
    private final FrameLayout root;
    private final FrameLayout bubble;
    private final GlyphView bubbleIcon;
    private final GlyphView muteIcon;
    private final GlyphView soundIcon;
    private final GlyphView eyeIcon;
    private final FrameLayout eye;
    private final GlyphView intervalIcon;
    private final FrameLayout interval;
    private final FrameLayout snapshot;
    private final FrameLayout vision;
    private final FrameLayout translation;
    private final GlyphView translationIcon;
    private final FrameLayout screenshot;
    private final FrameLayout diagnose;
    private final FrameLayout termux;
    private final FrameLayout captions;
    private final GlyphView captionsIcon;
    private final FrameLayout settings;
    private final FrameLayout mute;
    private final FrameLayout sound;
    private final EarsView ears;
    private final FistView leftHand;
    private final FistView rightHand;
    private Hands hands = Hands.IDLE;
    private final ValueAnimator ackPulse = ValueAnimator.ofFloat(0f, 1f);
    private final ArgbEvaluator colours = new ArgbEvaluator();
    private final ValueAnimator mouthFade = ValueAnimator.ofFloat(1f, MOUTH_LOWEST);
    private WindowManager.LayoutParams params;
    private boolean shown;
    private boolean expanded;
    private float openFraction;
    private ValueAnimator openAnimation;
    private final Map<View, int[]> optionOffsets = new HashMap<>();
    private boolean speaking;
    private boolean muted;
    private int lastAckSerial;
    private float ackBrightness;
    private boolean claudeConnected;
    private boolean cameraOn;
    private boolean cameraIntervalOn;
    private boolean visionOn;
    private boolean translationOn;
    private boolean captionsOn;
    private boolean diagnoseFixArmed;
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

    ControlPanel(Context context, WindowManager windowManager, Runnable onMuteSwitch, Runnable onSoundSwitch,
                 Runnable onCameraEye, Runnable onCameraEyeLongPress, Runnable onCameraInterval, Runnable onSnapshot, Runnable onOpenTermux, Runnable onToggleCaptions, Runnable onOpenSettings, Runnable onScreenshot, Runnable onDiagnose, Runnable onVision, Runnable onTranslation) {
        this.context = context;
        this.windowManager = windowManager;
        this.onMuteSwitch = onMuteSwitch;
        this.onSoundSwitch = onSoundSwitch;
        this.onCameraEye = onCameraEye;
        this.onCameraEyeLongPress = onCameraEyeLongPress;
        this.onSnapshot = onSnapshot;
        this.onOpenTermux = onOpenTermux;
        this.onToggleCaptions = onToggleCaptions;
        this.onOpenSettings = onOpenSettings;
        this.onCameraInterval = onCameraInterval;
        this.onScreenshot = onScreenshot;
        this.onDiagnose = onDiagnose;
        this.onVision = onVision;
        this.onTranslation = onTranslation;
        this.density = context.getResources().getDisplayMetrics().density;
        root = new FrameLayout(context);
        bubble = new FrameLayout(context);
        bubble.setBackground(circle(RED));
        bubbleIcon = new GlyphView(context);
        bubbleIcon.setGlyph(GlyphView.Glyph.ROBOT);
        bubble.addView(bubbleIcon, new FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER));
        muteIcon = new GlyphView(context);
        mute = option(muteIcon);
        soundIcon = new GlyphView(context);
        soundIcon.setGlyph(GlyphView.Glyph.SPEAKER_OFF);
        sound = option(soundIcon);
        eyeIcon = new GlyphView(context);
        eye = option(eyeIcon);
        intervalIcon = new GlyphView(context);
        interval = option(intervalIcon);
        GlyphView snapshotIcon = new GlyphView(context);
        snapshotIcon.setGlyph(GlyphView.Glyph.SNAPSHOT);
        snapshot = option(snapshotIcon);
        GlyphView visionIcon = new GlyphView(context);
        visionIcon.setGlyph(GlyphView.Glyph.SCAN);
        vision = option(visionIcon);
        translationIcon = new GlyphView(context);
        translationIcon.setGlyph(GlyphView.Glyph.TRANSLATE_OFF);
        translation = option(translationIcon);
        GlyphView termuxIcon = new GlyphView(context);
        termuxIcon.setGlyph(GlyphView.Glyph.TERMINAL);
        termux = option(termuxIcon);
        captionsIcon = new GlyphView(context);
        captions = option(captionsIcon);
        GlyphView settingsIcon = new GlyphView(context);
        settingsIcon.setGlyph(GlyphView.Glyph.COG);
        settings = option(settingsIcon);
        GlyphView screenshotIcon = new GlyphView(context);
        screenshotIcon.setGlyph(GlyphView.Glyph.SCREENSHOT);
        screenshot = option(screenshotIcon);
        GlyphView diagnoseIcon = new GlyphView(context);
        diagnoseIcon.setGlyph(GlyphView.Glyph.WRENCH);
        diagnose = option(diagnoseIcon);
        bubble.setClipChildren(false);
        ears = new EarsView(context, dp(ICON_DP));
        ears.setLook(HANDS_ACTIVE, HANDS_GLOW);
        bubble.addView(ears, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        leftHand = fist(context, Gravity.BOTTOM | Gravity.START, false);
        rightHand = fist(context, Gravity.BOTTOM | Gravity.END, true);
        applyHands();
        mouthFade.setDuration(MOUTH_HALF_CYCLE_MS);
        mouthFade.setRepeatMode(ValueAnimator.REVERSE);
        mouthFade.setRepeatCount(ValueAnimator.INFINITE);
        mouthFade.addUpdateListener(animation ->
            bubbleIcon.setMouthColour((Integer) colours.evaluate((float) animation.getAnimatedValue(), MOUTH_REST, MOUTH_SPEAKING)));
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
        sound.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onSoundSwitch));
        eye.setOnTouchListener((view, motion) -> onEyeTouch(view, motion));
        interval.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onCameraInterval));
        snapshot.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onSnapshot));
        vision.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onVision));
        translation.setOnTouchListener((view, motion) -> onTapTouch(view, motion, cameraOn, onTranslation));
        termux.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onOpenTermux));
        captions.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onToggleCaptions));
        settings.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onOpenSettings));
        screenshot.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onScreenshot));
        diagnose.setOnTouchListener((view, motion) -> onTapTouch(view, motion, true, onDiagnose));
        root.addView(mute);
        root.addView(sound);
        root.addView(eye);
        root.addView(interval);
        root.addView(snapshot);
        root.addView(vision);
        root.addView(translation);
        root.addView(termux);
        root.addView(captions);
        root.addView(settings);
        root.addView(screenshot);
        root.addView(diagnose);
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
        mouthFade.cancel();
        if (openAnimation != null) {
            openAnimation.cancel();
        }
        windowManager.removeView(root);
        shown = false;
        expanded = false;
        openFraction = 0f;
    }

    void setSoundState(boolean on) {
        soundIcon.setGlyph(on ? GlyphView.Glyph.SPEAKER : GlyphView.Glyph.SPEAKER_OFF);
    }

    void setState(boolean speaking, boolean muted, int ackSerial, boolean claudeConnected) {
        this.speaking = speaking;
        this.muted = muted;
        boolean received = ackSerial != lastAckSerial;
        lastAckSerial = ackSerial;
        this.claudeConnected = claudeConnected;
        applyLook();
        relayout();
        if (received && claudeConnected && shown) {
            ackPulse.cancel();
            ackPulse.start();
        }
    }

    void setPaneState(boolean captionsShown) {
        captionsOn = captionsShown;
        applyLook();
    }

    void setTranscriptionState(boolean busy) {
        ears.setLit(busy);
    }

    // The robot's hands appear only while an AI operates the screen (and a short hold after): glowing red fists.
    // Steered by the app itself, never by what the AI reports.
    void setHandsState(Hands wanted) {
        if (wanted == hands) {
            return;
        }
        hands = wanted;
        applyHands();
    }

    // The robot's eyes turn solid blue while an AI looks at the screen (read, shot, current); never while it acts.
    void setEyesLit(boolean lit) {
        bubbleIcon.setEyeColour(lit ? EYES_LOOKING : 0);
    }

    private FistView fist(Context context, int gravity, boolean mirrored) {
        FistView hand = new FistView(context, mirrored);
        bubble.addView(hand, new FrameLayout.LayoutParams(dp(FIST_DP), dp(FIST_DP), gravity));
        return hand;
    }

    private void applyHands() {
        int visibility = hands == Hands.ACTING ? View.VISIBLE : View.INVISIBLE;
        leftHand.setVisibility(visibility);
        rightHand.setVisibility(visibility);
        paintHands(HANDS_ACTIVE, 1f);
    }

    private void paintHands(int colour, float glow) {
        leftHand.setLook(colour, HANDS_GLOW, glow);
        rightHand.setLook(colour, HANDS_GLOW, glow);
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

    void setVisionState(boolean on, boolean translating) {
        visionOn = on;
        translationOn = translating;
        applyLook();
    }

    private void applyLook() {
        GradientDrawable bubbleShape = circle(RED);
        bubble.setBackground(bubbleShape);
        applyMouth();
        muteIcon.setGlyph(muted ? GlyphView.Glyph.MICROPHONE_OFF : GlyphView.Glyph.MICROPHONE);
        eyeIcon.setGlyph(cameraOn ? GlyphView.Glyph.EYE : GlyphView.Glyph.EYE_OFF);
        intervalIcon.setGlyph(cameraIntervalOn ? GlyphView.Glyph.INTERVAL : GlyphView.Glyph.INTERVAL_OFF);
        interval.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        snapshot.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        vision.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        translation.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        vision.setBackground(visionLook());
        translationIcon.setGlyph(translationOn ? GlyphView.Glyph.TRANSLATE : GlyphView.Glyph.TRANSLATE_OFF);
        captionsIcon.setGlyph(captionsOn ? GlyphView.Glyph.CAPTIONS : GlyphView.Glyph.CAPTIONS_OFF);
        GradientDrawable diagnoseShape = circle(RED);
        if (diagnoseFixArmed) {
            diagnoseShape.setStroke(dp(FIX_ARMED_RING_DP), FIX_ARMED_RING);
        }
        diagnose.setBackground(diagnoseShape);
        applyDot();
    }

    // Vision on: a yellow ring around the red button (mockup V1_SCAN).
    private GradientDrawable visionLook() {
        GradientDrawable shape = circle(RED);
        if (visionOn) {
            shape.setStroke(dp(VISION_RING_DP), VISION_RING);
        }
        return shape;
    }

    private void applyMouth() {
        if (!speaking) {
            mouthFade.cancel();
            bubbleIcon.setMouthColour(0);
        } else if (!mouthFade.isStarted()) {
            mouthFade.start();
        }
    }

    private void applyDot() {
        int connectedColour = (Integer) colours.evaluate(ackBrightness, DOT_CONNECTED, DOT_BRIGHT);
        bubbleIcon.setAntenna(claudeConnected ? connectedColour : DOT_OFF, BULB_RING_UNITS + ackBrightness * BULB_PULSE_UNITS);
    }

    private void relayout() {
        if (!shown) {
            return;
        }
        int visibility = showingPanel() ? View.VISIBLE : View.GONE;
        mute.setVisibility(visibility);
        sound.setVisibility(visibility);
        eye.setVisibility(visibility);
        interval.setVisibility(visibility);
        snapshot.setVisibility(visibility);
        vision.setVisibility(visibility);
        translation.setVisibility(visibility);
        termux.setVisibility(visibility);
        captions.setVisibility(visibility);
        settings.setVisibility(visibility);
        screenshot.setVisibility(visibility);
        diagnose.setVisibility(visibility);
        place(bubble, 0, 0, BUBBLE_DP);
        place(eye, 0, -NEAR_DP, OPTION_DP);
        place(interval, -NEAR_DP, -NEAR_DP, OPTION_DP);
        place(snapshot, NEAR_DP, -NEAR_DP, OPTION_DP);
        place(vision, NEAR_DP, 0, OPTION_DP);
        place(translation, -NEAR_DP, 0, OPTION_DP);
        place(mute, 0, NEAR_DP, OPTION_DP);
        place(sound, NEAR_DP, NEAR_DP, OPTION_DP);
        place(termux, 0, 2 * NEAR_DP, OPTION_DP);
        place(captions, NEAR_DP, 2 * NEAR_DP, OPTION_DP);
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
        AppLog.info("floating panel " + (expanded ? "opened" : "closed"));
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
            view.setBackground(view == vision ? visionLook() : circle(RED));
            if (enabledNow) {
                action.run();
            }
        } else if (type == MotionEvent.ACTION_CANCEL) {
            view.setBackground(view == vision ? visionLook() : circle(RED));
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
