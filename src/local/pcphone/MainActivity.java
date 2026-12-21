package local.pcphone;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;

import java.io.IOException;

public class MainActivity extends Activity {

    private static final int MICROPHONE_REQUEST = 1;

    @Override
    protected void onDestroy() {
        AppLog.info("start screen closed");
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.info("start screen opened");
        storeTokenFromLaunchIntent();
        enableAccessibilityService();
        boolean microphoneGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (microphoneGranted) {
            startVoiceService();
            showConversationsWhenOpenedFromTheIcon();
            finish();
            return;
        }
        requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_CONNECT}, MICROPHONE_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        boolean microphoneGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (microphoneGranted) {
            startVoiceService();
            showConversationsWhenOpenedFromTheIcon();
        }
        finish();
    }

    private void storeTokenFromLaunchIntent() {
        String token = getIntent().getStringExtra("token");
        if (token == null) {
            return;
        }
        try {
            new AccessToken(this).storeIfMissing(token);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void enableAccessibilityService() {
        String service = new ComponentName(this, KeyService.class).flattenToString();
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled != null && enabled.contains(service)) {
            return;
        }
        String updated = enabled == null || enabled.isEmpty() ? service : enabled + ":" + service;
        try {
            Settings.Secure.putString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated);
            Settings.Secure.putInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (SecurityException e) {
            return;
        }
    }

    private void showConversationsWhenOpenedFromTheIcon() {
        if (getIntent().hasCategory(Intent.CATEGORY_LAUNCHER)) {
            startActivity(new Intent(this, ConversationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private void startVoiceService() {
        Intent intent = new Intent(this, VoiceService.class);
        startForegroundService(intent);
    }
}
