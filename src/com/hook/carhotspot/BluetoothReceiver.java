package com.hook.carhotspot;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BluetoothReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        if (!Prefs.isEnabled(context)) return;

        String wanted = Prefs.deviceAddress(context);
        if (wanted == null) return;

        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (device == null) return;
        String address;
        try {
            address = device.getAddress();
        } catch (SecurityException e) {
            return;
        }
        if (!wanted.equals(address)) return;

        HotspotAccessibilityService service = HotspotAccessibilityService.instance;
        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            if (service != null) service.onCarAclConnected();
            else Prefs.log(context, "車輛已連線，但無障礙服務未啟用");
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            if (service != null) service.onCarAclDisconnected();
            else Prefs.log(context, "車輛已斷開，但無障礙服務未啟用");
        } else if (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                || BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (service == null) return;
            if (state == BluetoothProfile.STATE_CONNECTED) {
                service.onCarProfileConnected();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                service.onCarProfileDisconnected();
            }
        }
    }
}
