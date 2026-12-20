package local.pcphone;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

public class CameraModeActivity extends Activity {

    private static final int CAMERA_REQUEST = 2;
    static final String EXTRA_CAMERA = "camera";
    private static final long STATE_REFRESH_DELAY_MS = 600;

    private Switch cameraSwitch;
    private TextView status;
    private boolean updatingSwitch;

    @Override
    protected void onDestroy() {
        AppLog.info("camera screen closed");
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.info("camera screen opened");
        setContentView(buildScreen());
        applyRequestedState(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        applyRequestedState(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showState();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraService();
        } else {
            status.setText("Camera permission refused, so camera mode stays off");
        }
        showStateSoon();
    }

    // Provisional minimal screen: only the camera switch lives here, the other settings are not on it yet.
    private LinearLayout buildScreen() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setBackgroundColor(Color.parseColor("#14141F"));
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        column.setPadding(padding, padding * 2, padding, padding);
        column.addView(label("PC Phone", 24, Color.WHITE));
        cameraSwitch = new Switch(this);
        cameraSwitch.setText("Camera mode");
        cameraSwitch.setTextSize(18);
        cameraSwitch.setTextColor(Color.WHITE);
        cameraSwitch.setPadding(0, padding, 0, padding);
        cameraSwitch.setOnCheckedChangeListener(this::onSwitchChanged);
        column.addView(cameraSwitch);
        status = label("", 15, Color.parseColor("#C9C9E8"));
        column.addView(status);
        column.addView(label("The camera opens only when the AI asks for a photo. That photo stays in memory for 60 seconds and is never saved. Pictures you take with the camera button are saved in the app until you delete them in the settings.", 13, Color.parseColor("#8A8AA8")));
        return column;
    }

    private TextView label(String text, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setPadding(0, 12, 0, 12);
        return view;
    }

    private void applyRequestedState(Intent intent) {
        if (!intent.hasExtra(EXTRA_CAMERA)) {
            return;
        }
        if (intent.getBooleanExtra(EXTRA_CAMERA, false)) {
            turnCameraModeOn();
        } else {
            stopService(new Intent(this, CameraService.class));
        }
        intent.removeExtra(EXTRA_CAMERA);
        showStateSoon();
    }

    private void onSwitchChanged(CompoundButton button, boolean checked) {
        if (updatingSwitch) {
            return;
        }
        if (checked) {
            turnCameraModeOn();
        } else {
            stopService(new Intent(this, CameraService.class));
        }
        showStateSoon();
    }

    private void turnCameraModeOn() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraService();
        } else {
            requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA_REQUEST);
        }
    }

    private void startCameraService() {
        startForegroundService(new Intent(this, CameraService.class));
    }

    private void showStateSoon() {
        new Handler(Looper.getMainLooper()).postDelayed(this::showState, STATE_REFRESH_DELAY_MS);
    }

    private void showState() {
        boolean on = CameraService.modeOn();
        updatingSwitch = true;
        cameraSwitch.setChecked(on);
        updatingSwitch = false;
        status.setText(on ? "Camera mode is on. The AI can ask for a photo." : "Camera mode is off.");
    }
}
