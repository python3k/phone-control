package local.pcphone;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

final class CarLinkCheck {

    static final String UNKNOWN = "unknown";

    private final BluetoothAdapter adapter;
    private volatile BluetoothHeadset headset;

    CarLinkCheck(Context context) {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) {
            return;
        }
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                headset = (BluetoothHeadset) proxy;
                AppLog.info("bluetooth headset service connected");
            }

            @Override
            public void onServiceDisconnected(int profile) {
                AppLog.info("bluetooth headset service disconnected");
                headset = null;
            }
        };
        try {
            adapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET);
        } catch (SecurityException e) {
            headset = null;
        }
    }

    String linkState(String address) {
        BluetoothHeadset current = headset;
        if (current == null || adapter == null || address == null || address.isEmpty()) {
            return UNKNOWN;
        }
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            int connection = current.getConnectionState(device);
            if (connection != BluetoothProfile.STATE_CONNECTED) {
                return "hands_free_disconnected";
            }
            boolean voiceChannel = current.isAudioConnected(device);
            return voiceChannel ? "voice_channel_open" : "voice_channel_closed";
        } catch (SecurityException | IllegalArgumentException e) {
            return UNKNOWN;
        }
    }

    void close() {
        BluetoothHeadset current = headset;
        if (current != null && adapter != null) {
            adapter.closeProfileProxy(BluetoothProfile.HEADSET, current);
        }
        headset = null;
    }
}
