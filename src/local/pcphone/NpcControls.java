package local.pcphone;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;


// The user's controls over an NPC, laid over whatever view draws it (Host: the full-screen view, or the selected
// animated figure in the AR camera pane; mockup npc-controls.html, option N1_SIDE_RAIL, LAYOUT switches to N2 the bottom
// toolbar): the Pose button, on (filled, and named in the tag at the top left) or off, Undo, Reset and
// Save pose, a prompt bar at the bottom that sends what the user types to the session that showed the figure as a typed turn
// tagged "[npc] " ("[npc ar] " for the AR figure; or says no AI is connected), and the lock icons on locked body parts,
// following them as the view turns. With Pose off every touch goes to the view underneath (turn, tilt, zoom, pan; in AR the
// pane's own placing, moving, pinching and turning); with Pose on the first finger decides: on the body NpcPoseGestures reads
// the touch and the NPC's animator moves the body; in the air the full-screen view turns as ever (user, 2027-01-01; in
// AR the phone itself is the camera, so there the air does nothing). Every change goes through the animator and the npc commands (NpcAnimCommand.local), so the AI and the
// user steer one state and every client hears of it. Look says where the parts sit and which ones the view has itself:
// the AR pane keeps its own Undo, Redo and Reset row, which acts on the pose in Pose mode (edit) and on the placement in
// Camera mode, so the rail there has only Pose and Save, and a double tap in Camera mode stays the pane's taps.
final class NpcControls extends FrameLayout {

    enum Layout { TOP_ROW, SIDE_RAIL, BOTTOM_TOOLBAR }

    // The user's pick between the mockup's options (N1 recommended; not chosen yet on 2026-12-31).
    // 2027-01-01: the user wants the full-screen view's buttons in a row at the top, off the figure: half of them on
    // each side, the middle free for her head. The AR pane keeps the rail beside its own button column.
    static final Layout LAYOUT = Layout.TOP_ROW;

    static final int ACCENT = 0xFF7C9CFF;
    static final int POSE_ORANGE = 0xFFFF8A65;
    static final int BUTTON = 0xCC2A2A2A;
    static final int LOCK_YELLOW = 0xFFFFD54F;
    static final float BUTTON_DP = 52;
    static final long TICK_MS = 50;
    // The top row sits under the caption line.
    static final float TOP_ROW_DP = 66;

    // What the controls need from the view that draws the NPC: the npc command target (its animator, wake, model) and:
    interface Host extends NpcTarget {
        // The newest frame drawn, null before the first.
        NpcScreen screen();

        // Reset in Camera mode: the full-screen view back to its first angle (upright, from the front, level, fitted
        // size, centred); in AR the figure back as it was placed.
        void resetView();
    }

    // Where the parts sit and which of them the view has itself (see above).
    static final class Look {
        final Layout layout;
        final boolean editButtons;
        final boolean modeTag;
        final boolean doubleTapInCamera;
        // With Pose on, a touch that begins in the air goes to the view underneath (its camera).
        final boolean airIsCamera;
        final boolean barBackdrop;
        final float buttonDp;
        final float railEndDp;
        final float barBottomDp;
        final float barSideDp;
        final float toastBottomDp;

        Look(Layout layout, boolean editButtons, boolean modeTag, boolean doubleTapInCamera, boolean airIsCamera, boolean barBackdrop, float buttonDp, float railEndDp,
             float barBottomDp, float barSideDp, float toastBottomDp) {
            this.layout = layout;
            this.editButtons = editButtons;
            this.modeTag = modeTag;
            this.doubleTapInCamera = doubleTapInCamera;
            this.airIsCamera = airIsCamera;
            this.barBackdrop = barBackdrop;
            this.buttonDp = buttonDp;
            this.railEndDp = railEndDp;
            this.barBottomDp = barBottomDp;
            this.barSideDp = barSideDp;
            this.toastBottomDp = toastBottomDp;
        }
    }

    static final Look VIEWER = new Look(LAYOUT, true, LAYOUT != Layout.TOP_ROW, true, true, true, BUTTON_DP, 8, 0, 0, 150);
    // The AR pane: the rail beside the pane's button column (12 + 44 + 12 dp from the edge), the prompt bar above its
    // Undo, Redo and Reset row (10 + 48 dp from the bottom) and clear of the column and the figure list on both sides.
    static final Look AR = new Look(Layout.SIDE_RAIL, false, false, false, false, false, 44, 12 + 44 + 12, 10 + 48 + 8, 12 + 44 + 12, 130);

    private final Host host;
    private final Look look;
    private final float dp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView tag;
    private final LinearLayout rail;
    private final EditText prompt;
    private final TextView toast;
    private final Marks marks;
    private final Button pose;
    private final Button resetButton;
    private final LinearLayout bar;
    // The one-finger double tap anywhere on the figure (not on the rail or the prompt bar): the same as Reset.
    private final GestureDetector doubleTaps;
    private boolean tapsOnControls;
    private boolean posing;
    // The figure that stands still for Pose, or null.
    private NpcAnimator still;
    private Runnable modeListener;
    private NpcPoseGestures gestures;
    private final Runnable hideToast;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (gestures != null && gestures.busy()) {
                gestures.tick(SystemClock.uptimeMillis());
                main.postDelayed(this, TICK_MS);
            }
        }
    };
    private final Runnable connection = new Runnable() {
        @Override
        public void run() {
            prompt.setHint(VoiceService.claudeConnectedNow ? "Tell her what to do" : "No AI connected");
            main.postDelayed(this, 2000);
        }
    };

    NpcControls(Context context, Host host) {
        this(context, host, VIEWER);
    }

    NpcControls(Context context, Host host, Look look) {
        super(context);
        this.host = host;
        this.look = look;
        this.dp = context.getResources().getDisplayMetrics().density;
        marks = new Marks(context);
        addView(marks, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        tag = new TextView(context);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tag.setPadding(px(10), px(4), px(10), px(4));
        LayoutParams tagAt = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        tagAt.setMargins(px(10), px(56), 0, 0);
        addView(tag, tagAt);
        tag.setVisibility(look.modeTag ? View.VISIBLE : View.GONE);

        rail = new LinearLayout(context);
        pose = new Button(context, GlyphView.Glyph.POSE, "Pose", () -> mode(!posing));
        rail.addView(pose);
        resetButton = new Button(context, GlyphView.Glyph.RESET, "Reset", this::reset);
        if (look.editButtons) {
            rail.addView(new Button(context, GlyphView.Glyph.UNDO, "Undo", () -> command("undo", "Undone")));
            if (look.layout == Layout.TOP_ROW) {
                rail.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
            }
            rail.addView(resetButton);
        }
        rail.addView(new Button(context, GlyphView.Glyph.SAVE, "Save", () -> command("save-pose auto", null)));
        placeRail();

        doubleTaps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent event) {
                if (posing && inAir(event)) {
                    if (look.airIsCamera) {
                        host.resetView();
                        show(RESET_VIEW);
                    }
                } else {
                    reset();
                }
                return true;
            }
        });
        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        if (look.barBackdrop) {
            bar.setBackgroundColor(0xF21B1B1B);
            bar.setPadding(px(10), px(10), px(10), px(18));
        }
        prompt = new EditText(context);
        prompt.setSingleLine(true);
        prompt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        prompt.setImeOptions(EditorInfo.IME_ACTION_SEND);
        prompt.setTextColor(0xFFEEEEEE);
        prompt.setHintTextColor(0xFF9AAAAA);
        prompt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        prompt.setPadding(px(16), 0, px(16), 0);
        prompt.setBackground(round(0xFF111111, px(24), 0xFF444444));
        prompt.setOnEditorActionListener((view, action, event) -> {
            send();
            return true;
        });
        bar.addView(prompt, new LinearLayout.LayoutParams(0, px(48), 1));
        GlyphView sendIcon = new GlyphView(context);
        sendIcon.setGlyph(GlyphView.Glyph.SEND);
        sendIcon.setColour(Color.BLACK);
        sendIcon.setPadding(px(12), px(12), px(12), px(12));
        sendIcon.setBackground(round(ACCENT, px(24), 0));
        sendIcon.setContentDescription("Send to the AI");
        sendIcon.setOnClickListener(view -> send());
        LinearLayout.LayoutParams sendAt = new LinearLayout.LayoutParams(px(48), px(48));
        sendAt.setMargins(px(8), 0, 0, 0);
        bar.addView(sendIcon, sendAt);
        LayoutParams barAt = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        barAt.setMargins(px(look.barSideDp), 0, px(look.barSideDp), px(look.barBottomDp));
        addView(bar, barAt);

        toast = new TextView(context);
        toast.setTextColor(Color.WHITE);
        toast.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        toast.setPadding(px(16), px(10), px(16), px(10));
        toast.setBackground(round(0xFF323232, px(8), 0));
        toast.setGravity(Gravity.CENTER);
        toast.setVisibility(View.GONE);
        LayoutParams toastAt = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toastAt.setMargins(px(16), 0, px(16), px(look.toastBottomDp));
        addView(toast, toastAt);
        hideToast = () -> toast.setVisibility(View.GONE);
        mode(false);
        main.post(connection);
    }

    private void placeRail() {
        LayoutParams at;
        if (look.layout == Layout.TOP_ROW) {
            rail.setOrientation(LinearLayout.HORIZONTAL);
            at = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
            at.setMargins(px(6), px(TOP_ROW_DP), px(6), 0);
        } else if (look.layout == Layout.SIDE_RAIL) {
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setBackground(null);
            rail.setPadding(0, 0, 0, 0);
            at = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
            at.setMargins(0, 0, px(look.railEndDp), 0);
        } else {
            rail.setOrientation(LinearLayout.HORIZONTAL);
            rail.setBackground(round(0xCC1E1E1E, px(28), 0));
            rail.setPadding(px(6), px(6), px(6), px(6));
            at = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            at.setMargins(0, 0, 0, px(84));
        }
        addView(rail, at);
    }

    // Reset, the same for the button and a double tap (two triggers of one action, user 2026-12-31: either can be
    // removed later): in Camera mode the view goes back to its first angle, in Pose mode the body to the rest pose with
    // the locks removed.
    void reset() {
        if (posing) {
            command("reset", RESET_POSE);
        } else {
            host.resetView();
            show(RESET_VIEW);
        }
    }

    static final String RESET_POSE = "Body back to the rest pose, locks removed";
    static final String RESET_VIEW = "View back to the start: upright, from the front";

    // What Reset (and a double tap) does in this mode, for the button's description.
    static String resetHint(boolean posing) {
        return posing ? "Reset pose (also a double tap)" : "Reset view (also a double tap)";
    }

    // Every touch passes here first: a double tap on the figure (not on the rail or the prompt bar) resets, in either
    // mode (in AR only in Pose mode: in Camera mode taps place and move the figure); the touch then goes on as before
    // (Pose mode to the gestures, Camera mode to the view underneath).
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            tapsOnControls = onRail(event) || inside(bar, event);
        }
        if (!tapsOnControls && (posing || look.doubleTapInCamera)) {
            doubleTaps.onTouchEvent(event);
        }
        return super.dispatchTouchEvent(event);
    }

    // The touch lies beside the body (NpcPoseGestures.hit); before the first drawing everything is air.
    private boolean inAir(MotionEvent event) {
        return gestures == null || gestures.hit(event.getX(), event.getY()) < 0;
    }

    // Pose mode is on: Undo, Redo and Reset act on the pose.
    boolean posing() {
        return posing;
    }

    // The view's own Undo or Redo button in Pose mode (AR): the pose's step back or forward.
    void edit(String verb) {
        command(verb, "undo".equals(verb) ? "Undone" : "Redone");
    }

    // Told on the main thread when the mode changes.
    void onModeChange(Runnable listener) {
        modeListener = listener;
    }

    // On one of the rail's buttons; the room between them belongs to the figure.
    private boolean onRail(MotionEvent event) {
        for (int i = 0; i < rail.getChildCount(); i++) {
            View child = rail.getChildAt(i);
            float x = event.getX() - rail.getLeft();
            float y = event.getY() - rail.getTop();
            if (child.isClickable() && x >= child.getLeft() && x < child.getRight() && y >= child.getTop() && y < child.getBottom()) {
                return true;
            }
        }
        return false;
    }

    private static boolean inside(View view, MotionEvent event) {
        return view.getVisibility() == View.VISIBLE && event.getX() >= view.getLeft() && event.getX() < view.getRight()
            && event.getY() >= view.getTop() && event.getY() < view.getBottom();
    }

    private void mode(boolean wantPose) {
        if (posing && !wantPose && gestures != null) {
            gestures.cancel();
        }
        posing = wantPose;
        standStill(wantPose);
        pose.on(wantPose);
        tag.setText("Pose");
        tag.setVisibility(look.modeTag && wantPose ? View.VISIBLE : View.GONE);
        resetButton.setContentDescription(resetHint(wantPose));
        tag.setTextColor(Color.BLACK);
        tag.setBackground(round(POSE_ORANGE, px(12), 0));
        marks.invalidate();
        if (wantPose && host.animator() == null) {
            show("Still loading the 3D file");
        }
        if (wantPose) {
            NpcAnimCommand.used(host);
        }
        if (modeListener != null) {
            modeListener.run();
        }
    }

    // A new frame was drawn (the host calls this on the main thread).
    void onFrame() {
        standStill(posing);
        if (gestures != null) {
            gestures.frame(host.screen());
        }
        marks.invalidate();
    }

    void close() {
        standStill(false);
        main.removeCallbacksAndMessages(null);
    }

    // While Pose is on, the figure's standing motion pauses, also when its file is loaded only then.
    private void standStill(boolean on) {
        NpcAnimator now = on ? host.animator() : null;
        if (now == still) {
            return;
        }
        NpcAnimator before = still;
        still = now;
        if (before != null) {
            before.submit(() -> before.still(false));
        }
        if (now != null) {
            now.submit(() -> now.still(true));
        }
        host.wake();
    }

    private void command(String line, String done) {
        if (host.animator() == null) {
            show("Still loading the 3D file");
            return;
        }
        NpcAnimCommand.local(getContext(), host, line, answer -> {
            if (!answer.optBoolean("ok")) {
                String error = answer.optString("error");
                show(error.startsWith("nothing to") ? "Nothing to " + error.substring("nothing to ".length()) : error);
            } else if (line.startsWith("save-pose")) {
                show("Pose saved as \"" + answer.optString("saved") + "\" (the AI can play it)");
            } else if (done != null) {
                show(done);
            }
            marks.invalidate();
        });
        host.wake();
    }

    private void send() {
        String text = prompt.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        NpcAnimCommand.used(host);
        // The text leaves the box only once the service has handed it over or queued it.
        VoiceService.npcPromptReply = (taken, message) -> {
            if (taken && prompt.getText().toString().trim().equals(text)) {
                prompt.setText("");
            }
            show(message);
        };
        getContext().startForegroundService(new Intent(getContext(), VoiceService.class)
            .setAction(VoiceService.ACTION_SEND_NPC_PROMPT).putExtra(VoiceService.EXTRA_TEXT, text)
            .putExtra(VoiceService.EXTRA_NPC_VIEW, host.view()).putExtra(VoiceService.EXTRA_NPC_MODEL, host.model()));
        InputMethodManager keyboard = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(prompt.getWindowToken(), 0);
        }
    }

    private void show(String text) {
        toast.setText(text);
        toast.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideToast);
        main.postDelayed(hideToast, 2200);
    }

    // ---- Pose mode ----

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!posing) {
            return false;
        }
        NpcAnimator animator = host.animator();
        if (animator == null) {
            return true;
        }
        if (gestures == null) {
            gestures = new NpcPoseGestures(animator.rig, animator.body(), dp, new Moves(animator));
        }
        gestures.frame(host.screen());
        // The first finger decides, until the last one lifts.
        if (look.airIsCamera && event.getActionMasked() == MotionEvent.ACTION_DOWN && inAir(event)) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                NpcAnimCommand.used(host);
                gestures.down(event.getPointerId(index), event.getX(index), event.getY(index), now);
                main.removeCallbacks(tick);
                main.postDelayed(tick, TICK_MS);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                gestures.down(event.getPointerId(index), event.getX(index), event.getY(index), now);
                main.removeCallbacks(tick);
                main.postDelayed(tick, TICK_MS);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    gestures.move(event.getPointerId(i), event.getX(i), event.getY(i), now);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                gestures.up(event.getPointerId(index), now);
                break;
            case MotionEvent.ACTION_CANCEL:
                gestures.cancel();
                break;
            default:
                break;
        }
        return true;
    }

    // What the fingers do, handed to the animator on its thread.
    private final class Moves implements NpcPoseGestures.Actions {
        private final NpcAnimator animator;

        Moves(NpcAnimator animator) {
            this.animator = animator;
        }

        @Override
        public void grab(int finger, int node, double[] target) {
            for (int locked : animator.lockedNow) {
                if (locked == node) {
                    show(animator.rig.names[node] + " is locked; hold it still to unlock it");
                    return;
                }
            }
            animator.submit(() -> animator.grab(finger, node, target));
            host.wake();
        }

        @Override
        public void grabHolding(int finger, int node, int pin, double[] target) {
            animator.submit(() -> animator.grab(finger, node, target, pin));
        }

        @Override
        public void seenFrom(int finger, double[] toward) {
            animator.submit(() -> animator.seenFrom(finger, toward));
        }

        @Override
        public void drag(int finger, double[] target) {
            animator.submit(() -> animator.drag(finger, target));
            host.wake();
        }

        @Override
        public void release(int finger) {
            animator.submit(() -> animator.release(finger));
            host.wake();
            NpcAnimCommand.announce();
        }

        @Override
        public void toggleLock(int node) {
            boolean locked = false;
            for (int n : animator.lockedNow) {
                locked |= n == node;
            }
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
            String name = animator.rig.names[node];
            command((locked ? "unlock " : "lock ") + name, (locked ? "Unlocked " : "Locked ") + name);
        }

        @Override
        public void hint(String text) {
            show(text);
        }

        @Override
        public void twist(int node, int other, double degrees, double spread, double[] toward) {
            animator.submit(() -> animator.twist(node, other, degrees, spread, toward));
            host.wake();
        }

        @Override
        public void twistEnd() {
            animator.submit(animator::twistEnd);
            host.wake();
            NpcAnimCommand.announce();
        }
    }

    // ---- drawing ----

    // The lock icons on locked parts, and in Pose mode a dot on every part that can be dragged and a ring on the dragged ones.
    private final class Marks extends View {
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint yellow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private boolean[] grabbable;

        Marks(Context context) {
            super(context);
            dot.setColor(0x88FF8A65);
            ring.setColor(POSE_ORANGE);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2.5f * dp);
            white.setColor(Color.WHITE);
            white.setStyle(Paint.Style.STROKE);
            white.setStrokeCap(Paint.Cap.ROUND);
            yellow.setColor(LOCK_YELLOW);
            dark.setColor(0xFF141414);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            NpcAnimator animator = host.animator();
            NpcScreen screen = host.screen();
            if (animator == null || screen == null) {
                return;
            }
            if (posing) {
                if (grabbable == null) {
                    grabbable = NpcPoseGestures.grabbable(animator.rig);
                }
                for (int n = 0; n < grabbable.length; n++) {
                    if (grabbable[n]) {
                        float[] p = screen.node(n);
                        canvas.drawCircle(p[0], p[1], 3.5f * dp, dot);
                    }
                }
                for (int n : animator.grabbedNow) {
                    float[] p = screen.node(n);
                    canvas.drawCircle(p[0], p[1], 14 * dp, ring);
                }
            }
            for (int n : animator.lockedNow) {
                float[] p = screen.node(n);
                lock(canvas, p[0], p[1] - 18 * dp, 22 * dp);
            }
        }

        // The lock icon (draw-icons preview lock_real4x.png): a white shackle and a yellow body with a dark keyhole, on a
        // dark edge so it reads on any colour, size px wide, centred on (x, y).
        private void lock(Canvas canvas, float x, float y, float size) {
            float unit = size / 24f;
            canvas.save();
            canvas.translate(x - 12 * unit, y - 12 * unit);
            canvas.scale(unit, unit);
            Paint edge = new Paint(white);
            edge.setColor(0xFF141414);
            edge.setStrokeWidth(5f);
            drawShackle(canvas, edge);
            box.set(3.8f, 9.8f, 20.2f, 22.2f);
            canvas.drawRoundRect(box, 3.6f, 3.6f, dark);
            white.setStrokeWidth(2.6f);
            drawShackle(canvas, white);
            box.set(5f, 11f, 19f, 21f);
            canvas.drawRoundRect(box, 2.5f, 2.5f, yellow);
            canvas.drawCircle(12f, 15.2f, 1.7f, dark);
            box.set(11.2f, 15.2f, 12.8f, 18.6f);
            canvas.drawRoundRect(box, 0.6f, 0.6f, dark);
            canvas.restore();
        }

        private void drawShackle(Canvas canvas, Paint paint) {
            Path shackle = new Path();
            shackle.moveTo(7.4f, 12f);
            shackle.lineTo(7.4f, 9.5f);
            shackle.arcTo(new RectF(7.4f, 4.9f, 16.6f, 14.1f), 180f, 180f, false);
            shackle.lineTo(16.6f, 12f);
            canvas.drawPath(shackle, paint);
        }
    }

    // A round rail button: its icon over its label, filled with the accent colour when on.
    private final class Button extends LinearLayout {
        private final GlyphView icon;
        private final TextView label;

        Button(Context context, GlyphView.Glyph glyph, String text, Runnable action) {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            icon = new GlyphView(context);
            icon.setGlyph(glyph);
            addView(icon, new LayoutParams(px(look.buttonDp * 22 / BUTTON_DP), px(look.buttonDp * 22 / BUTTON_DP)));
            label = new TextView(context);
            label.setText(text);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            label.setGravity(Gravity.CENTER);
            addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            setContentDescription(text);
            setOnClickListener(view -> action.run());
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(px(look.buttonDp), px(look.buttonDp));
            size.setMargins(px(5), px(5), px(5), px(5));
            setLayoutParams(size);
            on(false);
        }

        void on(boolean on) {
            setBackground(round(on ? ACCENT : BUTTON, px(look.buttonDp / 2), 0));
            icon.setColour(on ? Color.BLACK : 0xFFEEEEEE);
            icon.setBackdrop(on ? ACCENT : BUTTON);
            label.setTextColor(on ? Color.BLACK : 0xFFEEEEEE);
        }
    }

    private static GradientDrawable round(int colour, float radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(colour);
        shape.setCornerRadius(radius);
        if (border != 0) {
            shape.setStroke(2, border);
        }
        return shape;
    }

    private int px(float value) {
        return Math.round(value * dp);
    }
}
