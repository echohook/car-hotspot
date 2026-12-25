package com.hook.carhotspot;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Prefs {
    private static final String NAME = "car_hotspot";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_ADDRESS = "device_address";
    private static final String KEY_DEVICE_NAME = "device_name";
    private static final String KEY_LAST_EVENT = "last_event";
    private static final String KEY_HISTORY = "event_history";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context c) {
        return sp(c).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_ENABLED, v).apply();
    }

    static String deviceAddress(Context c) {
        return sp(c).getString(KEY_ADDRESS, null);
    }

    static String deviceName(Context c) {
        return sp(c).getString(KEY_DEVICE_NAME, null);
    }

    static void setDevice(Context c, String address, String name) {
        sp(c).edit().putString(KEY_ADDRESS, address).putString(KEY_DEVICE_NAME, name).apply();
    }

    static String lastEvent(Context c) {
        return sp(c).getString(KEY_LAST_EVENT, "尚無紀錄");
    }

    static String eventHistory(Context c) {
        return sp(c).getString(KEY_HISTORY, "");
    }

    static void log(Context c, String message) {
        String time = new SimpleDateFormat("MM/dd HH:mm:ss", Locale.TAIWAN).format(new Date());
        String line = time + "  " + message;
        Log.d("CarHotspot", line);
        String history = sp(c).getString(KEY_HISTORY, "");
        history = history.isEmpty() ? line : line + "\n" + history;
        String[] lines = history.split("\n");
        if (lines.length > 14) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 14; i++) {
                if (i > 0) sb.append("\n");
                sb.append(lines[i]);
            }
            history = sb.toString();
        }
        sp(c).edit().putString(KEY_LAST_EVENT, line)
                .putString(KEY_HISTORY, history).apply();
    }
}
