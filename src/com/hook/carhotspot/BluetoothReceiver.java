package com.hook.carhotspot;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.provider.Settings;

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
            else {
                Prefs.log(context, "車輛已連線，但無障礙服務未啟用（已跳通知）");
                notifyAccessibilityOff(context);
            }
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

    private void notifyAccessibilityOff(Context context) {
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                "alerts", "上車熱點提醒", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(channel);
        Intent open = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(context, "alerts")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("上車熱點沒有啟動")
                .setContentText("無障礙服務被關掉了，點此重新啟用")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(1, n);
        } catch (SecurityException ignored) {
            // Notification permission not granted; log already recorded.
        }
    }
}
