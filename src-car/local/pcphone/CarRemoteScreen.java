package local.pcphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

// Layout C4_CAMERA_EXPAND as a PaneTemplate: the host decides where the picture goes and how big it is, the header
// start may only be the app icon or back (so the robot sits with the wrench at the end), and folding or enlarging
// changes the rows, which a template refresh may not, so those layouts are pushed screens and back pops them.
final class CarRemoteScreen extends Screen implements DefaultLifecycleObserver {

    private static final int FALLBACK_PANE_ROWS = 4;

    private final RemoteLayout layout;
    private final CarGlyphs glyphs;
    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            invalidate();
        }
    };

    CarRemoteScreen(CarContext carContext, RemoteLayout layout, CarGlyphs glyphs) {
        super(carContext);
        this.layout = layout;
        this.glyphs = glyphs;
        getLifecycle().addObserver(this);
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        IntentFilter changes = new IntentFilter(VoiceService.ACTION_MODE_CHANGED);
        changes.addAction(VoiceService.ACTION_SESSIONS_CHANGED);
        changes.addAction(CameraFrames.ACTION_FRAME_TAKEN);
        getCarContext().registerReceiver(stateReceiver, changes, Context.RECEIVER_NOT_EXPORTED);
        invalidate();
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        getCarContext().unregisterReceiver(stateReceiver);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        Pane.Builder pane = new Pane.Builder();
        if (!RemoteControl.appRunning()) {
            pane.addRow(new Row.Builder().setTitle("PC Phone is not running").addText("Start it on the phone when parked").build());
            return new PaneTemplate.Builder(pane.build()).setHeader(header("PC Phone")).build();
        }
        pane.setImage(glyphs.picture(RemoteControl.lastPictureId(), RemoteControl.lastPicture()));
        List<Row> rows = rows();
        int limit = paneRowLimit();
        for (Row row : rows.subList(0, Math.min(limit, rows.size()))) {
            pane.addRow(row);
        }
        pane.addAction(button(GlyphView.Glyph.SNAPSHOT, "Snapshot + ask", RemoteControl::snapshotAndAsk, true));
        pane.addAction(button(GlyphView.Glyph.MICROPHONE, "Talk now", RemoteControl::talk, false));
        String heard = RemoteControl.lastPhrase();
        return new PaneTemplate.Builder(pane.build())
            .setHeader(header(heard.isEmpty() ? "Heard: nothing yet" : "Heard: " + heard))
            .build();
    }

    private Header header(String title) {
        RemoteActivity activity = RemoteControl.activity();
        Action robot = new Action.Builder()
            .setIcon(glyphs.robot(activity))
            .setOnClickListener(() -> CarToast.makeText(getCarContext(), activity.label, CarToast.LENGTH_SHORT).show())
            .build();
        Action wrench = new Action.Builder()
            .setIcon(glyphs.wrench(RemoteControl.diagnoseFixArmed()))
            .setOnClickListener(() -> run(RemoteControl::diagnose))
            .build();
        return new Header.Builder()
            .setStartHeaderAction(layout == RemoteLayout.UNFOLDED ? Action.APP_ICON : Action.BACK)
            .setTitle(title)
            .addEndHeaderAction(robot)
            .addEndHeaderAction(wrench)
            .build();
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        Row.Builder side = new Row.Builder().setTitle("Side panel");
        if (layout.canFold()) {
            side.addAction(navigation("Fold", () -> push(RemoteLayout.FOLDED)));
        }
        if (layout.canUnfold()) {
            side.addAction(navigation("Unfold", this::finish));
        }
        side.addAction(layout.canEnlarge() ? navigation("Enlarge", () -> push(RemoteLayout.ENLARGED)) : navigation("Shrink", this::finish));
        rows.add(side.build());
        Row.Builder answer = new Row.Builder().setTitle("Answer");
        Action.Builder stop = new Action.Builder().setIcon(glyphs.stop()).setOnClickListener(() -> run(RemoteControl::stopSpeaking));
        if (layout.labelsButtons()) {
            stop.setTitle("Stop");
        }
        answer.addAction(stop.build());
        if (layout.showsSettings()) {
            answer.addAction(text("Repeat", RemoteControl::repeatLastAnswer));
        }
        rows.add(answer.build());
        if (layout.showsSettings()) {
            rows.add(new Row.Builder().setTitle("Mic").addText(micText(RemoteControl.micMode()))
                .addAction(text(micLabel(RemoteControl.micMode()), RemoteControl::cycleMicMode)).build());
            rows.add(new Row.Builder().setTitle("Vision and voice")
                .addAction(text("Vision: " + VisionCycle.label(RemoteControl.visionOn(), RemoteControl.visionSeconds()), RemoteControl::cycleVision))
                .addAction(text("Voice: " + RemoteControl.voiceChoice().label, RemoteControl::cycleVoiceChoice))
                .build());
        }
        return rows;
    }

    private Action button(GlyphView.Glyph glyph, String title, BooleanSupplier work, boolean primary) {
        Action.Builder action = new Action.Builder().setIcon(glyphs.glyph(glyph)).setOnClickListener(() -> run(work));
        if (layout.labelsButtons()) {
            action.setTitle(title);
        }
        if (primary) {
            action.setFlags(Action.FLAG_PRIMARY);
        }
        return action.build();
    }

    private Action text(String title, BooleanSupplier work) {
        return new Action.Builder().setTitle(title).setOnClickListener(() -> run(work)).build();
    }

    private Action navigation(String title, Runnable move) {
        return new Action.Builder().setTitle(title).setOnClickListener(move::run).build();
    }

    private void push(RemoteLayout wanted) {
        getScreenManager().push(new CarRemoteScreen(getCarContext(), wanted, glyphs));
    }

    private void run(BooleanSupplier work) {
        if (!work.getAsBoolean()) {
            CarToast.makeText(getCarContext(), "PC Phone is not running", CarToast.LENGTH_SHORT).show();
        }
        invalidate();
    }

    private int paneRowLimit() {
        try {
            return getCarContext().getCarService(ConstraintManager.class).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PANE);
        } catch (RuntimeException olderHost) {
            return FALLBACK_PANE_ROWS;
        }
    }

    private static String micLabel(MicMode mode) {
        switch (mode) {
            case TALK:
                return "Mic: Talk";
            case OPEN:
                return "Mic: Open";
            default:
                return "Mic: Off";
        }
    }

    private static String micText(MicMode mode) {
        switch (mode) {
            case TALK:
                return "One phrase per Talk now";
            case OPEN:
                return "Always listening";
            default:
                return "Not listening";
        }
    }
}
