# ADB Watchdog (Android)

English | [简体中文](README_zh-CN.md)

On-device watchdog for **wireless ADB**. Recovery reacts to system events
(network changes and rewrites of `adb_wifi_enabled`) with a 30-second polling
fallback: it flips `Settings.Global.adb_wifi_enabled` back to 1 via the
**secure-settings** path, and falls back to an **AccessibilityService** driving
the Settings UI when that write is not honored.

## AI-made changes (please read)

- **All changes in this fork**, relative to
  [sumerchoudhary78/adb-watchdog](https://github.com/sumerchoudhary78/adb-watchdog),
  **were made by an AI coding assistant** at the request of the repository owner.
- **The AI only implements explicitly requested requirements**: it does not add
  features on its own, does not refactor beyond scope, and does not rename the
  package or change existing interfaces. Each round of changes is presented as a
  file list with a short rationale and committed only after human confirmation.
- APKs are built by GitHub Actions. The code has **not been security-audited**
  and is provided as-is; it touches system settings and ADB permissions — use at
  your own discretion.

### Version history (this fork)

| Version | Highlights |
|---|---|
| v0.2.0 | Wi-Fi pause, in-app language toggle, CI auto-release |
| v0.2.1 | Fix launch crash (missing `ACCESS_NETWORK_STATE`) |
| v0.2.2 | Tap-to-copy for the adb grant command |
| v0.2.3 | Show wireless ADB `IP:port` via mDNS discovery |
| v0.2.4 | Fix launch crash (missing `INTERNET`, required by NSD) |
| v0.2.5 | Notification channel fix + runtime notification permission; revive chain; heartbeat; restart after app update |
| v0.2.6 | Heal on app open; re-assert channel importance; 30 s poll, 10 min revive; "last auto-revive" row |
| v0.2.7 / v0.2.8 | Fixed signing with a committed keystore (superseded — that key became public) |
| v0.2.9 | Event-driven recovery (network callback + settings observer) |
| v0.3.0 ~ v0.3.3 | Conditional accessibility entry; "Wireless debugging settings" button; version in the title bar |
| v0.3.4 | Replace the exposed debug signing key with private release signing + certificate verification (same change as upstream PR #8) |
| v0.4.0 | Android 17 (adb Wi-Fi 2.0) support: verify the mDNS endpoint instead of trusting the flag; self-heal the half-started state (flag ON, no TLS port) with an automatic 0→1 reset; slower triggers with 60 s failure back-off; counters only after a verified recovery |

## Vision

Make wireless debugging reliable for people developing and testing on their own
Android phones. ADB Watchdog keeps recovery on the device, shows what it is
doing, and lets the phone owner choose when it runs. The project stays focused on
keeping wireless ADB available with clear permissions and inspectable source code.

## Privacy: what stays on your phone

**ADB Watchdog does not upload your personal data to us.** The current app has no
account system, analytics, advertising SDK, telemetry, or cloud backend.

- **Local processing:** checking the ADB setting and recovering it happen on the
  phone. The app does not request contacts, photos, camera, microphone, or location
  permissions.
- **Local storage:** app preferences hold the enabled state, language, polling
  interval, recovery/failure counts, and heartbeat/restart timestamps. Recovery
  diagnostics are written to Android's local logs; the app does not upload them.
- **Local network discovery:** the app uses Android's mDNS service to discover
  wireless-debugging endpoints on the current Wi-Fi network (to show the address
  and to verify a recovery actually started a TLS port). It only displays/
  accepts an endpoint when its address belongs to this phone. There is no
  developer-server upload endpoint in the app.
- **Clipboard:** tapping the grant command copies that command to the clipboard.
  The app does not read your existing clipboard contents.

These statements describe this repository's current app code. You can inspect
[network discovery](app/src/main/kotlin/com/luffy/adbwatchdog/EndpointProbe.kt),
[local preferences and recovery triggers](app/src/main/kotlin/com/luffy/adbwatchdog/WatchdogService.kt),
and the [declared permissions](app/src/main/AndroidManifest.xml).

## How it uses your phone

1. You enable the watchdog. It runs a foreground service with a status notification.
2. It watches Wi-Fi connectivity and the wireless-debugging setting, with a
   30-second polling fallback. Recovery pauses when Wi-Fi is disconnected.
3. If wireless debugging turns off, it tries to restore the setting using the
   permission you granted — and verifies the wireless-debugging TLS endpoint is
   actually advertised again (Android 17 only exposes a port once the system has
   really started the service). If that fails, the optional Accessibility
   fallback navigates the Settings UI.
4. While enabled, alarms try to restart the service if Android kills it; it can
   also restart after a reboot or app update. Swiping the app away can schedule
   a restart, so use the watchdog switch to stop it.

### Why these permissions are present

| Permission or capability | How the current app uses it |
|---|---|
| `WRITE_SECURE_SETTINGS` | Restore `adb_wifi_enabled`; granted explicitly through ADB. This is a powerful system-setting permission. |
| Optional Accessibility service | Read active-window UI elements and perform taps/swipes to find and enable wireless debugging in Settings. |
| `INTERNET` and `ACCESS_NETWORK_STATE` | Use Android's local mDNS discovery and check Wi-Fi connectivity. |
| Foreground service and notifications | Keep the watchdog running and show its status. |
| Boot receiver and alarms | Restart the enabled watchdog after boot, updates, or service termination. |
| Wake lock and battery-optimization exemption | Support recovery while the screen is off and reduce background termination. |

**Accessibility has broad access:** Android allows this service to inspect the
active window and perform gestures. During recovery it temporarily reads visible
UI text locally in memory for the recovery attempt; that text is not saved or
uploaded. It can wake the screen, dismiss a swipe-only lockscreen, navigate
Settings, and confirm a wireless-debugging prompt. It cannot unlock a PIN,
pattern, or password. See the
[Accessibility implementation](app/src/main/kotlin/com/luffy/adbwatchdog/WatchdogAccessibilityService.kt).

### Your control

Turn **Watchdog enabled** off to stop the service and cancel its restart alarm.
This does not turn wireless debugging off: disable it separately in Android
Settings when you want to end ADB access. While the watchdog is enabled, it can
undo a manual change that turns wireless debugging off.

You choose which computers to pair through Android's wireless-debugging controls.
This app does not pair computers or provide the maintainers with remote access.
You can disable its Accessibility service in Android Settings and revoke its
secure-settings permission with:

```sh
adb shell pm revoke com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
```

## Why two recovery paths

The primary path writes `Settings.Global.adb_wifi_enabled = 1` directly. It
requires `WRITE_SECURE_SETTINGS` which a normal app cannot request through
the runtime-permission dialog — it must be granted once via ADB:

```sh
adb shell pm grant com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
```

This persists across reboots. After that, recovery is instant and silent.

On some ColorOS builds the flag write is accepted but `AdbService` ignores it
(no observable side effect). The AccessibilityService is the fallback for that
case: it opens **Developer Options** via intent, finds the "Wireless debugging"
row, and toggles the switch. Slower (~3–5s), no permission grant needed, but
fragile against Settings UI changes.

## Download & install

Grab `adb-watchdog-latest.apk` from the [latest release](../../releases/latest).

- Release certificate SHA-256:
  `907a1ba795962796d3fe4f68a3590381700fd77a71523e4c8b58bab9ba44c854`.
  APKs already signed with this key can be updated in place.
- **Migration from any previous key, including the exposed fixed debug key:**
  uninstall the old app first (removes app data), install the new release, and
  grant the permission again. Future releases using this key can update in place.

## One-time setup

1. Install the APK, open the app, enable **Watchdog enabled**, allow notifications
2. Grant the permission once from a PC (USB ADB or any active ADB session):

   ```sh
   adb shell pm grant com.luffy.adbwatchdog android.permission.WRITE_SECURE_SETTINGS
   ```

3. Tap **Disable battery optimization** → "Don't optimize"
4. Tap **Test recovery now** — the panel should show `Wireless ADB: ON` and the
   recovery counter should tick up

> Without ADB: the app still works, but recovery relies on the accessibility
> service — enable **ADB Watchdog (UI fallback)** in Accessibility settings
> (recovery takes a few seconds).

## Keepalive checklist (Chinese ROMs)

**MagicOS (HONOR, tested on ELP-AN00 / Android 16–17)**

- Settings → Apps → App launch → ADB Watchdog → Manage manually: enable
  Auto-launch / Secondary launch / Run in background
- Settings → Notifications → ADB Watchdog → allow notifications, set the
  "watchdog status" channel to Default or higher
- Lock the app card in Recents
- Optional: Developer options → Quick settings developer tiles → enable
  "Wireless debugging" for a one-tap toggle in the shade

**ColorOS (OPPO/OnePlus/realme)**

- Settings → Battery → ADB Watchdog → Allow background activity / Auto-launch
- Phone Manager → Privacy permissions → Startup manager → allow

> Measured on MagicOS: the secure-settings path works; the notification stays
> visible; recovery after Wi-Fi changes takes 1–3 seconds.

## What it does NOT do

- It does not re-pair an ADB host; the port is randomized per session — use
  `adb mdns services` on the host to find it
- It does not unlock a PIN/pattern/password lockscreen
- It does not survive a factory reset (re-grant `WRITE_SECURE_SETTINGS`)
- **After a reboot, wireless debugging must be enabled once manually** (system
  design); the watchdog takes over from there
- It cannot deep-link into MagicOS's "Wireless debugging" page (not exposed by
  the OS; only Developer options can be opened)
- On Android 17 the system may require confirming "allow wireless debugging on
  this network" in Wireless debugging; the watchdog can only stop and notify
  (it cannot tap system dialogs)

## Build

Requires JDK 17 and Android SDK 34. Local debug builds use Android's generated
debug key:

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Release signing and migration

Release APKs are signed with a new private key supplied through GitHub Actions
secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`,
`ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. CI restores the keystore only in
its temporary directory, verifies the APK certificate against
`.github/android-signing-certificate.sha256`, rejects debuggable APKs, and
removes the temporary key. Never commit a keystore or its base64 encoding.

The previous debug signing key was publicly exposed and must never be reused.
Users of an APK signed with that key must uninstall it before installing the new
release (this removes app data), then re-grant `WRITE_SECURE_SETTINGS`. Changing
the key password or deleting the committed file does not repair the old key.

## File layout

```
app/src/main/
├── AndroidManifest.xml
├── kotlin/com/luffy/adbwatchdog/
│   ├── AdbWifiController.kt      # read/write the secure setting + recover flow
│   ├── EndpointProbe.kt          # mDNS check: is the ADB TLS port really advertised?
│   ├── WatchdogService.kt        # foreground service: event-driven + poll + heartbeat
│   ├── ReviveReceiver.kt         # 10-minute exact-alarm revive chain
│   ├── WatchdogAccessibilityService.kt  # optional UI fallback
│   ├── BootReceiver.kt           # restart on boot / after update
│   └── MainActivity.kt           # status panel + toggle + language + grant helper
└── res/
    ├── layout/activity_main.xml
    ├── values/{strings,themes}.xml        # English
    ├── values-zh/strings.xml              # Chinese
    └── xml/accessibility_service_config.xml
```
