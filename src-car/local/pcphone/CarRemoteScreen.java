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
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

final class CarRemoteScreen extends Screen implements DefaultLifecycleObserver {

    private static final int FALLBACK_ROW_LIMIT = 6;

    private final int firstRow;
    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            invalidate();
        }
    };

    CarRemoteScreen(CarContext carContext, int firstRow) {
        super(carContext);
        this.firstRow = firstRow;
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
        List<Row> rows = allRows();
        int limit = rowLimit();
        ItemList.Builder list = new ItemList.Builder();
        int end = rows.size() - firstRow > limit ? firstRow + limit - 1 : rows.size();
        for (Row row : rows.subList(firstRow, end)) {
            list.addItem(row);
        }
        if (end < rows.size()) {
            int next = end;
            list.addItem(new Row.Builder().setTitle("More").setBrowsable(true)
                .setOnClickListener(() -> getScreenManager().push(new CarRemoteScreen(getCarContext(), next))).build());
        }
        return new ListTemplate.Builder()
            .setTitle("PC Phone")
            .setHeaderAction(firstRow == 0 ? Action.APP_ICON : Action.BACK)
            .setSingleList(list.build())
            .build();
    }

    private List<Row> allRows() {
        List<Row> rows = new ArrayList<>();
        if (!RemoteControl.appRunning()) {
            rows.add(new Row.Builder().setTitle("Status").addText("PC Phone is not running: start it on the phone when parked").build());
            return rows;
        }
        rows.add(statusRow());
        rows.add(button("Mic", modeName(RemoteControl.micMode()), RemoteControl::cycleMicMode));
        rows.add(button("Talk now", RemoteControl.talkWindowOpen() ? "Listening for one phrase" : "Open the mic for one phrase", RemoteControl::talk));
        rows.add(button("Snapshot and ask", RemoteControl.cameraOn() ? "One picture, then ask about it" : "Camera off", RemoteControl::snapshotAndAsk));
        rows.add(button("Stop speaking", "", RemoteControl::stopSpeaking));
        rows.add(button("Vision", RemoteControl.cameraOn() ? VisionCycle.label(RemoteControl.visionOn(), RemoteControl.visionSeconds()) : "Camera off", RemoteControl::cycleVision));
        rows.add(toggle("Camera", RemoteControl.cameraOn(), RemoteControl::toggleCamera));
        rows.add(button("Voice", RemoteControl.voiceChoice().label, RemoteControl::cycleVoiceChoice));
        rows.add(button("Repeat last answer", "", RemoteControl::repeatLastAnswer));
        rows.add(toggle("Standby", RemoteControl.paused(), RemoteControl::toggleStandby));
        return rows;
    }

    private Row statusRow() {
        Row.Builder row = new Row.Builder().setTitle("Status").addText(RemoteControl.status());
        String heard = RemoteControl.lastPhrase();
        if (!heard.isEmpty()) {
            row.addText("Heard: " + heard);
        }
        return row.build();
    }

    private Row button(String title, String text, BooleanSupplier action) {
        Row.Builder row = new Row.Builder().setTitle(title).setOnClickListener(() -> run(action));
        if (!text.isEmpty()) {
            row.addText(text);
        }
        return row.build();
    }

    private Row toggle(String title, boolean on, BooleanSupplier action) {
        Toggle toggle = new Toggle.Builder(checked -> run(action)).setChecked(on).build();
        return new Row.Builder().setTitle(title).setToggle(toggle).build();
    }

    private void run(BooleanSupplier action) {
        if (!action.getAsBoolean()) {
            CarToast.makeText(getCarContext(), "PC Phone is not running", CarToast.LENGTH_SHORT).show();
        }
        invalidate();
    }

    private int rowLimit() {
        try {
            return getCarContext().getCarService(ConstraintManager.class).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
        } catch (RuntimeException olderHost) {
            return FALLBACK_ROW_LIMIT;
        }
    }

    private static String modeName(MicMode mode) {
        switch (mode) {
            case TALK:
                return "Talk: tap Talk now for each phrase";
            case OPEN:
                return "Open: always listening";
            default:
                return "Off";
        }
    }
}
