# 上車熱點

極簡 Android App：手機藍牙連上你選的車輛時，自動開啟手機熱點；
藍牙斷開 60 秒後自動關閉。手機放口袋、全程不用觸碰或解鎖螢幕。

## 原理

- 監聽藍牙 ACL 連線／斷開與車載音訊（Headset/A2DP）連線事件，只認你選的那台車。
- 一般 App 沒有切換熱點的系統權限，所以用無障礙服務：短暫喚醒螢幕 →
  打開快速設定 → 點「行動熱點」磚 → 關閉面板 → 若原本鎖定則重新鎖上。
- 點磚前先確認熱點目前狀態（網路介面 + 磚的勾選狀態），已是目標狀態就不點，
  避免誤開／誤關。
- 斷開後等 60 秒才關；60 秒內重新連上車就取消關閉。

## 安裝與設定（一次）

1. 安裝 APK（側載，Play Protect 警告選「仍要安裝」）。
2. 若無障礙開關是灰的：設定 → 應用程式 → 上車熱點 → 右上 ⋮ →
   「允許受限制的設定」，再去啟用無障礙服務。
3. 打開 App：允許藍牙權限 → 選擇車輛藍牙裝置 → 開啟「啟用自動開關」→
   啟用無障礙服務。
4. 確認「行動熱點」磚在快速設定第一頁。
5. Tesla 車機 Wi-Fi 連上手機熱點後，勾選「行駛中保持連線」，
   否則打 D 檔車機會斷 Wi-Fi。
6. 先按 App 裡的「測試：切換一次熱點」驗證點磚流程，再上車實測。

## 已知限制

- 熱點磚不在快速設定第一頁時找不到磚，App 首頁「最近動作」會顯示原因。
- 若車輛藍牙的手機音訊被關閉，連線確認會慢約 15 秒（ACL 備援觸發）。
- 每次切換螢幕會在口袋裡短暫亮起幾秒，之後自動鎖回。

## v1.1 (2026-12-24)
- Fix: fresh car-connect event re-ensures hotspot on even if internal
  carConnected state was stuck (missed disconnect could block next trip).
- Disconnect profile check retries up to 6 times at 10s intervals.
- Event history: last 14 timestamped steps shown in app (connect event,
  toggle start with current state + lock state, tile found/state, result).
- Toggle watchdog resets in-progress flag after 25s.
- Quick Settings re-opened once mid-retry if tile not found.
- Hotspot interface detection requires IPv4 (avoids Wi-Fi Direct false +).
- Field report: one morning the hotspot did not auto-turn-on while manual
  test toggle and locked-screen tile tap both worked; stuck internal
  state was the leading theory, hence the re-confirm and logging above.

## 自行編譯

需要 JDK 17 與 Android SDK（platform 35、build-tools 35.0.0），
SDK 路徑用 `ANDROID_SDK_ROOT` 指定（預設 `~/workspace/tools/android-sdk`）。
簽名密碼不放在 repo 裡，編譯前設定：

```bash
export CAR_HOTSPOT_KEYSTORE_PASS='你的密碼'
bash build.sh
```

第一次編譯會在 `~/workspace/tools/` 產生簽名 keystore
（可用 `CAR_HOTSPOT_KEYSTORE` 改路徑）；之後更新安裝必須用同一把鑰匙簽名，
請自行備份 keystore 與密碼。

## v1.2 (2026-12-26)
- Field log showed the tile was found and "clicked" while locked, yet the
  hotspot stayed off, and interface-based state detection returned unknown
  on that device. First click is now a dispatched gesture tap (like a
  finger) instead of accessibility ACTION_CLICK, which can be a no-op on
  connectivity tiles while the keyguard is locked.
- After clicking, tile/interface state is polled for ~5s; a second click
  (ACTION_CLICK) happens only if the tile positively still shows the old
  state. No blind re-clicks that could toggle the hotspot back off.

## v1.3 (2026-12-26)
- Root cause of gesture taps doing nothing: accessibility config was
  missing `canPerformGestures="true"`, so dispatched gestures were dropped.
  Added. After updating, toggle the accessibility service off/on once so
  the new config takes effect.
- Click order by lock state: unlocked leads with ACTION_CLICK (proven),
  locked leads with gesture tap; second attempt uses the other method.
- Long-press the test button for a 10-second delayed toggle, to verify
  locked-screen behaviour without getting in the car.

## v1.4 (2026-12-26)
- Tile matching now scores candidates by size/checkable/clickable and
  ignores tiny matches: a status-bar hotspot icon (59x49px at the top of
  the screen) was being matched and tapped instead of the QS tile.
- Log shows candidate count, chosen tile label and bounds.

## v1.5 (2026-12-29)
- If the car connects while the accessibility service is disabled, post a
  high-importance notification (tap opens Accessibility settings) instead
  of only logging silently. Added POST_NOTIFICATIONS permission, requested
  on first launch. Cause of the 2026-12-28 service disable is unconfirmed.
- Dark status-bar icons on the white background (clock/battery were
  white-on-white and invisible).

## v1.6 (2026-12-29)
- Apply status-bar window insets as top padding; edge-to-edge layout had
  the title overlapping the clock/battery icons.
