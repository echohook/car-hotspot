package com.hook.carhotspot;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private TextView statusView;
    private TextView lastEventView;
    private Button deviceButton;
    private Button accessibilityButton;
    private Switch enableSwitch;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // White app background needs dark status-bar icons, otherwise the
        // clock/battery at the very top are white-on-white and invisible.
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        java.util.List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), 1);
        }

        int pad = dp(24);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("上車熱點");
        title.setTextSize(30);
        title.setTextColor(Color.rgb(11, 61, 46));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("連上車輛藍牙自動開熱點，斷開 60 秒後自動關閉。");
        subtitle.setTextSize(15);
        subtitle.setTextColor(Color.DKGRAY);
        subtitle.setPadding(0, dp(6), 0, dp(24));
        root.addView(subtitle);

        statusView = new TextView(this);
        statusView.setTextSize(18);
        statusView.setPadding(0, 0, 0, dp(20));
        root.addView(statusView);

        deviceButton = new Button(this);
        deviceButton.setAllCaps(false);
        deviceButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickDevice();
            }
        });
        root.addView(deviceButton);

        enableSwitch = new Switch(this);
        enableSwitch.setText("啟用自動開關");
        enableSwitch.setTextSize(17);
        enableSwitch.setPadding(0, dp(20), 0, dp(20));
        enableSwitch.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Prefs.setEnabled(MainActivity.this, checked);
                        Prefs.log(MainActivity.this, checked ? "已啟用自動開關" : "已停用自動開關");
                        refresh();
                    }
                });
        root.addView(enableSwitch);

        accessibilityButton = new Button(this);
        accessibilityButton.setAllCaps(false);
        accessibilityButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        root.addView(accessibilityButton);

        Button testButton = new Button(this);
        testButton.setText("測試：切換一次熱點");
        testButton.setAllCaps(false);
        testButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HotspotAccessibilityService s = HotspotAccessibilityService.instance;
                if (s == null) {
                    Toast.makeText(MainActivity.this,
                            "請先啟用無障礙服務", Toast.LENGTH_SHORT).show();
                } else {
                    s.testToggle();
                }
            }
        });
        testButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                final HotspotAccessibilityService s =
                        HotspotAccessibilityService.instance;
                if (s == null) {
                    Toast.makeText(MainActivity.this,
                            "請先啟用無障礙服務", Toast.LENGTH_SHORT).show();
                    return true;
                }
                Toast.makeText(MainActivity.this,
                        "10 秒後切換熱點，請鎖定螢幕", Toast.LENGTH_LONG).show();
                Prefs.log(MainActivity.this, "延遲測試：10 秒後切換（請鎖定螢幕）");
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        s.testToggle();
                    }
                }, 10_000);
                return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        root.addView(testButton, lp);

        lastEventView = new TextView(this);
        lastEventView.setTextSize(13);
        lastEventView.setTextColor(Color.GRAY);
        lastEventView.setPadding(0, dp(24), 0, 0);
        root.addView(lastEventView);

        TextView note = new TextView(this);
        note.setText("設定一次就好：① 選你的車 ② 開啟用 ③ 啟用無障礙服務。"
                + "「行動熱點」磚請放在快速設定第一頁。長按測試按鈕可延遲 10 秒切換，方便鎖定螢幕驗證。（v1.6）");
        note.setTextSize(13);
        note.setTextColor(Color.GRAY);
        note.setPadding(0, dp(12), 0, 0);
        root.addView(note);

        // Edge-to-edge (targetSdk 35): push content below the status bar
        // so the title does not overlap the clock/battery icons.
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = insets.getInsets(WindowInsets.Type.systemBars()).top;
                v.setPadding(pad, pad + top, pad, pad);
                return insets;
            }
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresher);
    }

    private void refresh() {
        boolean serviceOn = HotspotAccessibilityService.instance != null
                || isAccessibilityEnabled();
        boolean enabled = Prefs.isEnabled(this);
        String deviceName = Prefs.deviceName(this);
        Boolean hotspot = HotspotState.isHotspotOn();

        String status;
        if (deviceName == null) status = "尚未選車輛";
        else if (!serviceOn) status = "無障礙服務未啟用";
        else if (!enabled) status = "待命中（未啟用）";
        else status = "待命中";
        if (hotspot != null) status += hotspot ? " · 熱點開啟中" : " · 熱點關閉";
        statusView.setText(status);

        deviceButton.setText(deviceName == null
                ? "選擇車輛藍牙裝置"
                : "車輛：" + deviceName + "（點此更換）");
        accessibilityButton.setText(serviceOn
                ? "無障礙服務：已啟用"
                : "啟用無障礙服務（必要）");
        if (enableSwitch.isChecked() != enabled) {
            enableSwitch.setChecked(enabled);
        }
        String history = Prefs.eventHistory(this);
        lastEventView.setText("最近動作（新到舊）：\n"
                + (history.isEmpty() ? Prefs.lastEvent(this) : history));
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.contains(getPackageName());
    }

    private void pickDevice() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            Toast.makeText(this, "請先允許藍牙權限", Toast.LENGTH_SHORT).show();
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            Toast.makeText(this, "這支手機沒有藍牙", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<BluetoothDevice> devices = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    devices.add(d);
                    String name = d.getName();
                    labels.add((name == null ? "未命名裝置" : name) + "\n" + d.getAddress());
                }
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "藍牙權限不足", Toast.LENGTH_SHORT).show();
            return;
        }
        if (devices.isEmpty()) {
            Toast.makeText(this, "沒有已配對的藍牙裝置，請先在系統設定配對車輛",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("選擇你的車")
                .setItems(labels.toArray(new CharSequence[0]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                BluetoothDevice d = devices.get(which);
                                String name;
                                try {
                                    name = d.getName();
                                } catch (SecurityException e) {
                                    name = null;
                                }
                                if (name == null) name = d.getAddress();
                                Prefs.setDevice(MainActivity.this, d.getAddress(), name);
                                Prefs.log(MainActivity.this, "已選車輛：" + name);
                                refresh();
                            }
                        })
                .show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
