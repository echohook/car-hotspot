package com.hook.carhotspot;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public class HotspotAccessibilityService extends AccessibilityService {
    static volatile HotspotAccessibilityService instance;

    private static final long OFF_DELAY_MS = 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean carConnected = false;
    private boolean connectCheckInProgress = false;
    private boolean toggleInProgress = false;
    private PowerManager.WakeLock screenWakeLock;
    private PowerManager.WakeLock partialWakeLock;
    private Runnable pendingOffRunnable;

    private interface BoolCallback {
        void onResult(boolean value);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Prefs.log(this, "無障礙服務已啟用，待命中");
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Polling during a toggle sequence is enough; nothing to do here.
    }

    @Override
    public void onInterrupt() {
    }

    // ---------- Bluetooth events ----------

    void onCarProfileConnected() {
        cancelPendingOff();
        if (carConnected) {
            // Fresh connect event while we still think the car is connected
            // (e.g. a missed disconnect): re-ensure the hotspot is on instead
            // of ignoring it, so a stuck state cannot block the next trip.
            Prefs.log(this, "車輛音訊連線事件，確認熱點開啟");
            toggleHotspot(true);
            return;
        }
        confirmConnect("車輛音訊已連線");
    }

    void onCarAclConnected() {
        cancelPendingOff();
        Prefs.log(this, "收到車輛藍牙連線事件");
        if (carConnected) {
            toggleHotspot(true);
            return;
        }
        if (connectCheckInProgress) return;
        connectCheckInProgress = true;
        attemptConnectCheck(0);
    }

    private void attemptConnectCheck(final int attempt) {
        checkProfileConnected(new BoolCallback() {
            @Override
            public void onResult(boolean connected) {
                if (carConnected) {
                    connectCheckInProgress = false;
                    return;
                }
                if (connected) {
                    confirmConnect("車輛音訊已連線");
                } else if (attempt < 5) {
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            attemptConnectCheck(attempt + 1);
                        }
                    }, 3000);
                } else {
                    // Classic Bluetooth ACL is up even if audio profiles never
                    // confirmed (e.g. phone-audio disabled for the car).
                    confirmConnect("車輛藍牙已連線");
                }
            }
        });
    }

    private void confirmConnect(String reason) {
        carConnected = true;
        connectCheckInProgress = false;
        Prefs.log(this, reason + "，開啟熱點");
        toggleHotspot(true);
    }

    void onCarProfileDisconnected() {
        scheduleDisconnectCheck();
    }

    void onCarAclDisconnected() {
        scheduleDisconnectCheck();
    }

    private int disconnectCheckAttempts = 0;

    private final Runnable disconnectCheckRunnable = new Runnable() {
        @Override
        public void run() {
            checkProfileConnected(new BoolCallback() {
                @Override
                public void onResult(boolean connected) {
                    if (connected) {
                        disconnectCheckAttempts++;
                        if (disconnectCheckAttempts <= 6) {
                            Prefs.log(HotspotAccessibilityService.this,
                                    "仍有車輛音訊連線，10 秒後再確認");
                            handler.postDelayed(disconnectCheckRunnable, 10_000);
                        } else {
                            Prefs.log(HotspotAccessibilityService.this,
                                    "車輛音訊仍連線，等待斷開事件");
                        }
                    } else {
                        handleDisconnected();
                    }
                }
            });
        }
    };

    private void scheduleDisconnectCheck() {
        disconnectCheckAttempts = 0;
        handler.removeCallbacks(disconnectCheckRunnable);
        handler.postDelayed(disconnectCheckRunnable, 2500);
    }

    private void handleDisconnected() {
        carConnected = false;
        connectCheckInProgress = false;
        if (pendingOffRunnable != null) return;
        Prefs.log(this, "車輛已斷開，60 秒後關閉熱點");
        acquirePartialWakeLock();
        pendingOffRunnable = new Runnable() {
            @Override
            public void run() {
                pendingOffRunnable = null;
                releasePartialWakeLock();
                if (carConnected) return;
                Boolean cur = HotspotState.isHotspotOn();
                if (cur != null && !cur) {
                    Prefs.log(HotspotAccessibilityService.this, "熱點已是關閉狀態，不動作");
                } else {
                    Prefs.log(HotspotAccessibilityService.this, "斷開滿 60 秒，關閉熱點");
                    toggleHotspot(false);
                }
            }
        };
        handler.postDelayed(pendingOffRunnable, OFF_DELAY_MS);
    }

    private void cancelPendingOff() {
        if (pendingOffRunnable != null) {
            handler.removeCallbacks(pendingOffRunnable);
            pendingOffRunnable = null;
            releasePartialWakeLock();
            Prefs.log(this, "車輛重新連線，取消關閉熱點");
        }
    }

    // ---------- Profile check ----------

    private void checkProfileConnected(final BoolCallback cb) {
        final String wanted = Prefs.deviceAddress(this);
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        final BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || wanted == null) {
            cb.onResult(false);
            return;
        }
        checkOneProfile(adapter, BluetoothProfile.HEADSET, wanted, new BoolCallback() {
            @Override
            public void onResult(boolean headset) {
                if (headset) {
                    cb.onResult(true);
                } else {
                    checkOneProfile(adapter, BluetoothProfile.A2DP, wanted, cb);
                }
            }
        });
    }

    private void checkOneProfile(final BluetoothAdapter adapter, final int profile,
                                 final String wanted, final BoolCallback cb) {
        final boolean[] done = {false};
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int p, BluetoothProfile proxy) {
                boolean found = false;
                try {
                    List<BluetoothDevice> devices = proxy.getConnectedDevices();
                    if (devices != null) {
                        for (BluetoothDevice d : devices) {
                            if (wanted.equals(d.getAddress())) {
                                found = true;
                                break;
                            }
                        }
                    }
                } catch (SecurityException ignored) {
                }
                try {
                    adapter.closeProfileProxy(profile, proxy);
                } catch (Exception ignored) {
                }
                if (!done[0]) {
                    done[0] = true;
                    cb.onResult(found);
                }
            }

            @Override
            public void onServiceDisconnected(int p) {
                if (!done[0]) {
                    done[0] = true;
                    cb.onResult(false);
                }
            }
        };
        boolean ok;
        try {
            ok = adapter.getProfileProxy(this, listener, profile);
        } catch (SecurityException e) {
            ok = false;
        }
        if (!ok && !done[0]) {
            done[0] = true;
            cb.onResult(false);
        }
    }

    // ---------- Hotspot toggle via Quick Settings tile ----------

    void testToggle() {
        Boolean cur = HotspotState.isHotspotOn();
        boolean desired = cur == null || !cur;
        Prefs.log(this, "手動測試：" + (desired ? "開啟" : "關閉") + "熱點");
        toggleHotspot(desired);
    }

    private void toggleHotspot(final boolean desiredOn) {
        if (toggleInProgress) {
            Prefs.log(this, "熱點切換進行中，忽略重複觸發");
            return;
        }
        Boolean cur = HotspotState.isHotspotOn();
        if (cur != null && cur == desiredOn) {
            Prefs.log(this, "熱點已是" + (desiredOn ? "開啟" : "關閉") + "狀態，不動作");
            return;
        }
        toggleInProgress = true;
        handler.removeCallbacks(toggleWatchdog);
        handler.postDelayed(toggleWatchdog, 25_000);
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        final boolean wasLocked = km != null && km.isKeyguardLocked();
        Prefs.log(this, "準備" + (desiredOn ? "開啟" : "關閉") + "熱點（目前："
                + (cur == null ? "未知" : cur ? "開啟" : "關閉")
                + "，螢幕" + (wasLocked ? "鎖定" : "未鎖定") + "）");
        acquireScreenWakeLock();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        attemptFindTile(desiredOn, wasLocked, 10, 0);
                    }
                }, 800);
            }
        }, 700);
    }

    private void attemptFindTile(final boolean desiredOn, final boolean wasLocked,
                                 final int retriesLeft, final int clicks) {
        AccessibilityNodeInfo tile = findHotspotTile();
        if (tile == null) {
            if (retriesLeft == 5) {
                // Screen wake-up may have lagged; open Quick Settings again.
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
            }
            if (retriesLeft > 0) {
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        attemptFindTile(desiredOn, wasLocked, retriesLeft - 1, clicks);
                    }
                }, 700);
            } else {
                finishToggle(wasLocked, clicks > 0
                        ? "已點熱點磚，但無法確認狀態"
                        : "找不到熱點磚，請確認它在快速設定第一頁");
            }
            return;
        }
        Boolean tileState = tileState(tile);
        if (clicks == 0) {
            Prefs.log(this, "找到熱點磚，磚狀態："
                    + (tileState == null ? "未知" : tileState ? "開啟" : "關閉"));
        }
        if (tileState != null && tileState == desiredOn) {
            finishToggle(wasLocked, desiredOn ? "熱點已開啟" : "熱點已關閉");
            return;
        }
        if (clicks >= 2) {
            finishToggle(wasLocked, "點了兩次熱點磚仍未"
                    + (desiredOn ? "開啟" : "關閉") + "，請手動確認");
            return;
        }
        // Unlocked: ACTION_CLICK is proven to work. Locked: it can be a
        // no-op on connectivity tiles, so lead with a gesture tap (like a
        // finger). Second attempt uses the other method, and only if the
        // tile positively still shows the old state after polling.
        boolean useGesture = wasLocked ? clicks == 0 : clicks > 0;
        boolean clicked = clickNode(tile, useGesture);
        Prefs.log(this, "已" + (useGesture ? "觸控點按" : "無障礙點擊") + "熱點磚"
                + (clicked ? "" : "（送出失敗）"));
        if (!clicked) {
            // Try the other method once before giving up.
            if (clicks == 0) {
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        attemptFindTile(desiredOn, wasLocked, 3, 1);
                    }
                }, 600);
            } else {
                finishToggle(wasLocked, "熱點磚點擊失敗");
            }
            return;
        }
        verifyAfterClick(desiredOn, wasLocked, clicks + 1, 6, false);
    }

    /**
     * Poll tile/interface state for up to ~4.8s after a click. Only re-click
     * when the tile positively still shows the pre-click state; if the panel
     * closed or state is unreadable, reopen Quick Settings once to look,
     * and never click blind (that could toggle the hotspot back off).
     */
    private void verifyAfterClick(final boolean desiredOn, final boolean wasLocked,
                                  final int clicks, final int pollsLeft,
                                  final boolean reopened) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                Boolean now = HotspotState.isHotspotOn();
                if (now != null && now == desiredOn) {
                    finishToggle(wasLocked, desiredOn ? "熱點已開啟" : "熱點已關閉");
                    return;
                }
                AccessibilityNodeInfo tile = findHotspotTile();
                Boolean ts = tile == null ? null : tileState(tile);
                if (ts != null && ts == desiredOn) {
                    finishToggle(wasLocked, desiredOn ? "熱點已開啟" : "熱點已關閉");
                    return;
                }
                if (pollsLeft > 0) {
                    verifyAfterClick(desiredOn, wasLocked, clicks,
                            pollsLeft - 1, reopened);
                    return;
                }
                if (tile == null && !reopened) {
                    performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
                    verifyAfterClick(desiredOn, wasLocked, clicks, 3, true);
                    return;
                }
                if (ts != null && ts != desiredOn && clicks < 2) {
                    Prefs.log(HotspotAccessibilityService.this,
                            "磚狀態未變，換一種方式再點一次");
                    attemptFindTile(desiredOn, wasLocked, 3, clicks);
                    return;
                }
                finishToggle(wasLocked, "已點熱點磚，但無法確認狀態");
            }
        }, 800);
    }

    private final Runnable toggleWatchdog = new Runnable() {
        @Override
        public void run() {
            if (toggleInProgress) {
                toggleInProgress = false;
                releaseScreenWakeLock();
                Prefs.log(HotspotAccessibilityService.this, "切換逾時，已重置狀態");
            }
        }
    };

    private void finishToggle(final boolean wasLocked, String message) {
        handler.removeCallbacks(toggleWatchdog);
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        Prefs.log(this, message);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (wasLocked) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
                }
                releaseScreenWakeLock();
                toggleInProgress = false;
            }
        }, 500);
    }

    private AccessibilityNodeInfo findHotspotTile() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        List<AccessibilityNodeInfo> matches = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo node = queue.poll();
            if (node == null) continue;
            String text = node.getText() == null ? "" : node.getText().toString();
            String desc = node.getContentDescription() == null
                    ? "" : node.getContentDescription().toString();
            String both = text + " " + desc;
            if (both.contains("熱點") || both.toLowerCase().contains("hotspot")) {
                matches.add(node);
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        // Score candidates: a real Quick Settings tile is a large checkable
        // clickable area. Small matches near the top are status-bar icons
        // (e.g. the hotspot indicator) and must never be tapped.
        AccessibilityNodeInfo best = null;
        long bestScore = -1;
        for (AccessibilityNodeInfo m : matches) {
            AccessibilityNodeInfo target = clickableAncestor(m);
            AccessibilityNodeInfo scored = target != null ? target : m;
            Rect b = new Rect();
            scored.getBoundsInScreen(b);
            if (b.width() < 80 || b.height() < 60) continue;
            long score = (long) b.width() * b.height();
            if (scored.isCheckable()) score += 10_000_000L;
            if (target != null) score += 1_000_000L;
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        if (best != null) {
            AccessibilityNodeInfo target = clickableAncestor(best);
            Rect b = new Rect();
            (target != null ? target : best).getBoundsInScreen(b);
            String desc = best.getContentDescription() == null
                    ? "" : best.getContentDescription().toString();
            String text = best.getText() == null ? "" : best.getText().toString();
            Prefs.log(this, "磚候選 " + matches.size() + " 個，選「"
                    + (text.isEmpty() ? desc : text) + "」範圍 "
                    + b.left + "," + b.top + "-" + b.right + "," + b.bottom);
        }
        return best;
    }

    private AccessibilityNodeInfo clickableAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable()) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    private Boolean tileState(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isCheckable()) return cur.isChecked();
            String desc = cur.getContentDescription() == null
                    ? "" : cur.getContentDescription().toString();
            String text = cur.getText() == null ? "" : cur.getText().toString();
            String both = text + " " + desc;
            if (both.contains("已開啟") || both.contains(", On") || both.contains(",On")) {
                return Boolean.TRUE;
            }
            if (both.contains("已關閉") || both.contains(", Off") || both.contains(",Off")) {
                return Boolean.FALSE;
            }
            cur = cur.getParent();
        }
        return null;
    }

    private boolean clickNode(AccessibilityNodeInfo node, boolean useGesture) {
        AccessibilityNodeInfo target = clickableAncestor(node);
        if (!useGesture) {
            return target != null
                    && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        Rect bounds = new Rect();
        (target != null ? target : node).getBoundsInScreen(bounds);
        Prefs.log(this, "熱點磚範圍 " + bounds.left + "," + bounds.top
                + "-" + bounds.right + "," + bounds.bottom);
        if (bounds.isEmpty()) return false;
        Path path = new Path();
        path.moveTo(bounds.centerX(), bounds.centerY());
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 90))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    // ---------- Wake locks ----------

    @SuppressWarnings("deprecation")
    private void acquireScreenWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        if (screenWakeLock == null) {
            screenWakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE,
                    "CarHotspot:toggle");
            screenWakeLock.setReferenceCounted(false);
        }
        screenWakeLock.acquire(20_000L);
    }

    private void releaseScreenWakeLock() {
        if (screenWakeLock != null && screenWakeLock.isHeld()) {
            screenWakeLock.release();
        }
    }

    private void acquirePartialWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        if (partialWakeLock == null) {
            partialWakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "CarHotspot:offDelay");
            partialWakeLock.setReferenceCounted(false);
        }
        partialWakeLock.acquire(OFF_DELAY_MS + 15_000L);
    }

    private void releasePartialWakeLock() {
        if (partialWakeLock != null && partialWakeLock.isHeld()) {
            partialWakeLock.release();
        }
    }
}
