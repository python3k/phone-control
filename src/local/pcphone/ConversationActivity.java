package local.pcphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.Layout;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupMenu;
import java.util.function.Consumer;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class ConversationActivity extends Activity {

    private static final int BACKGROUND = Color.parseColor("#14141F");
    private static final int MENU_BACKGROUND = Color.parseColor("#1E1E2C");
    private static final int TEXT = Color.WHITE;
    private static final int HINT = Color.parseColor("#8A8AA8");
    private static final int GREEN = Color.parseColor("#43D17A");
    private static final int GREY = Color.parseColor("#6B6B80");
    private static final int GPU_BLUE = Color.parseColor("#4CC3FF");
    private static final int BUTTON_RED = 0xFFC62828;
    private static final int ERASER_TINT = 0x80C62828;
    private static final int ERASER_RING = 0xCCE57373;
    private static final int USER_BUBBLE = Color.parseColor("#2E4A7A");
    // Chosen in the chat-width mockup (W3_CLAUDE_FULL): Claude's bubbles may use the whole chat width, the user's 80%.
    private static final float CLAUDE_MAX_SHARE = 1f;
    private static final float USER_MAX_SHARE = 0.8f;
    private static final int CLAUDE_BUBBLE = Color.parseColor("#2A2A3A");
    private static final int QUOTE_IN_BUBBLE = 0x66000000;
    private static final int THREAD_LINE = Color.parseColor("#3A3A55");
    private static final int EDGE_DP = 16;
    private static final int MENU_MAX_DP = 320;
    private static final long SLIDE_MS = 180;
    private static final long DRAFT_SAVE_DELAY_MS = 500;
    private static final String DRAFTS = "drafts";
    static final String EXTRA_VIEW_SESSION = "view_session";

    private FrameLayout root;
    private FoldingPage page;
    private LinearLayout menu;
    private LinearLayout menuSessions;
    private View scrim;
    private TextView title;
    private View titleDot;
    private LinearLayout messages;
    private ScrollView messagesScroll;
    private EditText input;
    // True while the user is working in the main message box: it keeps the cursor after sending and when messages arrive.
    private boolean mainInputActive;
    private TextView sendButton;
    private LinearLayout titleIcons;
    private TextView presence;
    private android.animation.ObjectAnimator typingPulse;
    private static final long BUSY_RECHECK_MS = 60 * 1000;
    private static final int PICK_NPC_PICTURE = 41;
    private static final int PICK_NPC_VIEWS = 42;
    private static final int PICK_NPC_FILE = 43;
    // Android has no settled MIME type for OBJ or PLY, so providers report many; the name or header is checked after.
    static final String[] MESH_FILE_TYPES = {"model/obj", "model/x-obj", "application/x-tgif", "application/x-ply", "model/x-ply",
        "application/ply", "model/gltf-binary", "text/plain", "application/octet-stream"};
    private static final int NPC_SHEET_THUMB_PX = 160;
    private static final int NPC_THUMB_DP = 64;
    private static final int NPC_THUMB_WIDTH_DP = 52;
    private static final int NPC_LIST_MARGIN_DP = 6;
    private static final int NPC_SCROLLBAR_DP = 4;
    private static final int NPC_THUMB_EDGE = 0x59FFFFFF;
    // The X and the eye on a thumbnail: a dark dot this wide; the eye's touch area reaches past it into its corner.
    private static final int NPC_THUMB_BUTTON_DP = 22;
    private static final int NPC_EYE_TOUCH_WIDTH_DP = 28;
    private static final int NPC_EYE_TOUCH_HEIGHT_DP = 32;
    private static final float NPC_HIDDEN_ALPHA = 0.35f;
    private static final long LONG_PRESS_MS = 500;
    private static final int PANE_BUTTON_DP = 44;
    private static final int PANE_BUTTON_SMALLEST_DP = 36;
    private static final int PANE_BUTTON_GAP_DP = 12;
    private static final int PANE_BUTTON_MIN_GAP_DP = 4;
    private static final int TOUCH_TARGET_DP = 48;
    // "Fix here" and the turn button: this far from the pane's top, below the zoom label (8 dp down, about 20 dp high).
    private static final int FIX_TOP_DP = 36;
    private static final String FIX_TEXT = "\u2713 Fix here";
    // The undo, redo and reset row: this far above the pane's bottom, its buttons this far apart.
    private static final int NPC_EDIT_BOTTOM_DP = 10;
    private static final int NPC_EDIT_GAP_DP = 12;
    private static final long ZOOM_LABEL_MS = 900;
    // How near a figure the midpoint of a two-finger twist may be to turn it (FigureYaw), dp.
    private static final int YAW_MARGIN_DP = 48;
    private static final int PANE_RING_DP = 3;
    private static final int PANE_RING = 0xFFFFD400;
    private static final float DISABLED_ALPHA = 0.35f;
    private static final int HEADER_TOP_DP = 8;
    // The header's top padding before; the camera pane's bottom stays where this left it.
    private static final int OLD_HEADER_TOP_DP = 28;
    private static final long TRAY_NOTE_MS = 2000;
    private static final long ICON_TURN_MS = 200;
    private final Runnable refreshTask = this::refresh;
    private final Runnable saveDraftsTask = this::saveDrafts;
    private DraftStore drafts;
    private FrameLayout cameraPane;
    private ImageView cameraView;
    private ArScreen arScreen;
    private DrawingLayer cameraDrawing;
    private GlyphView intervalIcon;
    private View lensButton;
    private View visionButton;
    private View translationButton;
    private View npcButton;
    private View npc3dButton;
    private PaneButtonColumn paneButtons;
    private android.view.OrientationEventListener phoneTurn;
    private boolean pageResumed;
    private int phoneQuarter;
    private int iconsTurned;
    private View fullscreenButton;
    private View buildBarFill;
    private TextView buildLine;
    private View eraserButton;
    private GlyphView fullscreenIcon;
    private final PaneFullscreen fullscreen = new PaneFullscreen();
    private TextView npcFix;
    // Undo, redo and reset for the figure being adjusted, in a row at the pane's bottom centre while a figure is placed.
    private LinearLayout npcEdits;
    private View npcUndo;
    private View npcRedo;
    private View npcReset;
    // The selected animated figure's controls over the pane (Camera and Pose modes, Save, prompt bar) and its target.
    private NpcControls arControls;
    private ArNpcHost arHost;
    // A press on the yellow turn handle (DrawingLayer.turnHandleAt): that figure, the press's x and its turn then.
    private long handleTurnId;
    private float handleTurnFromX;
    private double handleTurnStartYaw;
    private boolean handleTurning;
    private boolean handleMirrors;
    private float handleFromY;
    private TextView zoomLabel;
    private final PaneZoom paneZoom = new PaneZoom();
    private final FigurePinch figurePinch = new FigurePinch();
    private final FigureTwist figureTwist = new FigureTwist();
    private final FigureDrag figureDrag = new FigureDrag();
    private final FigureYaw figureYaw = new FigureYaw();
    private final android.graphics.Matrix pictureMatrix = new android.graphics.Matrix();
    private android.widget.ScrollView npcTray;
    private LinearLayout npcThumbs;
    private TextView npcText;
    private List<android.graphics.Bitmap> shownThumbs = new ArrayList<>();
    private List<Long> shownIds = new ArrayList<>();
    private List<Integer> shownViewCounts = new ArrayList<>();
    private int shownCurrent = -1;
    private List<Boolean> shownHidden = new ArrayList<>();
    private String trayNote = "";
    private final Runnable endTrayNote = () -> {
        trayNote = "";
        showNpcTray();
    };
    private TextView arBadge;
    private ArBadge shownBadge;
    private final Runnable npcChanged = this::showNpcTray;
    static final String VIEWS_BADGE = "3D\u00b7";
    private GlyphView translationIcon;
    private PreviewFrame shownFrame;
    private final Consumer<PreviewFrame> cameraSink = this::showCameraFrame;
    private boolean canSend;
    private SessionDirectory.Session shownSession;
    private String viewedId;
    private String startingDetachedId;
    private LinearLayout readOnlyBar;
    private TextView readOnlyText;
    private TextView readOnlyBack;
    private View inputRowView;
    private TypedHistory history;
    private BubbleActions bubbleActions;
    private LinearLayout replyStrip;
    private TextView replySnippet;
    private TextView replyTitle;
    private ReplyQuote reply;
    private final Set<Long> openThreads = new HashSet<>();
    private final Map<Long, EditText> threadInputs = new HashMap<>();
    // The thread whose request the AI is working on (MAIN_CHAT: none), and the place in it for the typing dots.
    private long dotsThread = SessionDirectory.MAIN_CHAT;
    private LinearLayout threadDotsSlot;
    private boolean keepScrollOnce;
    private boolean jumpToBottomOnce;
    private long submittedAfterUserId = ScrollToBottomRule.NOT_SUBMITTED;
    private long submittedAtMs;
    private View scrollToBottomButton;
    private View unseenBadge;
    private boolean scrollButtonShown;
    private boolean scrollingToBottom;
    private int seenMessageCount;
    private boolean unseenMessages;
    private final ChatSelection selection = new ChatSelection();
    private final List<Runnable> selectionMarks = new ArrayList<>();
    private View selectAllButton;
    private View trashButton;
    private View closeSelectionButton;
    private int menuWidth;
    private boolean menuOpen;
    private boolean dragging;
    private float dragStartX;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (CameraFrames.ACTION_FRAME_TAKEN.equals(intent.getAction())) {
                if (CameraService.pageShown() && cameraPane.getVisibility() == View.VISIBLE) {
                    flashShutter();
                }
                return;
            }
            refresh();
        }
    };

    // The same white flash as the floating camera pane, so a picture taken is seen in either place.
    private void flashShutter() {
        android.graphics.drawable.ColorDrawable white = new android.graphics.drawable.ColorDrawable(Color.WHITE);
        cameraView.setForeground(white);
        android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(CameraPreview.FLASH_PEAK_ALPHA, 0);
        fade.setDuration(CameraPreview.FLASH_MS);
        fade.addUpdateListener(animation -> white.setAlpha((int) animation.getAnimatedValue()));
        fade.start();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.info("conversation page opened");
        bubbleActions = new BubbleActions(this, MENU_BACKGROUND);
        drafts = new DraftStore(new PreferenceDrafts(getSharedPreferences(DRAFTS, MODE_PRIVATE)));
        menuWidth = Math.min(dp(MENU_MAX_DP), (int) (getResources().getDisplayMetrics().widthPixels * 0.8f));
        NpcStage.shared.start(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(BACKGROUND);
        root.addView(page());
        scrim = new View(this);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(view -> slideMenu(false));
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(menu(), new FrameLayout.LayoutParams(menuWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        menu.setTranslationX(-menuWidth);
        setContentView(root);
        KeyboardWatch.attach(root, this::keyboardShown);
        viewRequested(getIntent());
    }

    // An alert's tap (pcphone notify): show that conversation without selecting it, so the voice stays where it is.
    static Intent viewing(Context context, String sessionId) {
        return new Intent(context, ConversationActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_VIEW_SESSION, sessionId);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (viewRequested(intent) && pageResumed) {
            refresh();
        }
    }

    private boolean viewRequested(Intent intent) {
        String id = intent == null ? null : intent.getStringExtra(EXTRA_VIEW_SESSION);
        if (id == null) {
            return false;
        }
        intent.removeExtra(EXTRA_VIEW_SESSION);
        viewedId = id;
        jumpToBottomOnce = true;
        if (menuOpen) {
            slideMenu(false);
        }
        for (SessionDirectory.Session session : VoiceService.sessionsNow) {
            if (session.id.equals(id) && !session.green) {
                startForegroundService(new Intent(this, VoiceService.class)
                    .setAction(VoiceService.ACTION_PICK_OFFLINE)
                    .putExtra(VoiceService.EXTRA_SESSION_ID, id));
            }
        }
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(VoiceService.ACTION_SESSIONS_CHANGED);
        filter.addAction(VoiceService.ACTION_MODE_CHANGED);
        filter.addAction(CameraFrames.ACTION_FRAME_TAKEN);
        registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED);
        NpcStage.shared.listen(npcChanged);
        pageResumed = true;
        refresh();
        followPhoneTurn();
    }

    @Override
    protected void onPause() {
        saveDrafts();
        CameraService.previewSinks.remove(cameraSink);
        DrawingBoard.shared.detach(DrawTarget.CAMERA_CHAT, cameraDrawing);
        unregisterReceiver(changes);
        NpcStage.shared.unlisten(npcChanged);
        pageResumed = false;
        followPhoneTurn();
        super.onPause();
    }

    // Rotation is handled here (configChanges in the manifest), so the page, the camera pane and the figure stay.
    @Override
    public void onConfigurationChanged(android.content.res.Configuration changed) {
        super.onConfigurationChanged(changed);
        menuWidth = Math.min(dp(MENU_MAX_DP), (int) (getResources().getDisplayMetrics().widthPixels * 0.8f));
        menu.getLayoutParams().width = menuWidth;
        menu.requestLayout();
        if (!menuOpen) {
            menu.setTranslationX(-menuWidth);
        }
        if (fullscreen.on()) {
            ImmersiveWindow.apply(getWindow(), true);
        }
        AppLog.info("conversation page turned " + (changed.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? "landscape" : "portrait"));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && fullscreen.on()) {
            ImmersiveWindow.apply(getWindow(), true);
        }
    }

    @Override
    protected void onDestroy() {
        AppLog.info("conversation page closed");
        if (arHost != null) {
            dropArControls();
            NpcAnimCommand.arTarget(null);
        }
        fullscreen.leave(PaneFullscreen.Leave.PAGE_CLOSED);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (fullscreen.backTaken()) {
            showFullscreen(PaneFullscreen.Leave.BACK);
            return;
        }
        if (menuOpen) {
            slideMenu(false);
            return;
        }
        if (selection.on()) {
            leaveSelection();
            return;
        }
        saveDrafts();
        moveTaskToBack(true);
    }

    private void saveDraftsSoon() {
        root.removeCallbacks(saveDraftsTask);
        root.postDelayed(saveDraftsTask, DRAFT_SAVE_DELAY_MS);
    }

    private void saveDrafts() {
        root.removeCallbacks(saveDraftsTask);
        if (shownSession == null) {
            return;
        }
        drafts.save(shownSession.id, input.getText().toString());
        for (Map.Entry<Long, EditText> thread : threadInputs.entrySet()) {
            drafts.saveThread(shownSession.id, thread.getKey(), thread.getValue().getText().toString());
        }
    }

    private TextWatcher draftWatcher() {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                saveDraftsSoon();
            }
        };
    }

    // The menu follows the finger from the left edge, like Termux's drawer; anywhere else touches go to the page.
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        bubbleActions.touched(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = !menuOpen && !fullscreen.on() && event.getX() < dp(EDGE_DP);
                dragStartX = event.getX();
                if (dragging) {
                    scrim.setVisibility(View.VISIBLE);
                    return true;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    float shown = Math.max(0f, Math.min(menuWidth, event.getX() - dragStartX));
                    menu.setTranslationX(shown - menuWidth);
                    scrim.setAlpha(0.5f * shown / menuWidth);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    slideMenu(event.getX() - dragStartX > menuWidth / 3f);
                    return true;
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    private void keyboardShown(boolean shown) {
        if (shown) {
            leaveFullscreen(PaneFullscreen.Leave.KEYBOARD);
            keepLatestInView();
        }
        page.fold(shown, () -> {
            if (page.folded()) {
                keepLatestInView();
            }
        });
    }

    private void keepLatestInView() {
        if (!input.hasFocus()) {
            return;
        }
        messagesScroll.post(() -> messagesScroll.scrollTo(0, Math.max(0, messages.getHeight() - messagesScroll.getHeight())));
    }

    private View page() {
        page = new FoldingPage(this);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(HEADER_TOP_DP), dp(16), dp(12));
        page.headerFreed(dp(OLD_HEADER_TOP_DP - HEADER_TOP_DP));
        TextView menuButton = text("\u2630", 24, TEXT);
        menuButton.setPadding(dp(12), dp(8), dp(16), dp(8));
        menuButton.setContentDescription("Menu");
        menuButton.setOnClickListener(view -> slideMenu(!menuOpen));
        bar.addView(menuButton);
        titleDot = dot(GREY);
        bar.addView(titleDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(10), 0, 0, 0);
        title = text("", 18, TEXT);
        names.addView(title);
        presence = text("", 12, HINT);
        names.addView(presence);
        heading.addView(names);
        titleIcons = new LinearLayout(this);
        titleIcons.setPadding(dp(6), 0, 0, 0);
        heading.addView(titleIcons);
        bar.addView(heading, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        trashButton = headerButton(GlyphView.Glyph.TRASH, "Delete the selected messages", BUTTON_RED, view -> confirmDeleteSelected());
        bar.addView(trashButton);
        selectAllButton = headerButton(GlyphView.Glyph.SELECT_ALL, "Select all messages", 0, view -> selectAllTapped());
        bar.addView(selectAllButton);
        closeSelectionButton = headerButton(GlyphView.Glyph.CLOSE, "Leave selection, delete nothing", 0, view -> leaveSelection());
        bar.addView(closeSelectionButton);
        trashButton.setVisibility(View.GONE);
        closeSelectionButton.setVisibility(View.GONE);
        page.addView(bar);
        page.addFoldingPane(cameraPane(), this::placePaneButtons);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(12), dp(8), dp(12), dp(16));
        messagesScroll = new ScrollView(this);
        messagesScroll.addView(messages);
        FrameLayout messageArea = new FrameLayout(this);
        messageArea.addView(messagesScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        corner.setMargins(0, 0, 0, dp(8));
        messageArea.addView(scrollToBottomButton(), corner);
        page.addView(messageArea, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        messagesScroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateScrollButton());
        messagesScroll.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updateScrollButton());
        messages.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updateScrollButton());
        messagesScroll.setOnTouchListener((view, motion) -> {
            scrollingToBottom = false;
            return false;
        });
        page.addView(replyStrip());
        page.addView(readOnlyBar());
        inputRowView = inputRow();
        page.addView(inputRowView);
        return page;
    }

    // A 48 dp touch target with a 24 dp glyph; a coloured disc behind it when disc is not 0.
    private View headerButton(GlyphView.Glyph glyph, String description, int disc, View.OnClickListener action) {
        FrameLayout button = new FrameLayout(this);
        button.setContentDescription(description);
        if (disc != 0) {
            View circle = new View(this);
            GradientDrawable round = new GradientDrawable();
            round.setShape(GradientDrawable.OVAL);
            round.setColor(disc);
            circle.setBackground(round);
            button.addView(circle, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        }
        GlyphView icon = new GlyphView(this);
        icon.setGlyph(glyph);
        icon.setColour(TEXT);
        if (disc != 0) {
            icon.setBackdrop(disc);
        }
        button.addView(icon, new FrameLayout.LayoutParams(dp(disc != 0 ? 22 : 24), dp(disc != 0 ? 22 : 24), Gravity.CENTER));
        button.setOnClickListener(action);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP)));
        return button;
    }

    // Select all enters selection mode with every message selected; in the mode it selects all again, or, when all are
    // selected already, deselects them all.
    private void selectAllTapped() {
        if (shownSession == null) {
            return;
        }
        bubbleActions.forget();
        if (selection.on()) {
            if (selection.allOf(shownSession.messages)) {
                selection.clear();
            } else {
                selection.selectAll(shownSession.messages);
            }
            showSelectionMarks();
            return;
        }
        selection.selectAll(shownSession.messages);
        AppLog.info("chat selection mode on, " + selection.count() + " selected");
        keepScrollOnce = true;
        showConversation(shownSession);
    }

    private void toggleSelected(SessionDirectory.Message message) {
        if (shownSession == null) {
            return;
        }
        selection.toggle(message, shownSession.messages);
        showSelectionMarks();
    }

    private void leaveSelection() {
        if (!selection.on()) {
            return;
        }
        selection.leave();
        keepScrollOnce = true;
        showConversation(shownSession);
    }

    private void showSelectionMarks() {
        for (Runnable mark : selectionMarks) {
            mark.run();
        }
        showSelectionHeader();
    }

    private void showSelectionHeader() {
        boolean selectable = shownSession != null && hasSelectable(shownSession.messages);
        selectAllButton.setVisibility(shownSession != null ? View.VISIBLE : View.GONE);
        selectAllButton.setEnabled(selectable || selection.on());
        selectAllButton.setAlpha(selectable || selection.on() ? 1f : DISABLED_ALPHA);
        selectAllButton.setContentDescription(selection.on() && shownSession != null && selection.allOf(shownSession.messages)
            ? "Deselect all messages" : "Select all messages");
        trashButton.setVisibility(selection.on() && selection.count() > 0 ? View.VISIBLE : View.GONE);
        closeSelectionButton.setVisibility(selection.on() ? View.VISIBLE : View.GONE);
        if (selection.on()) {
            title.setText(ChatSelection.countLabel(selection.count()));
            presence.setText("Tap a message to keep it");
            presence.setTextColor(HINT);
        }
    }

    private static boolean hasSelectable(List<SessionDirectory.Message> messages) {
        for (SessionDirectory.Message message : messages) {
            if (!message.deleted()) {
                return true;
            }
        }
        return false;
    }

    private void confirmDeleteSelected() {
        int count = selection.count();
        if (shownSession == null || count == 0) {
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle(ChatSelection.question(count))
            .setMessage("Each one shows as \"message deleted by user\". This cannot be undone.")
            .setPositiveButton("Delete", (dialog, button) -> {
                long[] ids = selection.ids();
                leaveSelection();
                deleteMessages(ids);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private View scrollToBottomButton() {
        FrameLayout button = new FrameLayout(this);
        button.setContentDescription("Scroll to the latest message");
        View circle = new View(this);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(MENU_BACKGROUND);
        round.setStroke(dp(1), THREAD_LINE);
        circle.setBackground(round);
        circle.setElevation(dp(4));
        button.addView(circle, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
        GlyphView arrow = new GlyphView(this);
        arrow.setGlyph(GlyphView.Glyph.CHEVRON_DOWN);
        arrow.setColour(TEXT);
        arrow.setElevation(dp(4));
        button.addView(arrow, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        unseenBadge = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(BUTTON_RED);
        dot.setStroke(dp(2), BACKGROUND);
        unseenBadge.setBackground(dot);
        unseenBadge.setElevation(dp(5));
        unseenBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeCorner = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP | Gravity.END);
        badgeCorner.setMargins(0, dp(4), dp(4), 0);
        button.addView(unseenBadge, badgeCorner);
        button.setOnClickListener(view -> scrollToLatest());
        button.setVisibility(View.GONE);
        button.setAlpha(0f);
        scrollToBottomButton = button;
        return button;
    }

    private boolean awayFromBottom() {
        return ScrollToBottomRule.awayFromBottom(messagesScroll.getScrollY(), messagesScroll.getHeight(), messages.getHeight(),
            dp(ScrollToBottomRule.AT_BOTTOM_TOLERANCE_DP));
    }

    private void scrollToLatest() {
        scrollingToBottom = true;
        showScrollButton(false);
        messagesScroll.smoothScrollTo(0, Math.max(0, messages.getHeight() - messagesScroll.getHeight()));
    }

    private void updateScrollButton() {
        boolean away = awayFromBottom();
        if (!away) {
            scrollingToBottom = false;
            markAllSeen();
        }
        unseenBadge.setVisibility(unseenMessages ? View.VISIBLE : View.GONE);
        showScrollButton(away && !scrollingToBottom);
    }

    private void markAllSeen() {
        seenMessageCount = shownSession == null ? 0 : shownSession.messages.size();
        unseenMessages = false;
    }

    private void showScrollButton(boolean show) {
        if (show == scrollButtonShown) {
            return;
        }
        scrollButtonShown = show;
        scrollToBottomButton.animate().cancel();
        if (show) {
            scrollToBottomButton.setVisibility(View.VISIBLE);
            scrollToBottomButton.animate().alpha(1f).setDuration(150).setListener(null);
        } else {
            scrollToBottomButton.animate().alpha(0f).setDuration(150).withEndAction(() -> {
                if (!scrollButtonShown) {
                    scrollToBottomButton.setVisibility(View.GONE);
                }
            });
        }
    }

    private View replyStrip() {
        replyStrip = new LinearLayout(this);
        replyStrip.setOrientation(LinearLayout.HORIZONTAL);
        replyStrip.setGravity(Gravity.CENTER_VERTICAL);
        replyStrip.setVisibility(View.GONE);
        replyStrip.setPadding(dp(12), dp(8), dp(8), 0);
        LinearLayout quote = QuoteView.create(this, "", "", true, MENU_BACKGROUND);
        LinearLayout words = (LinearLayout) quote.getChildAt(1);
        replyTitle = (TextView) words.getChildAt(0);
        replySnippet = (TextView) words.getChildAt(1);
        TextView cancel = text("\u2715", 16, HINT);
        cancel.setGravity(Gravity.CENTER);
        cancel.setContentDescription("Cancel the reply");
        cancel.setOnClickListener(view -> showReply(null));
        quote.addView(cancel, new LinearLayout.LayoutParams(dp(48), dp(48)));
        replyStrip.addView(quote, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return replyStrip;
    }

    private void showReply(ReplyQuote quote) {
        reply = quote;
        replyStrip.setVisibility(quote == null ? View.GONE : View.VISIBLE);
        if (quote == null) {
            return;
        }
        replyTitle.setText(quote.stripTitle());
        replySnippet.setText(ReplyQuote.shorten(quote.quoted, ReplyQuote.STRIP_MAX));
        if (input.isEnabled()) {
            input.requestFocus();
            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void replyTo(SessionDirectory.Message message, String quoted) {
        String time = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(message.atMs));
        ReplyQuote quote = ReplyQuote.of(SessionDirectory.FROM_CLAUDE.equals(message.from), time, quoted);
        showReply(quote);
        if (quote.shortened) {
            Toast.makeText(this, quote.shortenedNotice(), Toast.LENGTH_SHORT).show();
        }
    }

    // Shown above the input row while an offline conversation is open (O1_OFFLINE_SECTION); what is sent there queues.
    private View readOnlyBar() {
        readOnlyBar = new LinearLayout(this);
        readOnlyBar.setOrientation(LinearLayout.HORIZONTAL);
        readOnlyBar.setGravity(Gravity.CENTER_VERTICAL);
        readOnlyBar.setPadding(dp(16), dp(10), dp(12), dp(12));
        readOnlyBar.setBackgroundColor(MENU_BACKGROUND);
        readOnlyText = text("", 13, HINT);
        readOnlyBar.addView(readOnlyText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        readOnlyBack = text("", 14, TEXT);
        readOnlyBack.setPadding(dp(14), dp(10), dp(14), dp(10));
        readOnlyBack.setMinHeight(dp(48));
        readOnlyBack.setGravity(Gravity.CENTER);
        GradientDrawable outline = new GradientDrawable();
        outline.setCornerRadius(dp(20));
        outline.setStroke(dp(1), Color.parseColor("#5A5A80"));
        readOnlyBack.setBackground(outline);
        readOnlyBack.setOnClickListener(view -> {
            viewedId = null;
            refresh();
        });
        LinearLayout.LayoutParams back = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        back.setMargins(dp(10), 0, 0, 0);
        readOnlyBar.addView(readOnlyBack, back);
        readOnlyBar.setVisibility(View.GONE);
        return readOnlyBar;
    }

    private View inputRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(8), dp(8), dp(12));
        input = new EditText(this);
        input.setTextColor(TEXT);
        input.setHintTextColor(HINT);
        input.setTextSize(16);
        input.setMaxLines(5);
        input.setInputType(EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES | EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable field = new GradientDrawable();
        field.setColor(CLAUDE_BUBBLE);
        field.setCornerRadius(dp(22));
        input.setBackground(field);
        input.setOnKeyListener((view, keyCode, event) -> event.getAction() == KeyEvent.ACTION_DOWN && browseHistory(keyCode));
        input.addTextChangedListener(draftWatcher());
        input.setOnFocusChangeListener((view, focused) -> {
            if (focused) {
                mainInputActive = true;
            }
        });
        row.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout sendPill = new LinearLayout(this);
        sendPill.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(BUTTON_RED);
        pill.setCornerRadius(dp(24));
        sendPill.setBackground(pill);
        sendButton = text("\u27A4", 22, TEXT);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setContentDescription("Send");
        sendButton.setOnClickListener(view -> sendTyped());
        sendPill.addView(sendButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        View divider = new View(this);
        divider.setBackgroundColor(0x66FFFFFF);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT);
        line.setMargins(0, dp(10), 0, dp(10));
        sendPill.addView(divider, line);
        TextView more = text("\u25BE", 16, TEXT);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("Microphone and camera");
        more.setOnClickListener(this::showCallList);
        sendPill.addView(more, new LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams round = new LinearLayout.LayoutParams(dp(76), dp(48));
        round.setMargins(dp(8), 0, 0, 0);
        row.addView(sendPill, round);
        return row;
    }

    // The header shows only the connection; whether the AI is busy is shown as typing dots in the chat.
    private void showPresence(SessionDirectory.Session session) {
        presence.setText(session == null ? "" : session.green ? "Connected"
            : SessionDirectory.detached(session.id) ? "No Claude" : "Offline");
        presence.setTextColor(HINT);
    }

    private void showCallList(View anchor) {
        PopupMenu list = new PopupMenu(this, anchor);
        list.getMenu().add(VoiceService.mutedNow ? "Microphone on" : "Microphone off");
        list.getMenu().add(VoiceService.soundOnNow ? "Sound off" : "Sound on");
        list.getMenu().add(CameraService.pageShown() ? "Camera off" : "Camera on");
        list.setOnMenuItemClickListener(item -> {
            String label = item.getTitle().toString();
            if (label.equals("Microphone on")) {
                send("microphone on");
            } else if (label.equals("Microphone off")) {
                send("microphone off");
            } else if (label.equals("Sound on")) {
                send("sound on");
            } else if (label.equals("Sound off")) {
                send("sound off");
            } else if (label.endsWith("Camera on")) {
                turnCameraOn();
            } else if (label.endsWith("Camera off")) {
                CameraService.showIn(this, true, false);
            }
            return true;
        });
        list.show();
    }

    // The app owns the microphone and camera state; these icons only show it: a green microphone while it listens
    // for this conversation, a green camera while the camera is on.
    private void addStateIcons(LinearLayout holder, boolean green) {
        holder.removeAllViews();
        if (green && !VoiceService.mutedNow) {
            holder.addView(stateIcon(GlyphView.Glyph.MICROPHONE, "Microphone on"));
        }
        if (CameraService.pageShown()) {
            holder.addView(stateIcon(GlyphView.Glyph.SNAPSHOT, "Camera on"));
        }
    }

    private View stateIcon(GlyphView.Glyph glyph, String description) {
        GlyphView icon = new GlyphView(this);
        icon.setGlyph(glyph);
        icon.setColour(GREEN);
        icon.setContentDescription(description);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        return icon;
    }

    private void turnCameraOn() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            CameraService.pageView = true;
            startActivity(new Intent(this, CameraModeActivity.class));
            return;
        }
        try {
            CameraService.showIn(this, true, true);
        } catch (RuntimeException refused) {
            AppLog.info("conversation page: camera refused " + refused.getClass().getSimpleName());
        }
    }

    private View cameraPane() {
        cameraPane = new FrameLayout(this);
        cameraPane.setBackgroundColor(Color.BLACK);
        cameraPane.setVisibility(View.GONE);
        arScreen = new ArScreen(this, true);
        cameraPane.addView(arScreen.view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cameraView = new ImageView(this);
        cameraView.setScaleType(ImageView.ScaleType.MATRIX);
        cameraView.setOnTouchListener((view, motion) -> {
            touchOnPicture(motion);
            return true;
        });
        cameraView.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> showZoomed());
        cameraPane.addView(cameraView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cameraDrawing = new DrawingLayer(this, (width, height) -> shownFit(width, height));
        cameraPane.addView(cameraDrawing, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        PaneButtonColumn buttons = new PaneButtonColumn(this, dp(PANE_BUTTON_DP), dp(PANE_BUTTON_SMALLEST_DP), dp(PANE_BUTTON_GAP_DP), dp(PANE_BUTTON_MIN_GAP_DP));
        paneButtons = buttons;
        lensButton = CameraSwitchButton.create(this, 44, true);
        buttons.addButton(lensButton);
        GlyphView snapshotIcon = new GlyphView(this);
        snapshotIcon.setGlyph(GlyphView.Glyph.SNAPSHOT);
        View snapshot = roundButton(snapshotIcon, "Take a picture");
        snapshot.setOnClickListener(view -> {
            if (CameraService.modeOn()) {
                startService(new Intent(this, VoiceService.class).setAction(VoiceService.ACTION_SNAPSHOT));
            }
        });
        buttons.addButton(snapshot);
        intervalIcon = new GlyphView(this);
        View interval = roundButton(intervalIcon, "Picture every few seconds");
        interval.setOnClickListener(view -> {
            CameraFrames frames = CameraFrames.current;
            if (frames != null) {
                frames.toggleInterval();
            }
        });
        buttons.addButton(interval);
        GlyphView visionIcon = new GlyphView(this);
        visionIcon.setGlyph(GlyphView.Glyph.SCAN);
        visionButton = roundButton(visionIcon, "Vision transcription");
        visionButton.setOnClickListener(view -> toggleFromPane(VoiceService.ACTION_TOGGLE_VISION));
        buttons.addButton(visionButton);
        translationIcon = new GlyphView(this);
        translationButton = roundButton(translationIcon, "Translation");
        translationButton.setOnClickListener(view -> toggleFromPane(VoiceService.ACTION_TOGGLE_TRANSLATION));
        buttons.addButton(translationButton);
        GlyphView npcIcon = new GlyphView(this);
        npcIcon.setGlyph(GlyphView.Glyph.PERSON_ADD);
        npcButton = roundButton(npcIcon, "Add a figure from a picture");
        npcButton.setOnClickListener(view -> pickNpcPicture());
        buttons.addButton(npcButton);
        GlyphView npc3dIcon = new GlyphView(this);
        npc3dIcon.setGlyph(GlyphView.Glyph.ADD_3D);
        npc3dButton = roundButton(npc3dIcon, "Build a 3D figure from several pictures; long press: from a 3D file (OBJ, PLY)");
        npc3dButton.setOnClickListener(view -> pickNpcViews());
        npc3dButton.setOnLongClickListener(view -> {
            pickNpcMeshFile();
            return true;
        });
        buttons.addButton(npc3dButton);
        fullscreenIcon = new GlyphView(this);
        fullscreenIcon.setGlyph(GlyphView.Glyph.FULLSCREEN);
        fullscreenButton = roundButton(fullscreenIcon, "Camera full screen");
        fullscreenButton.setOnClickListener(view -> toggleFullscreen());
        buttons.addButton(fullscreenButton);
        buttons.addButton(eraserButton());
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        right.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        right.setMarginEnd(dp(12));
        cameraPane.addView(buttons, right);
        cameraPane.addView(npcTray(), npcTrayPlace());
        cameraPane.addView(npcTrayText(), npcTextPlace(false, false));
        cameraPane.addView(npcFixButton(), npcFixPlace());
        cameraPane.addView(npcEditRow(), npcEditPlace());
        cameraPane.addView(zoomLabel(), zoomLabelPlace());
        cameraPane.addView(arBadge(), arBadgePlace());
        return cameraPane;
    }

    // Placement T1: the last button of the one column, only while a figure exists, tinted red as a destructive action.
    private View eraserButton() {
        GlyphView icon = new GlyphView(this);
        icon.setGlyph(GlyphView.Glyph.ERASER);
        eraserButton = roundButton(icon, "Remove all figures");
        GradientDrawable tint = new GradientDrawable();
        tint.setShape(GradientDrawable.OVAL);
        tint.setColor(ERASER_TINT);
        tint.setStroke(dp(1), ERASER_RING);
        eraserButton.setBackground(tint);
        eraserButton.setOnClickListener(view -> removeFigure());
        eraserButton.setVisibility(View.GONE);
        return eraserButton;
    }

    // All figures go, and the tray chip says so for TRAY_NOTE_MS.
    private void removeFigure() {
        if (NpcStage.shared.removeAll()) {
            flashTrayNote(NpcStage.REMOVED_TEXT);
        }
    }

    // A tap on a thumbnail: that placed figure becomes the adjustable one again; a hidden one must be shown first.
    private void adjustFigure(long id) {
        NpcStage stage = NpcStage.shared;
        if (stage.select(id)) {
            return;
        }
        if (stage.hasPending() || stage.state() == NpcStage.State.CUTTING) {
            flashTrayNote(NpcStage.WAITING_FIRST_TEXT);
        } else if (stage.hidden(id)) {
            flashTrayNote(NpcStage.HIDDEN_TEXT);
        }
    }

    // A thumbnail's X: a placed figure goes alone; the one cut out or waiting is discarded.
    private void removeOneFigure(long id) {
        NpcStage stage = NpcStage.shared;
        if (!stage.remove(id)) {
            stage.discardCurrent();
        }
    }

    // A short note in the tray's message chip for TRAY_NOTE_MS.
    private void flashTrayNote(String note) {
        trayNote = note;
        npcTray.removeCallbacks(endTrayNote);
        npcTray.postDelayed(endTrayNote, TRAY_NOTE_MS);
        showNpcTray();
    }

    // While a placed figure follows drags: a red "Fix here" pill; once fixed nothing shows.
    private View npcFixButton() {
        npcFix = text(FIX_TEXT, 15, Color.WHITE);
        npcFix.setGravity(Gravity.CENTER);
        npcFix.setMinHeight(dp(TOUCH_TARGET_DP));
        npcFix.setMinWidth(dp(TOUCH_TARGET_DP));
        npcFix.setPadding(dp(20), 0, dp(20), 0);
        npcFix.setVisibility(View.GONE);
        npcFix.setContentDescription("Fix the figure here");
        GradientDrawable look = new GradientDrawable();
        look.setColor(BUTTON_RED);
        look.setCornerRadius(dp(TOUCH_TARGET_DP / 2));
        npcFix.setBackground(look);
        npcFix.setOnClickListener(view -> NpcStage.shared.fix());
        return npcFix;
    }

    // "Fix here" at the pane's top centre, under the zoom and turn label (zoomLabelPlace), kept clear of the button column on the
    // right and, by the same margin, of the figure list on the left, so it stays centred.
    private FrameLayout.LayoutParams npcFixPlace() {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        place.topMargin = dp(FIX_TOP_DP);
        place.setMarginStart(dp(12 + PANE_BUTTON_DP + 12));
        place.setMarginEnd(dp(12 + PANE_BUTTON_DP + 12));
        return place;
    }

    private void showNpcFix() {
        npcFix.setVisibility(NpcStage.shared.placing() ? View.VISIBLE : View.GONE);
    }

    // Undo and redo arrows and reset (mockup U3's arrows, back at the pane's bottom centre): they act on the figure being
    // adjusted, the one with the yellow border, outline and placing dot (NpcStage.undo, redo, reset), and are greyed out
    // when it has nothing to undo, to redo or to reset, or no figure is being adjusted.
    private View npcEditRow() {
        npcEdits = new LinearLayout(this);
        npcEdits.setOrientation(LinearLayout.HORIZONTAL);
        npcEdits.setGravity(Gravity.CENTER_VERTICAL);
        npcEdits.setVisibility(View.GONE);
        npcUndo = npcEditButton(GlyphView.Glyph.UNDO, "Undo the last change of the figure being adjusted", false);
        npcUndo.setOnClickListener(view -> {
            if (posingAr()) {
                arControls.edit("undo");
            } else {
                editFigure(NpcStage.shared.undo(), NpcStage.UNDONE_TEXT);
            }
        });
        npcRedo = npcEditButton(GlyphView.Glyph.REDO, "Redo the change undone last", true);
        npcRedo.setOnClickListener(view -> {
            if (posingAr()) {
                arControls.edit("redo");
            } else {
                editFigure(NpcStage.shared.redo(), NpcStage.REDONE_TEXT);
            }
        });
        npcReset = npcEditButton(GlyphView.Glyph.RESET, "Reset the figure being adjusted to how it was placed", true);
        npcReset.setOnClickListener(view -> {
            if (posingAr()) {
                arControls.reset();
            } else {
                editFigure(NpcStage.shared.reset(), NpcStage.RESET_TEXT);
            }
        });
        return npcEdits;
    }

    private View npcEditButton(GlyphView.Glyph glyph, String description, boolean gap) {
        GlyphView icon = new GlyphView(this);
        icon.setGlyph(glyph);
        View button = roundButton(icon, description);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP));
        if (gap) {
            place.setMarginStart(dp(NPC_EDIT_GAP_DP));
        }
        npcEdits.addView(button, place);
        return button;
    }

    // At the bottom centre, kept clear of the button column on the right and, by the same margin, of the figure list on
    // the left (as Fix here at the top); the tray's message chip moves up above it while it shows.
    private FrameLayout.LayoutParams npcEditPlace() {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        place.bottomMargin = dp(NPC_EDIT_BOTTOM_DP);
        place.setMarginStart(dp(12 + PANE_BUTTON_DP + 12));
        place.setMarginEnd(dp(12 + PANE_BUTTON_DP + 12));
        return place;
    }

    // The row shows while a figure is placed; each button is greyed out when it would do nothing. In Pose mode of the
    // animated figure's controls the row acts on its pose (the animator answers when there is nothing to undo or redo).
    private void showNpcEdits() {
        NpcStage stage = NpcStage.shared;
        npcEdits.setVisibility(stage.placedCount() > 0 ? View.VISIBLE : View.GONE);
        showEditButton(npcUndo, stage.canUndoNow());
        showEditButton(npcRedo, stage.canRedoNow());
        showEditButton(npcReset, stage.canResetNow());
        boolean pose = posingAr();
        if (pose) {
            showEditButton(npcUndo, true);
            showEditButton(npcRedo, true);
            showEditButton(npcReset, true);
        }
        npcUndo.setContentDescription(pose ? "Undo the last change of the pose" : "Undo the last change of the figure being adjusted");
        npcRedo.setContentDescription(pose ? "Redo the pose change undone last" : "Redo the change undone last");
        npcReset.setContentDescription(pose ? "Reset the pose to the rest pose, locks removed (also a double tap)" : "Reset the figure being adjusted to how it was placed");
    }

    // The animated figure's controls are in Pose mode: the edit row acts on its pose.
    private boolean posingAr() {
        return arControls != null && arControls.posing();
    }

    // The placed animated figure the controls act on (NpcStage.animatedNow) gets them over the pane, under the pane's
    // own buttons, list and edit row (NpcControls with the AR look: Camera and Pose, Save, the prompt bar), and becomes
    // the npc commands' AR target; with none they go. Camera mode leaves every touch to the pane (placing, moving,
    // pinching, turning); Pose mode takes the touches on the picture for the body.
    private void followArNpc() {
        NpcStage stage = NpcStage.shared;
        long id = stage.animatedNow();
        NpcActor actor = id == 0 ? null : stage.actorNow(id);
        if (arHost != null && arHost.id == id && arHost.actor() == actor) {
            return;
        }
        dropArControls();
        if (actor == null) {
            NpcAnimCommand.arTarget(null);
            showNpcEdits();
            return;
        }
        NpcControls[] made = new NpcControls[1];
        arHost = new ArNpcHost(id, actor, arScreen, () -> made[0] != null && made[0].posing(),
            () -> editFigure(NpcStage.shared.reset(), NpcStage.RESET_TEXT));
        arControls = new NpcControls(this, arHost, NpcControls.AR);
        made[0] = arControls;
        arControls.onModeChange(this::showNpcEdits);
        cameraPane.addView(arControls, cameraPane.indexOfChild(cameraDrawing) + 1,
            new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        arScreen.npcFrameListener = arControls::onFrame;
        NpcAnimCommand.arTarget(arHost);
        AppLog.info("npc ar controls on id=" + id);
        showNpcEdits();
    }

    private void dropArControls() {
        if (arControls != null) {
            arControls.close();
            cameraPane.removeView(arControls);
            arScreen.npcFrameListener = null;
            AppLog.info("npc ar controls off id=" + arHost.id);
        }
        arControls = null;
        arHost = null;
    }

    private void showEditButton(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : DISABLED_ALPHA);
    }

    // "Undone", "Redone" or "Back as it was placed" in the tray's message chip for TRAY_NOTE_MS.
    private void editFigure(boolean done, String note) {
        if (done) {
            cameraDrawing.invalidate();
            flashTrayNote(note);
        }
    }

    // A small transient label at the pane's top centre while pinching: the zoom, or the figure's height and lean.
    private View zoomLabel() {
        zoomLabel = text("", 12, Color.WHITE);
        GradientDrawable chip = new GradientDrawable();
        chip.setColor(0x99000000);
        chip.setCornerRadius(dp(10));
        zoomLabel.setBackground(chip);
        zoomLabel.setPadding(dp(8), dp(3), dp(8), dp(3));
        zoomLabel.setAlpha(0f);
        zoomLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return zoomLabel;
    }

    private FrameLayout.LayoutParams zoomLabelPlace() {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        place.topMargin = dp(8);
        return place;
    }

    private void flashZoomLabel(String text) {
        zoomLabel.setText(text);
        zoomLabel.animate().cancel();
        zoomLabel.setAlpha(1f);
        zoomLabel.animate().alpha(0f).setStartDelay(ZOOM_LABEL_MS).setDuration(300).start();
    }

    // Two fingers zoom, or while a figure is being placed pinch its height and twist its lean together; a touch that had
    // two fingers is never a tap, or a drag. While placing, one finger anywhere on the picture drags the placing dot and
    // the figure's feet with it; a drag is never a tap. With no figure being placed, two fingers zoom, and a twist with
    // the fingers' midpoint on or near a placed figure also turns that figure around its vertical axis (FigureYaw).
    // A long press does nothing.
    private void touchOnPicture(MotionEvent motion) {
        if (motion.getActionMasked() == MotionEvent.ACTION_DOWN) {
            handleTurnId = cameraDrawing.turnHandleAt(motion.getX(), motion.getY());
            handleMirrors = cameraDrawing.handleMirrors();
        }
        if (handleTurnId != 0) {
            turnByHandle(motion);
            return;
        }
        switch (motion.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                paneZoom.fingerDown();
                grabFigure(motion.getX(), motion.getY());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (figureDrag.secondFinger()) {
                    NpcStage.shared.dragEnd();
                }
                if (motion.getPointerCount() == 2) {
                    pinchStart(span(motion), fingerAngle(motion));
                    yawStart(motion);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (motion.getPointerCount() == 1 && !paneZoom.pinched()
                    && figureDrag.move(motion.getX(), motion.getY(), android.view.ViewConfiguration.get(this).getScaledTouchSlop())) {
                    dragFigureTo(motion.getX(), motion.getY());
                } else if (motion.getPointerCount() >= 2 && figurePinch.active()) {
                    figureShapeChanged(figurePinch.heightFor(span(motion)), figureTwist.leanFor(fingerAngle(motion)));
                } else if (motion.getPointerCount() >= 2) {
                    if (paneZoom.pinchMove(span(motion))) {
                        zoomChanged();
                    }
                    if (figureYaw.active()) {
                        figureTurned(figureYaw.yawFor(fingerAngle(motion)));
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (motion.getPointerCount() == 2) {
                    pinchEnd();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (figureDrag.end()) {
                    NpcStage.shared.dragEnd();
                    break;
                }
                if (paneZoom.pinched()) {
                    break;
                }
                if (motion.getEventTime() - motion.getDownTime() < LONG_PRESS_MS) {
                    tapOnPicture(motion.getX(), motion.getY());
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                if (figureDrag.end()) {
                    NpcStage.shared.dragEnd();
                }
                pinchEnd();
                break;
            default:
                break;
        }
    }

    // A press on the yellow handle beside the placing dot: the whole touch belongs to it, so the figure does not move,
    // no drag, pinch or tap on the picture happens and no other figure is picked. The turn handle (3D figure): a slide
    // past the touch slop (as a drag of the dot) turns the figure live (FigureYaw.yawForDrag: the screen's width is one
    // full turn, right is clockwise seen from above); the release logs the turn. The mirror handle (2D figure): a tap
    // (released within the touch slop) flips it left to right, or back.
    private void turnByHandle(MotionEvent motion) {
        NpcStage stage = NpcStage.shared;
        if (handleMirrors) {
            mirrorByHandle(motion);
            return;
        }
        switch (motion.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handleTurnFromX = motion.getX();
                handleTurnStartYaw = stage.turnDegrees(handleTurnId);
                handleTurning = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float slide = motion.getX() - handleTurnFromX;
                if (!stage.turnable(handleTurnId)) {
                    break;
                }
                if (!handleTurning && Math.abs(slide) < android.view.ViewConfiguration.get(this).getScaledTouchSlop()) {
                    break;
                }
                handleTurning = true;
                double yaw = FigureYaw.yawForDrag(handleTurnStartYaw, slide, getResources().getDisplayMetrics().widthPixels);
                stage.setTurn(handleTurnId, yaw);
                cameraDrawing.invalidate();
                flashZoomLabel(FigureYaw.label(yaw));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (handleTurning) {
                    stage.turnDone(handleTurnId, "handle");
                }
                handleTurning = false;
                handleTurnId = 0;
                break;
            default:
                break;
        }
    }

    private void mirrorByHandle(MotionEvent motion) {
        switch (motion.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handleTurnFromX = motion.getX();
                handleFromY = motion.getY();
                handleTurning = false;
                break;
            case MotionEvent.ACTION_MOVE:
                handleTurning |= Math.hypot(motion.getX() - handleTurnFromX, motion.getY() - handleFromY)
                    >= android.view.ViewConfiguration.get(this).getScaledTouchSlop() || motion.getPointerCount() > 1;
                break;
            case MotionEvent.ACTION_UP:
                if (!handleTurning && NpcStage.shared.toggleMirror(handleTurnId)) {
                    cameraDrawing.invalidate();
                }
                handleTurning = false;
                handleTurnId = 0;
                break;
            case MotionEvent.ACTION_CANCEL:
                handleTurning = false;
                handleTurnId = 0;
                break;
            default:
                break;
        }
    }

    private void grabFigure(float x, float y) {
        figureDrag.down(x, y, shownFrame != null && NpcStage.shared.placing());
    }

    // The finger point goes back through the zoom to the picture, as for a tap; the feet go right under it.
    private void dragFigureTo(float x, float y) {
        PreviewFrame frame = shownFrame;
        PictureFit fit = frame == null ? null : shownFit(cameraView.getWidth(), cameraView.getHeight());
        if (fit == null) {
            return;
        }
        double[] feet = FigureDrag.feetFor(fit.across(x), fit.down(y));
        NpcStage.shared.dragTo(feet[0], feet[1], frame.rotation);
    }

    private void pinchStart(float span, double fingerAngle) {
        if (NpcStage.shared.placing()) {
            paneZoom.pinchElsewhere();
            figurePinch.start(NpcStage.shared.movableHeightM(), span);
            figureTwist.start(NpcStage.shared.movableLeanDegrees(), fingerAngle);
        } else {
            paneZoom.pinchStart(span);
        }
    }

    private void pinchEnd() {
        paneZoom.pinchEnd();
        if (figurePinch.end()) {
            NpcStage.shared.movableHeightDone();
        }
        if (figureTwist.end()) {
            NpcStage.shared.movableLeanDone();
        }
        if (figureYaw.end()) {
            NpcStage.shared.turnDone(figureYaw.id(), "twist");
        }
    }

    // Two fingers down with no figure being placed: the placed figure at or near their midpoint (FigureYaw) may turn.
    private void yawStart(MotionEvent motion) {
        if (NpcStage.shared.placing() || figurePinch.active()) {
            return;
        }
        float midX = (motion.getX(0) + motion.getX(1)) / 2;
        float midY = (motion.getY(0) + motion.getY(1)) / 2;
        long id = NpcStage.shared.figureAt(shownFit(cameraView.getWidth(), cameraView.getHeight()), midX, midY, dp(YAW_MARGIN_DP));
        if (id != 0) {
            figureYaw.start(id, NpcStage.shared.turnDegrees(id), fingerAngle(motion));
        }
    }

    // A twist past the dead zone turns the figure; the label shows its turn.
    private void figureTurned(double yawDegrees) {
        if (!figureYaw.committed()) {
            return;
        }
        NpcStage.shared.setTurn(figureYaw.id(), yawDegrees);
        cameraDrawing.invalidate();
        flashZoomLabel(FigureYaw.label(yawDegrees));
    }

    private void figureShapeChanged(double metres, double leanDegrees) {
        NpcStage.shared.setMovableHeight(metres);
        NpcStage.shared.setMovableLean(leanDegrees);
        cameraDrawing.invalidate();
        flashZoomLabel(FigureTwist.label(NpcStage.shared.movableHeightM(), NpcStage.shared.movableLeanDegrees()));
    }

    private static float span(MotionEvent motion) {
        return (float) Math.hypot(motion.getX(0) - motion.getX(1), motion.getY(0) - motion.getY(1));
    }

    private static double fingerAngle(MotionEvent motion) {
        return FigureTwist.fingerAngle(motion.getX(0), motion.getY(0), motion.getX(1), motion.getY(1));
    }

    private void zoomChanged() {
        CameraService.setPinchZoom(paneZoom.zoom());
        showZoomed();
        flashZoomLabel(PaneZoom.label(paneZoom.zoom()));
    }

    // AR frames are zoomed here around the pane's centre; Camera2 frames arrive zoomed by the camera.
    private float digitalZoom(PreviewFrame frame) {
        return frame != null && frame.fromAr ? paneZoom.zoom() : 1f;
    }

    // Where the shown picture lies in the pane, zoom included: the picture, the overlay and taps all use it.
    private PictureFit shownFit(int width, int height) {
        PreviewFrame frame = shownFrame;
        return frame == null ? null : frame.fitIn(width, height, 0, digitalZoom(frame));
    }

    private void showZoomed() {
        PreviewFrame frame = shownFrame;
        PictureFit fit = shownFit(cameraView.getWidth(), cameraView.getHeight());
        arScreen.zoom = digitalZoom(frame);
        if (frame == null || fit == null) {
            return;
        }
        pictureMatrix.setScale(fit.width / frame.width, fit.height / frame.height);
        pictureMatrix.postTranslate(fit.left, fit.top);
        cameraView.setImageMatrix(pictureMatrix);
        cameraDrawing.invalidate();
    }

    private void resetZoom() {
        boolean was = paneZoom.reset();
        CameraService.setPinchZoom(PaneZoom.MIN);
        if (was) {
            showZoomed();
        }
    }

    // While the camera pane shows and the page is in front, the column's icons turn to stay upright as the phone turns
    // (the layout stays); the listener stops otherwise, so the accelerometer is not kept awake.
    private void followPhoneTurn() {
        boolean wanted = pageResumed && cameraPane != null && cameraPane.getVisibility() == View.VISIBLE;
        if (wanted == (phoneTurn != null)) {
            return;
        }
        if (wanted) {
            phoneTurn = new android.view.OrientationEventListener(this) {
                @Override
                public void onOrientationChanged(int degrees) {
                    phoneTurned(degrees);
                }
            };
            if (phoneTurn.canDetectOrientation()) {
                phoneTurn.enable();
            }
        } else {
            phoneTurn.disable();
            phoneTurn = null;
        }
        AppLog.info("pane icons follow the phone: " + (wanted ? "on" : "off"));
    }

    private void phoneTurned(int degrees) {
        int quarter = IconTurn.snapped(phoneQuarter, degrees);
        int icons = IconTurn.iconDegrees(quarter, DisplayTurn.degrees());
        phoneQuarter = quarter;
        if (icons == ((iconsTurned % 360) + 360) % 360) {
            return;
        }
        iconsTurned += IconTurn.shortest(iconsTurned, icons);
        for (int i = 0; i < paneButtons.getChildCount(); i++) {
            paneButtons.getChildAt(i).animate().rotation(iconsTurned).setDuration(ICON_TURN_MS).start();
        }
        for (int i = 0; i < npcEdits.getChildCount(); i++) {
            npcEdits.getChildAt(i).animate().rotation(iconsTurned).setDuration(ICON_TURN_MS).start();
        }
    }

    // Full screen is only a layout change: the same pane, camera feed, AR session and figures, at the whole screen's size.
    private void toggleFullscreen() {
        if (fullscreen.toggle(cameraPane.getVisibility() == View.VISIBLE)) {
            showFullscreen(PaneFullscreen.Leave.BUTTON);
        }
    }

    private void leaveFullscreen(PaneFullscreen.Leave why) {
        if (fullscreen.leave(why)) {
            showFullscreen(why);
        }
    }

    private void showFullscreen(PaneFullscreen.Leave why) {
        boolean on = fullscreen.on();
        if (on) {
            if (menuOpen) {
                slideMenu(false);
            }
            hideKeyboard();
        }
        page.fillWithPane(on);
        ImmersiveWindow.apply(getWindow(), on);
        fullscreenIcon.setGlyph(on ? GlyphView.Glyph.FULLSCREEN_EXIT : GlyphView.Glyph.FULLSCREEN);
        fullscreenButton.setContentDescription(on ? "Leave camera full screen" : "Camera full screen");
        AppLog.info("camera pane " + (on ? "full screen" : "back in the page") + " (" + PaneFullscreen.reason(why) + ")");
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        }
        if (focused != null) {
            focused.clearFocus();
        }
    }

    // Mockup L1_TAP_TO_ADJUST: a vertical list at the pane's left, one thumbnail per figure in the order they were
    // attached, scrolling with a thin yellow bar when it is taller than the pane, so it never covers the button column.
    private View npcTray() {
        npcTray = new android.widget.ScrollView(this);
        npcTray.setVisibility(View.GONE);
        npcTray.setVerticalScrollBarEnabled(true);
        npcTray.setScrollbarFadingEnabled(false);
        npcTray.setScrollBarSize(dp(NPC_SCROLLBAR_DP));
        npcTray.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            GradientDrawable bar = new GradientDrawable();
            bar.setColor(PANE_RING);
            bar.setCornerRadius(dp(NPC_SCROLLBAR_DP) / 2f);
            npcTray.setVerticalScrollbarThumbDrawable(bar);
        }
        npcTray.setPadding(0, 0, dp(NPC_SCROLLBAR_DP + 2), 0);
        npcThumbs = new LinearLayout(this);
        npcThumbs.setOrientation(LinearLayout.VERTICAL);
        npcTray.addView(npcThumbs);
        return npcTray;
    }

    // The tray's state ("Tap a spot to place", AR's state, the move hint, notes) at the bottom, right of the list ("Fix
    // here" is at the top).
    private View npcTrayText() {
        npcText = text("", 12, Color.WHITE);
        GradientDrawable chip = new GradientDrawable();
        chip.setColor(0xE014141E);
        chip.setCornerRadius(dp(12));
        npcText.setBackground(chip);
        npcText.setPadding(dp(10), dp(4), dp(10), dp(4));
        npcText.setVisibility(View.GONE);
        return npcText;
    }

    private FrameLayout.LayoutParams npcTextPlace(boolean besideList, boolean aboveEdits) {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.START | Gravity.BOTTOM;
        place.setMarginStart(besideList ? npcListRight() + dp(6) : dp(12));
        place.setMarginEnd(dp(12 + PANE_BUTTON_DP + 12));
        place.bottomMargin = aboveEdits ? dp(NPC_EDIT_BOTTOM_DP + TOUCH_TARGET_DP + 8) : dp(12);
        return place;
    }

    // Where the list ends, from the pane's left edge: margin, thumbnails and the scroll bar's room.
    private int npcListRight() {
        return dp(NPC_LIST_MARGIN_DP + NPC_THUMB_WIDTH_DP + NPC_SCROLLBAR_DP + 2);
    }

    // Every thumbnail: a tap makes that figure adjustable again (yellow border while it is), its X removes only it, and
    // on a placed figure the eye in the bottom left corner hides or shows it (hidden: crossed-out eye, picture dimmed).
    // hidden: null for a figure not placed yet, which has no eye.
    private View npcThumb(android.graphics.Bitmap picture, long id, int viewCount, Boolean hidden, boolean current) {
        FrameLayout holder = new FrameLayout(this);
        GradientDrawable backing = new GradientDrawable();
        backing.setColor(CameraSwitchButton.SEE_THROUGH);
        backing.setCornerRadius(dp(8));
        backing.setStroke(dp(current ? 3 : 2), current ? PANE_RING : NPC_THUMB_EDGE);
        holder.setBackground(backing);
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
        thumb.setPadding(dp(5), dp(5), dp(5), dp(5));
        thumb.setImageBitmap(picture);
        boolean dimmed = Boolean.TRUE.equals(hidden);
        thumb.setContentDescription(dimmed ? "Hidden figure" : current ? "Figure being adjusted" : "Figure, tap to adjust it");
        thumb.setAlpha(dimmed ? NPC_HIDDEN_ALPHA : 1f);
        thumb.setOnClickListener(view -> adjustFigure(id));
        holder.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView discard = text("\u2715", 12, Color.WHITE);
        discard.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(0xE0000000);
        discard.setBackground(dot);
        discard.setContentDescription("Remove this figure");
        discard.setOnClickListener(view -> removeOneFigure(id));
        holder.addView(discard, new FrameLayout.LayoutParams(dp(NPC_THUMB_BUTTON_DP), dp(NPC_THUMB_BUTTON_DP), Gravity.TOP | Gravity.END));
        if (picture != null && viewCount > 1) {
            addViewsBadge(holder, viewCount, dimmed);
        } else if (picture == null && NpcStage.shared.buildPercent() >= 0) {
            addBuildProgress(holder);
        }
        if (hidden != null) {
            addEyeButton(holder, id, hidden);
        }
        return holder;
    }

    // The eye in a placed figure's thumbnail's bottom left corner: a dark dot like the X with an eye (shown) or a
    // crossed-out eye (hidden); a tap hides or shows the figure. Its touch area is the corner around the dot.
    private void addEyeButton(FrameLayout holder, long id, boolean hidden) {
        FrameLayout touch = new FrameLayout(this);
        touch.setContentDescription(hidden ? "Show this figure" : "Hide this figure");
        touch.setOnClickListener(view -> NpcStage.shared.toggleHidden(id));
        FrameLayout dot = new FrameLayout(this);
        GradientDrawable look = new GradientDrawable();
        look.setShape(GradientDrawable.OVAL);
        look.setColor(0xE0000000);
        dot.setBackground(look);
        GlyphView eye = new GlyphView(this);
        eye.setGlyph(hidden ? GlyphView.Glyph.EYE_OFF : GlyphView.Glyph.EYE);
        eye.setColour(Color.WHITE);
        eye.setBackdrop(Color.BLACK);
        dot.addView(eye, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        touch.addView(dot, new FrameLayout.LayoutParams(dp(NPC_THUMB_BUTTON_DP), dp(NPC_THUMB_BUTTON_DP), Gravity.BOTTOM | Gravity.START));
        holder.addView(touch, new FrameLayout.LayoutParams(dp(NPC_EYE_TOUCH_WIDTH_DP), dp(NPC_EYE_TOUCH_HEIGHT_DP), Gravity.BOTTOM | Gravity.START));
    }

    // A 3D figure's thumbnail (layout C1): "3D\u00b7N" in its bottom right corner, N its views, clear of the eye in the
    // bottom left; 2D figures keep their look.
    private void addViewsBadge(FrameLayout holder, int viewCount, boolean dimmed) {
        TextView badge = text(VIEWS_BADGE + viewCount, 8, Color.BLACK);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setSingleLine(true);
        badge.setPadding(dp(2), 0, dp(2), 0);
        badge.setAlpha(dimmed ? 0.6f : 1f);
        GradientDrawable chip = new GradientDrawable();
        chip.setColor(PANE_RING);
        chip.setCornerRadius(dp(6));
        badge.setBackground(chip);
        badge.setContentDescription("3D figure, " + viewCount + " views");
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.END);
        place.bottomMargin = dp(5);
        place.setMarginEnd(dp(3));
        holder.addView(badge, place);
    }

    // The thumbnail of a 3D figure being built: a thin yellow bar and its percent above it, updated by showBuildProgress.
    private void addBuildProgress(FrameLayout holder) {
        FrameLayout bar = new FrameLayout(this);
        GradientDrawable track = new GradientDrawable();
        track.setColor(0x88000000);
        track.setCornerRadius(dp(2));
        bar.setBackground(track);
        View fill = new View(this);
        fill.setBackgroundColor(PANE_RING);
        bar.addView(fill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams barPlace = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM);
        barPlace.setMargins(dp(4), 0, dp(4), dp(4));
        holder.addView(bar, barPlace);
        TextView line = text("", 9, PANE_RING);
        line.setGravity(Gravity.CENTER);
        line.setShadowLayer(dp(2), 0, 0, Color.BLACK);
        FrameLayout.LayoutParams linePlace = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        linePlace.bottomMargin = dp(9);
        holder.addView(line, linePlace);
        buildBarFill = fill;
        buildLine = line;
    }

    private void showBuildProgress() {
        int percent = NpcStage.shared.buildPercent();
        if (buildBarFill == null || percent < 0) {
            return;
        }
        View bar = (View) buildBarFill.getParent();
        int width = bar.getWidth() > 0 ? bar.getWidth() : dp(NPC_THUMB_WIDTH_DP - 8);
        ViewGroup.LayoutParams fillPlace = buildBarFill.getLayoutParams();
        fillPlace.width = width * percent / 100;
        buildBarFill.setLayoutParams(fillPlace);
        buildLine.setText("3D " + percent + "%");
    }

    // A small "AR" in the pane's top right: green while ARCore has the camera, grey otherwise, with "· GPU" in blue or
    // "· CPU" in grey for the path that draws the picture.
    private View arBadge() {
        arBadge = text("AR", 11, GREY);
        arBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        arBadge.setShadowLayer(dp(2), 0, 0, Color.BLACK);
        arBadge.setContentDescription("AR off");
        return arBadge;
    }

    private FrameLayout.LayoutParams arBadgePlace() {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.END | Gravity.TOP;
        place.setMarginEnd(dp(10));
        place.topMargin = dp(6);
        return place;
    }

    private void showArBadge() {
        PreviewFrame frame = shownFrame;
        boolean arPictureShown = frame instanceof PreviewFrame.Cpu && frame.fromAr;
        ArBadge badge = ArBadge.of(CameraService.arRunning(), CameraService.arPreviewPath(), arPictureShown);
        if (badge == shownBadge) {
            return;
        }
        shownBadge = badge;
        android.text.SpannableString look = new android.text.SpannableString(badge.text());
        if (!badge.suffix.isEmpty()) {
            look.setSpan(new android.text.style.ForegroundColorSpan(badge == ArBadge.GPU ? GPU_BLUE : GREY),
                ArBadge.LABEL.length(), look.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        arBadge.setText(look);
        arBadge.setTextColor(badge == ArBadge.OFF ? GREY : GREEN);
        arBadge.setContentDescription(badge.description);
    }

    private FrameLayout.LayoutParams npcTrayPlace() {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.gravity = Gravity.START | Gravity.TOP;
        place.setMarginStart(dp(NPC_LIST_MARGIN_DP));
        place.topMargin = dp(8);
        place.bottomMargin = dp(8);
        return place;
    }

    private void showNpcTray() {
        if (npcTray == null) {
            return;
        }
        NpcStage stage = NpcStage.shared;
        String message = trayNote.isEmpty() ? stage.message() : trayNote;
        List<android.graphics.Bitmap> pictures = stage.trayPictures();
        boolean listed = !pictures.isEmpty();
        npcTray.setVisibility(listed ? View.VISIBLE : View.GONE);
        showNpcThumbs(pictures, stage.trayIds(), stage.trayViewCounts(), stage.trayHidden(), stage.trayCurrent());
        npcText.setText(message);
        npcText.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams textPlace = (FrameLayout.LayoutParams) npcText.getLayoutParams();
        followArNpc();
        showNpcEdits();
        FrameLayout.LayoutParams wanted = npcTextPlace(listed, npcEdits.getVisibility() == View.VISIBLE);
        if (textPlace.getMarginStart() != wanted.getMarginStart() || textPlace.bottomMargin != wanted.bottomMargin) {
            npcText.setLayoutParams(wanted);
        }
        cameraDrawing.keepLeftClear(listed ? npcListRight() : 0);
        showBuildProgress();
        showNpcFix();
        boolean figure = stage.hasFigure();
        if ((eraserButton.getVisibility() == View.VISIBLE) != figure) {
            eraserButton.setVisibility(figure ? View.VISIBLE : View.GONE);
            paneButtons.requestLayout();
        }
        cameraDrawing.invalidate();
    }

    // The thumbnails are built again only when the figures or the current one change; a new one scrolls into view.
    private void showNpcThumbs(List<android.graphics.Bitmap> pictures, List<Long> ids, List<Integer> viewCounts, List<Boolean> hidden, int current) {
        if (pictures.equals(shownThumbs) && ids.equals(shownIds) && viewCounts.equals(shownViewCounts) && hidden.equals(shownHidden)
            && current == shownCurrent) {
            return;
        }
        boolean added = pictures.size() > shownThumbs.size();
        shownThumbs = pictures;
        shownIds = ids;
        shownViewCounts = viewCounts;
        shownHidden = hidden;
        shownCurrent = current;
        npcThumbs.removeAllViews();
        buildBarFill = null;
        buildLine = null;
        for (int i = 0; i < pictures.size(); i++) {
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(dp(NPC_THUMB_WIDTH_DP), dp(NPC_THUMB_DP));
            if (i > 0) {
                place.topMargin = dp(6);
            }
            npcThumbs.addView(npcThumb(pictures.get(i), ids.get(i), viewCounts.get(i), hidden.get(i), i == current), place);
        }
        if (added) {
            npcTray.post(() -> npcTray.fullScroll(View.FOCUS_DOWN));
        }
    }

    // The document picker, like 3D+: it browses every folder (its side menu: Downloads, internal storage, other apps)
    // and shows file names, where the photo picker shows only the gallery. Neither needs a storage permission.
    private void pickNpcPicture() {
        if (!CameraService.modeOn()) {
            return;
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        try {
            startActivityForResult(pick, PICK_NPC_PICTURE);
        } catch (android.content.ActivityNotFoundException missing) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_NPC_PICTURE);
            } catch (android.content.ActivityNotFoundException none) {
                Toast.makeText(this, "No picture picker on this phone", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // 3D+: the document picker with several pictures, because it browses folders and shows file names (the views carry
    // their angle in the name); the photo picker has neither. The first NpcStage.MAX_VIEWS picked are used.
    private void pickNpcViews() {
        if (!CameraService.modeOn()) {
            return;
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).setType("image/*");
        try {
            startActivityForResult(pick, PICK_NPC_VIEWS);
        } catch (android.content.ActivityNotFoundException missing) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK_NPC_VIEWS);
            } catch (android.content.ActivityNotFoundException none) {
                Toast.makeText(this, "No picture picker on this phone", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // 3D+ long press: the document picker for one 3D file (the photo picker shows only pictures and videos).
    private void pickNpcMeshFile() {
        if (!CameraService.modeOn()) {
            return;
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, MESH_FILE_TYPES);
        try {
            startActivityForResult(pick, PICK_NPC_FILE);
        } catch (android.content.ActivityNotFoundException missing) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_NPC_FILE);
            } catch (android.content.ActivityNotFoundException none) {
                Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // The file's name and size are read off the main thread, then the build starts.
    private void openMeshFile(android.net.Uri file) {
        android.content.ContentResolver resolver = getContentResolver();
        new Thread(() -> {
            String name = displayName(resolver, file);
            long bytes = fileSize(resolver, file);
            runOnUiThread(() -> NpcStage.shared.uploadFile(file, name, bytes));
        }, "npc-mesh-file").start();
    }

    // -1 when the provider does not say.
    private static long fileSize(android.content.ContentResolver resolver, android.net.Uri file) {
        try (android.database.Cursor row = resolver.query(file, new String[] {android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) {
                return row.getLong(0);
            }
        } catch (RuntimeException unreadable) {
            AppLog.info("npc file size not read: " + unreadable.getClass().getSimpleName());
        }
        return -1;
    }

    // The picked pictures in pick order, at most NpcStage.MAX_VIEWS.
    private static List<android.net.Uri> pickedPictures(Intent data) {
        List<android.net.Uri> pictures = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount() && pictures.size() < NpcStage.MAX_VIEWS; i++) {
                if (clip.getItemAt(i).getUri() != null) {
                    pictures.add(clip.getItemAt(i).getUri());
                }
            }
        } else if (data.getData() != null) {
            pictures.add(data.getData());
        }
        return pictures;
    }

    // Thumbnails and file names are read off the main thread, then the angle sheet opens; Build 3D starts the build.
    private void openAngleSheet(List<android.net.Uri> pictures) {
        android.content.ContentResolver resolver = getContentResolver();
        new Thread(() -> {
            List<android.graphics.Bitmap> thumbs = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (android.net.Uri picture : pictures) {
                names.add(displayName(resolver, picture));
                try {
                    thumbs.add(NpcStage.decode(resolver, picture, NPC_SHEET_THUMB_PX, NPC_SHEET_THUMB_PX));
                } catch (java.io.IOException | RuntimeException | OutOfMemoryError unreadable) {
                    thumbs.add(null);
                }
            }
            double[][] angles = ViewAngles.assign(names);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    FigureAnglesSheet.show(this, thumbs, angles, FigureBuilders.stored(this),
                        (chosen, kind) -> NpcStage.shared.uploadViews(pictures, chosen, kind));
                }
            });
        }, "npc-angle-sheet").start();
    }

    private static String displayName(android.content.ContentResolver resolver, android.net.Uri picture) {
        try (android.database.Cursor row = resolver.query(picture, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) {
                return row.getString(0);
            }
        } catch (RuntimeException unreadable) {
            AppLog.info("npc picture name not read: " + unreadable.getClass().getSimpleName());
        }
        return picture.getLastPathSegment();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_NPC_VIEWS && resultCode == RESULT_OK && data != null) {
            List<android.net.Uri> pictures = pickedPictures(data);
            AppLog.info("npc 3d pictures chosen: " + pictures.size());
            if (!pictures.isEmpty()) {
                openAngleSheet(pictures);
            }
            return;
        }
        if (requestCode == PICK_NPC_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            AppLog.info("npc 3d file chosen");
            openMeshFile(data.getData());
            return;
        }
        if (requestCode != PICK_NPC_PICTURE || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        AppLog.info("npc picture chosen");
        NpcStage.shared.upload(data.getData());
    }

    // With a figure waiting, a tap places it there; while one is being placed, a tap moves the placing dot and its feet
    // there and focuses there without the focus ring (the dot shows the spot); otherwise a tap focuses. The pane point
    // goes back through the zoom to the picture.
    private void tapOnPicture(float x, float y) {
        PreviewFrame frame = shownFrame;
        boolean placing = NpcStage.shared.placing();
        if (frame != null && (NpcStage.shared.takesTaps() || placing)) {
            PictureFit fit = shownFit(cameraView.getWidth(), cameraView.getHeight());
            float across = fit == null ? -1 : fit.across(x);
            float down = fit == null ? -1 : fit.down(y);
            boolean onPicture = across >= 0 && across <= 1 && down >= 0 && down <= 1;
            if (onPicture && NpcStage.shared.takesTaps() && NpcStage.shared.placeAt(across, down, frame.rotation)) {
                return;
            }
            if (onPicture && placing) {
                NpcStage.shared.moveTo(across, down, frame.rotation);
                focusAt(x, y, false);
                return;
            }
        }
        focusAt(x, y, true);
    }

    // The same service actions as the floating panel's vision and translation buttons.
    private void toggleFromPane(String action) {
        if (CameraService.modeOn()) {
            startService(new Intent(this, VoiceService.class).setAction(action));
        }
    }

    private View roundButton(GlyphView icon, String description) {
        FrameLayout button = new FrameLayout(this);
        button.setBackground(paneButtonLook(false));
        icon.setBackdrop(CameraSwitchButton.SEE_THROUGH);
        button.setContentDescription(description);
        button.addView(icon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        return button;
    }

    // On: a yellow ring, as the floating panel shows vision on.
    private GradientDrawable paneButtonLook(boolean on) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(CameraSwitchButton.SEE_THROUGH);
        if (on) {
            circle.setStroke(dp(PANE_RING_DP), PANE_RING);
        }
        return circle;
    }

    private void placePaneButtons(int paneHeight) {
        paneButtons.fitTo(paneHeight);
    }

    private void showCameraPane(boolean on) {
        cameraPane.setVisibility(on ? View.VISIBLE : View.GONE);
        followPhoneTurn();
        CameraSwitchButton.show(lensButton);
        CameraFrames frames = CameraFrames.current;
        intervalIcon.setGlyph(frames != null && frames.intervalOn() ? GlyphView.Glyph.INTERVAL : GlyphView.Glyph.INTERVAL_OFF);
        showVisionButtons();
        if (on) {
            CameraService.previewSinks.add(cameraSink);
            DrawingBoard.shared.attach(DrawTarget.CAMERA_CHAT, cameraDrawing);
        } else {
            leaveFullscreen(PaneFullscreen.Leave.CAMERA_OFF);
            CameraService.previewSinks.remove(cameraSink);
            DrawingBoard.shared.detach(DrawTarget.CAMERA_CHAT, cameraDrawing);
            cameraView.setImageDrawable(null);
            arScreen.show(false);
            shownFrame = null;
            resetZoom();
        }
    }

    private void showVisionButtons() {
        boolean cameraOn = CameraService.modeOn();
        boolean translating = VisionMode.shared.translationOn();
        visionButton.setBackground(paneButtonLook(VisionMode.shared.on()));
        translationButton.setBackground(paneButtonLook(translating));
        translationIcon.setGlyph(translating ? GlyphView.Glyph.TRANSLATE : GlyphView.Glyph.TRANSLATE_OFF);
        visionButton.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        translationButton.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        visionButton.setEnabled(cameraOn);
        translationButton.setEnabled(cameraOn);
        npcButton.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        npcButton.setEnabled(cameraOn);
        npc3dButton.setAlpha(cameraOn ? 1f : DISABLED_ALPHA);
        npc3dButton.setEnabled(cameraOn);
        showNpcTray();
        showArBadge();
    }

    private void showCameraFrame(PreviewFrame frame) {
        cameraView.post(() -> {
            if (cameraPane.getVisibility() == View.VISIBLE) {
                PreviewFrame before = shownFrame;
                if (frame instanceof PreviewFrame.Cpu) {
                    cameraView.setImageBitmap(((PreviewFrame.Cpu) frame).picture);
                    if (frame.fromAr) {
                        ArMeter.frameShown();
                    }
                } else if (before == null || !before.onGpu()) {
                    cameraView.setImageDrawable(null);
                }
                arScreen.show(frame.onGpu());
                shownFrame = frame;
                showArBadge();
                if (!frame.sameShape(before)) {
                    showZoomed();
                }
            }
        });
    }

    private void focusAt(float x, float y, boolean ring) {
        PreviewFrame frame = shownFrame;
        CameraService service = CameraService.current;
        if (frame == null || service == null) {
            return;
        }
        FocusSpot spot = FocusSpot.underTouch(x, y, cameraView.getWidth(), cameraView.getHeight(), 0,
            frame.width, frame.height, frame.rotation);
        if (spot != null && service.focusOn(spot) && ring) {
            FocusRing.showOn(cameraView, x, y, getResources().getDisplayMetrics().density);
        }
    }

    private void sendTyped() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || !canSend) {
            return;
        }
        jumpToBottomOnce = true;
        submittedAfterUserId = newestUserId(shownSession);
        submittedAtMs = System.currentTimeMillis();
        sendChat(SessionDirectory.MAIN_CHAT, reply == null ? text : reply.line(text));
        input.setText("");
        drafts.save(shownSession.id, "");
        history = null;
        showReply(null);
        keepMainInputFocus();
    }

    // Puts the cursor back in the main message box when the user was working there (after sending, after a re-render),
    // unless a thread reply box has the cursor.
    private void keepMainInputFocus() {
        if (mainInputActive && !fullscreen.on() && input.isEnabled() && focusedThreadInput() == null && !input.hasFocus()) {
            input.requestFocus();
        }
    }

    private boolean browseHistory(int keyCode) {
        boolean up = keyCode == KeyEvent.KEYCODE_DPAD_UP;
        if ((!up && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) || !canSend || !cursorOnEdgeLine(up)) {
            return false;
        }
        if (history == null || !history.browsing()) {
            List<String> typed = new ArrayList<>();
            for (SessionDirectory.Message message : shownSession.messages) {
                if (SessionDirectory.FROM_USER.equals(message.from) && message.typed && !message.deleted()) {
                    typed.add(ReplyQuote.withoutQuote(message.text));
                }
            }
            history = new TypedHistory(typed);
        }
        String recalled = up ? history.older(input.getText().toString()) : history.newer();
        if (recalled == null) {
            return false;
        }
        input.setText(recalled);
        input.setSelection(recalled.length());
        return true;
    }

    private boolean cursorOnEdgeLine(boolean first) {
        Layout layout = input.getLayout();
        int cursor = input.getSelectionStart();
        if (layout == null || cursor != input.getSelectionEnd()) {
            return layout == null;
        }
        int line = layout.getLineForOffset(cursor);
        return first ? line == 0 : line == layout.getLineCount() - 1;
    }

    private View deletedBody(int size) {
        TextView placeholder = text("message deleted by user", size, HINT);
        placeholder.setTypeface(placeholder.getTypeface(), Typeface.ITALIC);
        return placeholder;
    }

    // Only the user's tap gets here; the service takes it as an intent, never as a protocol command.
    private void deleteMessage(SessionDirectory.Message message) {
        if (shownSession == null) {
            return;
        }
        keepScrollOnce = true;
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_DELETE_MESSAGE)
            .putExtra(VoiceService.EXTRA_SESSION_ID, shownSession.id)
            .putExtra(VoiceService.EXTRA_MESSAGE_ID, message.id));
    }

    // Only the user's own Delete in the trash's confirmation gets here; the service takes it as one intent, never as a
    // protocol command.
    private void deleteMessages(long[] ids) {
        if (shownSession == null || ids.length == 0) {
            return;
        }
        keepScrollOnce = true;
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_DELETE_MESSAGES)
            .putExtra(VoiceService.EXTRA_SESSION_ID, shownSession.id)
            .putExtra(VoiceService.EXTRA_MESSAGE_IDS, ids));
    }

    private void copyMessage(String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("message", text));
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        }
    }

    private View menu() {
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(MENU_BACKGROUND);
        menu.setPadding(0, dp(36), 0, dp(16));
        menu.setClickable(true);
        TextView heading = text("Conversations", 14, HINT);
        heading.setPadding(dp(20), dp(8), dp(20), dp(8));
        menu.addView(heading);
        menu.addView(newConversationButton());
        menuSessions = new LinearLayout(this);
        menuSessions.setOrientation(LinearLayout.VERTICAL);
        ScrollView sessionsScroll = new ScrollView(this);
        sessionsScroll.addView(menuSessions);
        menu.addView(sessionsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        View separator = new View(this);
        separator.setBackgroundColor(Color.parseColor("#33334A"));
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        line.setMargins(0, dp(8), 0, dp(8));
        menu.addView(separator, line);
        menu.addView(menuItem("\uD83D\uDD52  Scheduled jobs", view -> {
            slideMenu(false);
            startActivity(new Intent(this, ScheduledJobsActivity.class));
        }));
        menu.addView(menuItem("\u2699  Settings", view -> {
            slideMenu(false);
            startActivity(new Intent(this, SettingsActivity.class));
        }));
        menu.addView(menuItem("\u23FB  Exit", view -> exitApp()));
        return menu;
    }

    private View newConversationButton() {
        TextView button = text("+  New conversation", 16, TEXT);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription("New conversation");
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(BUTTON_RED);
        pill.setCornerRadius(dp(24));
        button.setBackground(pill);
        button.setOnClickListener(view -> {
            String suggestion = suggestedConversationName();
            NewConversationSheet.show(this, suggestion, name -> startDetached(name, suggestion));
        });
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        place.setMargins(dp(16), dp(4), dp(16), dp(8));
        button.setLayoutParams(place);
        return button;
    }

    private String suggestedConversationName() {
        List<String> names = new ArrayList<>();
        for (SessionDirectory.Session session : VoiceService.sessionsNow) {
            names.add(session.name);
        }
        return SessionDirectory.suggestedName(names);
    }

    // The page picks the id, so the new conversation shows as soon as the service has it. A name left as the suggestion
    // is marked so: the user did not choose it, and a tab it is linked to keeps its own title.
    private void startDetached(String name, String suggestion) {
        String cleaned = SessionDirectory.cleanName(name);
        String id = SessionDirectory.DETACHED_PREFIX + java.util.UUID.randomUUID().toString().substring(0, 8);
        startingDetachedId = id;
        viewedId = id;
        jumpToBottomOnce = true;
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_NEW_CONVERSATION)
            .putExtra(VoiceService.EXTRA_SESSION_ID, id)
            .putExtra(VoiceService.EXTRA_NAME, name)
            .putExtra(VoiceService.EXTRA_SUGGESTED, cleaned.isEmpty() || cleaned.equals(suggestion)));
        slideMenu(false);
    }

    // Tapping an offline chat shows it and aims typed and spoken turns at it while nothing is selected (they queue
    // there); selecting an offline tab is dropped at once (SessionDirectory.refreshSelection). With nothing selected
    // the page shows where turns go now: the conversation picked last, else the offline notes. An alert's tap shows a
    // connected tab the same way without selecting it: typed turns go to it, the voice stays with the selected one.
    private void refresh() {
        List<SessionDirectory.Session> sessions = VoiceService.sessionsNow;
        menuSessions.removeAllViews();
        SessionDirectory.Session selected = null;
        SessionDirectory.Session viewed = null;
        SessionDirectory.Session offlineTarget = null;
        boolean anyOpen = false;
        List<SessionDirectory.Session> offline = new java.util.ArrayList<>();
        List<SessionDirectory.Session> notLinked = new java.util.ArrayList<>();
        for (SessionDirectory.Session session : sessions) {
            boolean detached = SessionDirectory.detached(session.id);
            if (session.green) {
                menuSessions.addView(sessionRow(session));
                anyOpen = true;
            } else if (detached && (!session.messages.isEmpty() || !SessionDirectory.OFFLINE_NOTES.equals(session.id))) {
                notLinked.add(session);
            } else if (!detached && !session.messages.isEmpty()) {
                offline.add(session);
            }
            if (session.selected) {
                selected = session;
            }
            if (session.id.equals(viewedId) && (!session.green || !session.selected)) {
                viewed = session;
            }
            if (session.id.equals(VoiceService.offlineTargetNow)) {
                offlineTarget = session;
            }
        }
        if (offlineTarget == null) {
            offlineTarget = new SessionDirectory.Session(SessionDirectory.OFFLINE_NOTES, SessionDirectory.OFFLINE_NOTES_NAME, 0);
        }
        if (!anyOpen) {
            TextView none = text(VoiceService.running ? "No Termux tab with Claude is connected." : "PC Phone is stopped.", 14, HINT);
            none.setPadding(dp(20), dp(8), dp(20), dp(8));
            menuSessions.addView(none);
        }
        addMenuSection("Not linked", notLinked);
        addMenuSection("Offline", offline);
        if (viewed != null && viewed.id.equals(startingDetachedId)) {
            startingDetachedId = null;
        }
        if (viewed == null && (viewedId == null || !viewedId.equals(startingDetachedId))) {
            viewedId = null;
        }
        SessionDirectory.Session shown = viewed != null ? viewed : selected != null ? selected : offlineTarget;
        showConversation(shown);
        String voiceName = selected != null && selected.green ? selected.name : null;
        String waits = SessionDirectory.OFFLINE_NOTES.equals(shown.id)
            ? "Offline notes. Not tied to a Claude tab: nothing here is sent."
            : SessionDirectory.detached(shown.id)
            ? "Not linked to a Claude tab: nothing here is sent. Link it from the menu (long press) when a tab connects."
            : "This tab is offline. Messages wait until it connects.";
        if (shown.green) {
            waits = "Typed messages go to " + shown.name + ".";
        }
        readOnlyText.setText(voiceName == null ? waits : waits + " The voice stays with " + voiceName + ".");
        readOnlyBack.setText(voiceName == null ? "Close" : "Back to " + voiceName);
        readOnlyBack.setVisibility(viewed != null ? View.VISIBLE : View.GONE);
        readOnlyBar.setVisibility(!shown.green || viewed != null ? View.VISIBLE : View.GONE);
        inputRowView.setVisibility(View.VISIBLE);
    }

    private void addMenuSection(String title, List<SessionDirectory.Session> rows) {
        if (rows.isEmpty()) {
            return;
        }
        TextView heading = text(title, 12, HINT);
        heading.setPadding(dp(20), dp(16), dp(20), dp(4));
        menuSessions.addView(heading);
        for (SessionDirectory.Session session : rows) {
            menuSessions.addView(sessionRow(session));
        }
    }

    private void showConversation(SessionDirectory.Session session) {
        boolean sameSession = shownSession != null && session != null && shownSession.id.equals(session.id);
        boolean followSubmit = sameSession
            && ScrollToBottomRule.followingSubmit(submittedAfterUserId, submittedAtMs, System.currentTimeMillis());
        if (!followSubmit || ScrollToBottomRule.submitLanded(submittedAfterUserId, newestUserId(session))) {
            submittedAfterUserId = ScrollToBottomRule.NOT_SUBMITTED;
        }
        boolean readingHistory = sameSession && !jumpToBottomOnce && !followSubmit && awayFromBottom();
        jumpToBottomOnce = false;
        if (!sameSession) {
            seenMessageCount = 0;
            unseenMessages = false;
        }
        boolean switching = shownSession == null || session == null || !shownSession.id.equals(session.id);
        if (PaneFullscreen.conversationChanged(shownSession == null ? null : shownSession.id, session == null ? null : session.id)) {
            leaveFullscreen(PaneFullscreen.Leave.CONVERSATION_CHANGED);
        }
        if (switching) {
            saveDrafts();
            history = null;
            selection.leave();
            bubbleActions.forget();
            showReply(null);
            openThreads.clear();
            threadInputs.clear();
        }
        bubbleActions.chatRedrawn();
        shownSession = session;
        if (switching) {
            restoreDrafts(session);
        }
        title.setText(session == null ? "No conversation selected" : session.name);
        canSend = session != null;
        input.setEnabled(canSend);
        input.setHint(session == null ? "No conversation selected" : session.green ? "Message"
            : SessionDirectory.detached(session.id) ? "Note (not sent)" : "Message (queued)");
        sendButton.setAlpha(canSend ? 1f : 0.35f);
        addStateIcons(titleIcons, session != null && session.green);
        showPresence(session);
        selectionMarks.clear();
        if (session == null) {
            selection.leave();
        } else {
            selection.keepOnly(session.messages);
        }
        showSelectionHeader();
        showCameraPane(CameraService.pageShown());
        setDotColor(titleDot, session != null && session.green ? GREEN : GREY);
        EditText typingInThread = focusedThreadInput();
        boolean keepPlace = !followSubmit && (keepScrollOnce || typingInThread != null || readingHistory);
        keepScrollOnce = false;
        int scrolledTo = messagesScroll.getScrollY();
        messages.removeAllViews();
        if (session == null) {
            showTyping(false, messages);
            messages.addView(text("Open the menu from the left edge and pick a conversation.", 14, HINT));
            return;
        }
        Map<Long, List<SessionDirectory.Message>> threads = threadsOf(session.messages);
        dotsThread = session.busy && threads.containsKey(session.busyThreadOf) ? session.busyThreadOf : SessionDirectory.MAIN_CHAT;
        threadDotsSlot = null;
        for (SessionDirectory.Message message : session.messages) {
            if (message.inThread() && threads.containsKey(message.threadOf)) {
                continue;
            }
            messages.addView(bubble(message, threads.get(message.id)),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        showTyping(session.busy, dotsThread == SessionDirectory.MAIN_CHAT ? messages : threadDotsSlot);
        if (typingInThread != null && typingInThread.getParent() != null) {
            typingInThread.requestFocus();
        } else {
            keepMainInputFocus();
        }
        if (ScrollToBottomRule.unseenArrived(readingHistory, seenMessageCount, session.messages.size())) {
            unseenMessages = true;
        }
        if (keepPlace) {
            messagesScroll.post(() -> {
                messagesScroll.scrollTo(0, scrolledTo);
                updateScrollButton();
            });
        } else {
            markAllSeen();
            messagesScroll.post(() -> {
                messagesScroll.fullScroll(View.FOCUS_DOWN);
                updateScrollButton();
            });
        }
    }

    private void restoreDrafts(SessionDirectory.Session session) {
        String text = session == null ? "" : drafts.restore(session.id);
        input.setText(text);
        input.setSelection(text.length());
        if (session != null) {
            openThreads.addAll(drafts.threadsWithDrafts(session.id));
        }
    }

    private static long newestUserId(SessionDirectory.Session session) {
        long newest = 0;
        if (session != null) {
            for (SessionDirectory.Message message : session.messages) {
                if (SessionDirectory.FROM_USER.equals(message.from)) {
                    newest = Math.max(newest, message.id);
                }
            }
        }
        return newest;
    }

    // Thread replies by the id of their first message; a reply whose first message is gone stays in the main chat.
    private static Map<Long, List<SessionDirectory.Message>> threadsOf(List<SessionDirectory.Message> all) {
        Set<Long> mainIds = new HashSet<>();
        for (SessionDirectory.Message message : all) {
            if (!message.inThread()) {
                mainIds.add(message.id);
            }
        }
        Map<Long, List<SessionDirectory.Message>> threads = new HashMap<>();
        for (SessionDirectory.Message message : all) {
            if (message.inThread() && mainIds.contains(message.threadOf)) {
                threads.computeIfAbsent(message.threadOf, parent -> new ArrayList<>()).add(message);
            }
        }
        return threads;
    }

    private EditText focusedThreadInput() {
        for (EditText field : threadInputs.values()) {
            if (field.hasFocus()) {
                return field;
            }
        }
        return null;
    }

    private View bubble(SessionDirectory.Message message, List<SessionDirectory.Message> replies) {
        boolean fromUser = SessionDirectory.FROM_USER.equals(message.from);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(fromUser ? Gravity.END : Gravity.START);
        holder.setPadding(0, dp(4), 0, dp(4));
        ReplyQuote quote = fromUser && message.typed && !message.deleted() ? ReplyQuote.leading(message.text) : null;
        String shown = quote == null ? message.text : ReplyQuote.withoutQuote(message.text);
        View body = message.deleted() ? deletedBody(16) : richBody(message);
        if (body == null) {
            String prefix = fromUser && !message.typed ? "\uD83C\uDF99 " : "";
            body = quote == null ? text(prefix + shown, 16, TEXT) : quotedBody(quote, shown);
        }
        body.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fromUser ? USER_BUBBLE : CLAUDE_BUBBLE);
        shape.setCornerRadius(dp(16));
        body.setBackground(shape);
        BubbleFrame frame = new BubbleFrame(this, body, fromUser ? USER_MAX_SHARE : CLAUDE_MAX_SHARE);
        if (selection.on() && !message.deleted()) {
            holder.addView(selectionRow(message, frame, shape, fromUser),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            holder.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (!message.deleted() && !selection.on()) {
            String plain = message.markdown ? Markdown.plainText(message.text) : shown;
            Runnable thread = message.inThread() ? null : () -> openThread(message.id, true);
            Runnable tap = bubbleActions.bind(BubbleActions.key(message), holder, body, shape,
                () -> copyMessage(shown), () -> replyTo(message, plain), thread, () -> deleteMessage(message));
            if (!(body instanceof TextView)) {
                body.setOnClickListener(view -> tap.run());
            }
            SelectableText.apply(body, tap, part -> replyTo(message, part));
        }
        String note = DateUtils.formatDateTime(this, message.atMs, DateUtils.FORMAT_SHOW_TIME);
        if (fromUser && message.queued && !message.deleted()) {
            note += "  \uD83D\uDD52 queued";
        } else if (fromUser && !message.delivered && !message.deleted()) {
            note += message.neverSent || shownSession != null && SessionDirectory.detached(shownSession.id) ? "  not sent" : "  not delivered yet";
        }
        if (!fromUser && !message.spoken && !message.deleted()) {
            note += "  not spoken";
        }
        holder.addView(metaRow(note, message));
        int replyCount = replies == null ? 0 : replies.size();
        if (!message.inThread() && (replyCount > 0 || openThreads.contains(message.id))) {
            holder.addView(threadChip(message.id, replies == null ? new ArrayList<>() : replies));
            if (openThreads.contains(message.id)) {
                holder.addView(inlineThread(message.id, replies));
            }
        }
        return holder;
    }

    private View metaRow(String note, SessionDirectory.Message message) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(note, 11, HINT));
        if (message.edited()) {
            TextView mark = text("edited " + DateUtils.formatDateTime(this, message.editedAtMs, DateUtils.FORMAT_SHOW_TIME), 11, QuoteView.ACCENT);
            mark.setPaintFlags(mark.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            mark.setPadding(dp(10), dp(4), dp(4), dp(4));
            mark.setContentDescription("Edited, show the earlier versions");
            mark.setOnClickListener(view -> showVersions(message));
            row.addView(mark);
        }
        return row;
    }

    // Newest first: the current text, then each earlier one; a tap shows that version in full, read only.
    private void showVersions(SessionDirectory.Message message) {
        int count = message.earlier.size() + 1;
        String[] labels = new String[count];
        labels[0] = "v" + count + "  " + clock(message.editedAtMs) + " \u00B7 current\n" + snippet(message.text, message.markdown);
        for (int i = 1; i < count; i++) {
            SessionDirectory.Version version = message.earlier.get(count - 1 - i);
            labels[i] = "v" + (count - i) + "  " + clock(version.atMs) + "\n" + snippet(version.text, version.markdown);
        }
        new AlertDialog.Builder(this)
            .setTitle("Earlier versions")
            .setItems(labels, (dialog, which) -> {
                if (which == 0) {
                    Toast.makeText(this, "v" + count + " is the current version", Toast.LENGTH_SHORT).show();
                    return;
                }
                showVersion(message, count - which, message.earlier.get(count - 1 - which));
            })
            .setNegativeButton("Close", null)
            .show();
    }

    private void showVersion(SessionDirectory.Message message, int number, SessionDirectory.Version version) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(8), dp(20), dp(8));
        column.addView(text("Read only. This is how the message looked before the edit.", 12, HINT));
        View body = null;
        if (version.markdown && VoiceService.richTextNow) {
            try {
                body = new RichMessage(this).render(version.text);
            } catch (RuntimeException e) {
                AppLog.info("earlier version shown as plain text: " + e);
            }
        }
        if (body == null) {
            body = text(version.text, 15, TEXT);
        }
        body.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(CLAUDE_BUBBLE);
        shape.setCornerRadius(dp(12));
        body.setBackground(shape);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        below.topMargin = dp(8);
        column.addView(body, below);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        new AlertDialog.Builder(this)
            .setTitle("Version " + number + " \u00B7 " + clock(version.atMs))
            .setView(scroll)
            .setPositiveButton("All versions", (dialog, button) -> showVersions(message))
            .setNegativeButton("Close", null)
            .show();
    }

    private String clock(long atMs) {
        return DateUtils.formatDateTime(this, atMs, DateUtils.FORMAT_SHOW_TIME);
    }

    private static String snippet(String text, boolean markdown) {
        return ReplyQuote.shorten(markdown ? Markdown.plainText(text) : text, ReplyQuote.STRIP_MAX * 2);
    }

    private View selectionRow(SessionDirectory.Message message, BubbleFrame frame, GradientDrawable shape, boolean fromUser) {
        SelectionRow row = new SelectionRow(this, frame, shape, fromUser, dp(8));
        row.setOnClickListener(view -> toggleSelected(message));
        Runnable mark = () -> row.show(selection.selected(message.id));
        mark.run();
        selectionMarks.add(mark);
        return row;
    }

    // Chosen in the threads mockup (T2_INLINE_THREAD): the thread opens in place under its first message, indented.
    private View threadChip(long parentId, List<SessionDirectory.Message> replies) {
        int replyCount = replies.size();
        boolean open = openThreads.contains(parentId);
        String label = "\uD83D\uDCAC " + (replyCount == 0 ? "Thread" : replyCount + (replyCount == 1 ? " reply" : " replies"))
            + (!open && parentId == dotsThread ? "  \u2022\u2022\u2022" : "") + (open ? " \u25B4" : " \u25BE");
        TextView chip = text(label, 13, QuoteView.ACCENT);
        if (selection.on() && replyCount > 0) {
            Runnable mark = () -> chip.setText(label + "  \u00B7 " + selectedAmong(replies) + " selected");
            mark.run();
            selectionMarks.add(mark);
        }
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setMinHeight(dp(36));
        chip.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(MENU_BACKGROUND);
        pill.setStroke(dp(1), THREAD_LINE);
        pill.setCornerRadius(dp(14));
        chip.setBackground(pill);
        chip.setContentDescription(open ? "Close the thread" : "Open the thread");
        chip.setOnClickListener(view -> {
            if (open) {
                openThreads.remove(parentId);
                keepScrollOnce = true;
                showConversation(shownSession);
            } else {
                openThread(parentId, false);
            }
        });
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.topMargin = dp(5);
        chip.setLayoutParams(place);
        return chip;
    }

    private int selectedAmong(List<SessionDirectory.Message> replies) {
        int count = 0;
        for (SessionDirectory.Message reply : replies) {
            if (selection.selected(reply.id)) {
                count++;
            }
        }
        return count;
    }

    private void openThread(long parentId, boolean typeNow) {
        openThreads.add(parentId);
        keepScrollOnce = true;
        showConversation(shownSession);
        EditText field = threadInputs.get(parentId);
        if (typeNow && field != null && field.isEnabled()) {
            messagesScroll.post(() -> {
                field.requestFocus();
                ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    private View inlineThread(long parentId, List<SessionDirectory.Message> replies) {
        LinearLayout indented = new LinearLayout(this);
        indented.setOrientation(LinearLayout.HORIZONTAL);
        View line = new View(this);
        line.setBackgroundColor(THREAD_LINE);
        indented.addView(line, new LinearLayout.LayoutParams(dp(2), ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(10), 0, 0, 0);
        if (replies != null) {
            for (SessionDirectory.Message message : replies) {
                column.addView(threadBubble(message), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        if (parentId == dotsThread) {
            threadDotsSlot = new LinearLayout(this);
            column.addView(threadDotsSlot);
        }
        column.addView(threadInputRow(parentId));
        indented.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        place.setMargins(dp(18), dp(4), 0, dp(6));
        indented.setLayoutParams(place);
        return indented;
    }

    private View threadBubble(SessionDirectory.Message message) {
        boolean fromUser = SessionDirectory.FROM_USER.equals(message.from);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(fromUser ? Gravity.END : Gravity.START);
        holder.setPadding(0, dp(4), 0, dp(4));
        View body = message.deleted() ? deletedBody(14) : richBody(message);
        if (body == null) {
            body = text(message.text, 14, TEXT);
        }
        body.setPadding(dp(11), dp(8), dp(11), dp(8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fromUser ? USER_BUBBLE : CLAUDE_BUBBLE);
        shape.setCornerRadius(dp(16));
        body.setBackground(shape);
        BubbleFrame frame = new BubbleFrame(this, body, fromUser ? USER_MAX_SHARE : CLAUDE_MAX_SHARE);
        if (selection.on() && !message.deleted()) {
            holder.addView(selectionRow(message, frame, shape, fromUser),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            holder.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (!message.deleted() && !selection.on()) {
            String plain = message.markdown ? Markdown.plainText(message.text) : message.text;
            Runnable tap = bubbleActions.bind(BubbleActions.key(message), holder, body, shape,
                () -> copyMessage(plain), null, null, () -> deleteMessage(message));
            if (!(body instanceof TextView)) {
                body.setOnClickListener(view -> tap.run());
            }
            SelectableText.apply(body, tap, null);
        }
        String note = clock(message.atMs);
        if (fromUser && message.queued && !message.deleted()) {
            note += "  \uD83D\uDD52 queued";
        } else if (fromUser && !message.delivered && !message.deleted()) {
            note += message.neverSent || shownSession != null && SessionDirectory.detached(shownSession.id) ? "  not sent" : "  not delivered yet";
        }
        holder.addView(metaRow(note, message));
        return holder;
    }

    // The field is kept across redraws of the chat, so what is being typed and the keyboard stay.
    private View threadInputRow(long parentId) {
        EditText field = threadInputs.get(parentId);
        if (field == null) {
            field = new EditText(this);
            field.setTextColor(TEXT);
            field.setHintTextColor(HINT);
            field.setTextSize(14);
            field.setMaxLines(4);
            field.setHint("Reply in thread");
            field.setInputType(EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES | EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE);
            field.setPadding(dp(12), dp(8), dp(12), dp(8));
            GradientDrawable round = new GradientDrawable();
            round.setColor(MENU_BACKGROUND);
            round.setCornerRadius(dp(20));
            field.setBackground(round);
            String draft = shownSession == null ? "" : drafts.restoreThread(shownSession.id, parentId);
            field.setText(draft);
            field.setSelection(draft.length());
            field.addTextChangedListener(draftWatcher());
            field.setOnFocusChangeListener((view, focused) -> {
                if (focused) {
                    mainInputActive = false;
                }
            });
            threadInputs.put(parentId, field);
        } else if (field.getParent() != null) {
            ((ViewGroup) field.getParent()).removeView(field);
        }
        field.setEnabled(canSend);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(2));
        row.addView(field, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sendInThread = text("\u27A4", 15, TEXT);
        sendInThread.setGravity(Gravity.CENTER);
        sendInThread.setContentDescription("Send in the thread");
        sendInThread.setAlpha(canSend ? 1f : 0.35f);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BUTTON_RED);
        sendInThread.setBackground(circle);
        EditText typed = field;
        sendInThread.setOnClickListener(view -> sendInThread(parentId, typed));
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(dp(38), dp(38));
        button.setMarginStart(dp(8));
        row.addView(sendInThread, button);
        return row;
    }

    private void sendInThread(long parentId, EditText field) {
        String text = field.getText().toString().trim();
        if (text.isEmpty() || !canSend) {
            return;
        }
        sendChat(parentId, text);
        field.setText("");
        drafts.saveThread(shownSession.id, parentId, "");
    }

    private View quotedBody(ReplyQuote quote, String text) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        below.bottomMargin = dp(6);
        column.addView(QuoteView.create(this, quote.author(), quote.quoted, false, QUOTE_IN_BUBBLE), below);
        column.addView(text(text, 16, TEXT));
        return column;
    }

    // A rich message that cannot be drawn falls back to its plain source text, as does every message while rich text is
    // switched off (pcphone config rich-text off).
    private View richBody(SessionDirectory.Message message) {
        if (!message.markdown || !VoiceService.richTextNow) {
            return null;
        }
        try {
            return new RichMessage(this, (shownSession == null ? "" : shownSession.id) + ":" + message.id).render(message.text);
        } catch (RuntimeException e) {
            AppLog.info("rich message shown as plain text: " + e);
            return null;
        }
    }

    // Into is the main chat or the open thread's slot; null when the busy thread is closed (its chip shows the dots).
    private void showTyping(boolean busy, LinearLayout into) {
        messagesScroll.removeCallbacks(refreshTask);
        if (typingPulse != null) {
            typingPulse.cancel();
            typingPulse = null;
        }
        if (!busy) {
            return;
        }
        if (into == null) {
            messagesScroll.postDelayed(refreshTask, BUSY_RECHECK_MS);
            return;
        }
        TextView dots = text("\u2022 \u2022 \u2022", 16, TEXT);
        dots.setPadding(dp(14), dp(10), dp(14), dp(10));
        dots.setContentDescription("Working");
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(CLAUDE_BUBBLE);
        shape.setCornerRadius(dp(16));
        dots.setBackground(shape);
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(0, dp(4), 0, dp(4));
        holder.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        into.addView(holder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        typingPulse = android.animation.ObjectAnimator.ofFloat(dots, "alpha", 1f, 0.3f);
        typingPulse.setDuration(700);
        typingPulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        typingPulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        typingPulse.start();
        messagesScroll.postDelayed(refreshTask, BUSY_RECHECK_MS);
    }

    private View sessionRow(SessionDirectory.Session session) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(12), dp(16), dp(12));
        if (viewedId == null ? session.selected : session.id.equals(viewedId)) {
            row.setBackgroundColor(Color.parseColor("#2A2A40"));
        }
        View led = dot(session.green ? GREEN : GREY);
        row.addView(led, new LinearLayout.LayoutParams(dp(10), dp(10)));
        if (session.selected) {
            LinearLayout icons = new LinearLayout(this);
            icons.setPadding(dp(4), 0, 0, 0);
            addStateIcons(icons, session.green);
            row.addView(icons);
        }
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(14), 0, 0, 0);
        labels.addView(text(session.name, 16, TEXT));
        CharSequence when = DateUtils.getRelativeTimeSpanString(session.lastSeenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        labels.addView(text(session.green ? "connected" : SessionDirectory.detached(session.id) ? "not linked, no Claude"
            : "offline, " + when, 12, HINT));
        row.addView(labels);
        row.setOnClickListener(view -> {
            if (session.green) {
                viewedId = null;
                send("select " + session.id);
            } else {
                viewedId = session.id;
                startForegroundService(new Intent(this, VoiceService.class)
                    .setAction(VoiceService.ACTION_PICK_OFFLINE)
                    .putExtra(VoiceService.EXTRA_SESSION_ID, session.id));
                refresh();
            }
            slideMenu(false);
        });
        row.setOnLongClickListener(view -> {
            showConversationActions(view, session);
            return true;
        });
        return row;
    }

    // Rename, Delete and Link are the user's only: the service takes them as intents, never as protocol commands.
    private void showConversationActions(View anchor, SessionDirectory.Session session) {
        PopupMenu actions = new PopupMenu(this, anchor);
        actions.getMenu().add(0, 1, 0, "Rename");
        actions.getMenu().add(0, 2, 1, session.green ? "Delete (only when offline)" : "Delete").setEnabled(!session.green);
        List<SessionDirectory.Session> tabs = linkableTabs(session);
        for (int i = 0; i < tabs.size(); i++) {
            actions.getMenu().add(0, 3 + i, 2 + i, "Link to " + tabs.get(i).name);
        }
        actions.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                askNewName(session);
            } else if (item.getItemId() == 2) {
                confirmDeleteConversation(session);
            } else {
                linkConversation(session, tabs.get(item.getItemId() - 3));
            }
            return true;
        });
        actions.show();
    }

    // A detached conversation (not the offline notes) can be linked to a connected tab that has taken no link yet.
    private List<SessionDirectory.Session> linkableTabs(SessionDirectory.Session session) {
        List<SessionDirectory.Session> tabs = new ArrayList<>();
        if (!session.id.startsWith(SessionDirectory.DETACHED_PREFIX)) {
            return tabs;
        }
        for (SessionDirectory.Session tab : VoiceService.sessionsNow) {
            if (tab.green && !tab.linked && !SessionDirectory.detached(tab.id)) {
                tabs.add(tab);
            }
        }
        return tabs;
    }

    private void linkConversation(SessionDirectory.Session session, SessionDirectory.Session tab) {
        new AlertDialog.Builder(this)
            .setTitle("Link to " + tab.name)
            .setMessage("From now on, what you write in " + session.name + " goes to " + tab.name
                + ". The earlier messages stay in the chat and are not sent.")
            .setPositiveButton("Link", (shown, button) -> {
                if (session.id.equals(viewedId)) {
                    viewedId = null;
                }
                startForegroundService(new Intent(this, VoiceService.class)
                    .setAction(VoiceService.ACTION_LINK_CONVERSATION)
                    .putExtra(VoiceService.EXTRA_SESSION_ID, session.id)
                    .putExtra(VoiceService.EXTRA_TAB_ID, tab.id));
                slideMenu(false);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void askNewName(SessionDirectory.Session session) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(session.name);
        field.setSelectAllOnFocus(true);
        field.setHint(session.automaticName);
        field.setTextColor(TEXT);
        field.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(SessionDirectory.MAX_NAME_LENGTH)});
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(20), dp(8), dp(20), 0);
        holder.addView(field);
        TextView note = text("Your name stays, also when the tab renames itself. Leave it empty for the automatic name.", 12, HINT);
        note.setPadding(0, dp(4), 0, 0);
        holder.addView(note);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
            .setTitle("Rename conversation")
            .setView(holder)
            .setPositiveButton("Save", (shown, button) -> renameConversation(session, field.getText().toString()))
            .setNegativeButton("Cancel", null);
        if (session.userNamed) {
            dialog.setNeutralButton("Automatic name", (shown, button) -> renameConversation(session, ""));
        }
        AlertDialog shown = dialog.show();
        field.requestFocus();
        shown.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void renameConversation(SessionDirectory.Session session, String name) {
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_RENAME_CONVERSATION)
            .putExtra(VoiceService.EXTRA_SESSION_ID, session.id)
            .putExtra(VoiceService.EXTRA_NAME, name));
    }

    private void confirmDeleteConversation(SessionDirectory.Session session) {
        int count = session.messages.size();
        new AlertDialog.Builder(this)
            .setTitle("Delete conversation")
            .setMessage("Delete conversation " + session.name + "? Its " + count + (count == 1 ? " message is" : " messages are")
                + " removed for good.")
            .setPositiveButton("Delete", (shown, button) -> {
                if (session.id.equals(viewedId)) {
                    viewedId = null;
                }
                startForegroundService(new Intent(this, VoiceService.class)
                    .setAction(VoiceService.ACTION_DELETE_CONVERSATION)
                    .putExtra(VoiceService.EXTRA_SESSION_ID, session.id));
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private TextView menuItem(String label, View.OnClickListener onClick) {
        TextView item = text(label, 16, TEXT);
        item.setPadding(dp(20), dp(14), dp(20), dp(14));
        item.setOnClickListener(onClick);
        return item;
    }

    private void slideMenu(boolean open) {
        menuOpen = open;
        scrim.setVisibility(View.VISIBLE);
        menu.animate().translationX(open ? 0 : -menuWidth).setDuration(SLIDE_MS).start();
        scrim.animate().alpha(open ? 0.5f : 0f).setDuration(SLIDE_MS).withEndAction(() -> {
            if (!menuOpen) {
                scrim.setVisibility(View.GONE);
            }
        }).start();
    }

    private void exitApp() {
        AppLog.info("conversation page: Exit");
        startService(new Intent(this, VoiceService.class).setAction(VoiceService.ACTION_STOP));
        finishAndRemoveTask();
    }

    // Always to the conversation shown, so a turn never lands in another tab; without a connected AI it is queued there.
    private void sendChat(long threadOf, String text) {
        startForegroundService(new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_SEND_TYPED)
            .putExtra(VoiceService.EXTRA_SESSION_ID, shownSession.id)
            .putExtra(VoiceService.EXTRA_THREAD, threadOf)
            .putExtra(VoiceService.EXTRA_TEXT, text));
    }

    private void send(String line) {
        Intent config = new Intent(this, VoiceService.class)
            .setAction(VoiceService.ACTION_CONFIG)
            .putExtra(VoiceService.EXTRA_CONFIG_LINE, line);
        startForegroundService(config);
    }

    private View dot(int color) {
        View dot = new View(this);
        setDotColor(dot, color);
        return dot;
    }

    private void setDotColor(View dot, int color) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        dot.setBackground(circle);
    }

    private TextView text(String value, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
