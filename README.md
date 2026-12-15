[🇬🇧 English](README.md) | [🇹🇷 Türkçe](README.tr.md)

# TouchGuard

![Version](https://img.shields.io/badge/version-v1.4.1-amber)
![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030%2B)-green)
![Wear OS](https://img.shields.io/badge/Wear%20OS-3.0%2B%20(API%2030%2B)-blue)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1.20-purple)

**TouchGuard** is an Android + Wear OS companion app that lets you remotely lock and protect the touchscreen of an Android phone or tablet directly from your smartwatch. It prevents accidental touches while watching videos, locks down the screen with an optional black curtain overlay, guards against app-switching escapes, and works over both the Wear OS Data Layer and direct Bluetooth Low Energy (BLE).

---

## Key Features

- **Remote Touch Lock (Freeze Mode):** Places a transparent, full-screen `TYPE_ACCESSIBILITY_OVERLAY` over the active app to absorb all touch input — ideal for watching videos without accidental taps or handing your device to someone else without letting them navigate away.
- **Blackout Curtain:** Covers the entire screen with a pure black overlay and lowers screen brightness to minimum (`0.01f`) while keeping the underlying app running.
- **Remote Screen Lock:** Instantly locks the device screen from your watch via `GLOBAL_ACTION_LOCK_SCREEN`.
- **Escape Protection:** Intercepts `BACK`, `HOME`, and `APP_SWITCH` hardware/navigation keys while locked, and monitors window state changes. If switching to another app, Recents/Overview, Notification Shade, or Quick Settings is detected, TouchGuard automatically locks the device screen and resets the guard state.
- **Hardware Volume Shortcuts & Emergency Unlock:**
  - **Freeze:** Press `Volume Up + Volume Down` simultaneously (1st press).
  - **Blackout Curtain:** Press `Volume Up + Volume Down` simultaneously again while frozen (2nd press).
  - **Emergency Unlock:** Press `Volume Down` **5× within 2.5 seconds** to unlock immediately if your watch isn't nearby.
- **Dual Connectivity (`TEL` / `TAB`):**
  - **Phone Mode (`TEL`):** Uses the Google Play Services **Wearable Data Layer** (`MessageClient`) for fast, low-overhead sync over the standard watch-phone Bluetooth link (no Wi-Fi required).
  - **Tablet Mode (`TAB`):** Uses a direct **BLE GATT Server/Client** (`TouchGuardBleServer` / `WatchBleGuardClient`) so your watch can also control an Android tablet or secondary device that isn't paired via the Wear OS companion app.
- **Wear OS Tile:** Includes `TouchGuardTileService` for quick one-tap **Freeze / Unlock** and **Lock Screen** actions directly from the watch tile carousel.
- **Keyguard Aware:** Preserves lock state across screen-off/screen-on cycles and waits until the keyguard is unlocked before re-attaching the touch overlay.

---

## Project Structure

```text
touch-guard/
├── mobile/   # Android phone & tablet app (AccessibilityService, BLE GATT Server, Wear Listener, Compose UI)
├── wear/     # Wear OS watch app (Wear Compose UI, TileService, Data Layer & BLE Client)
└── gradle/   # Version catalog (libs.versions.toml) & Gradle wrapper
```

| Module | Application ID | Min SDK | Target / Compile SDK | Version |
| :--- | :--- | :--- | :--- | :--- |
| `:mobile` | `com.touchguard.app` | 30 (Android 11) | 36 | `1.4.1` (`versionCode = 7`) |
| `:wear` | `com.touchguard.app` | 30 (Wear OS 3.0) | 36 | `1.4.1` (`versionCode = 7`) |

---

## Requirements

### Devices
- **Phone / Tablet:** Android 11 (API 30) or higher with Bluetooth enabled.
- **Smartwatch:** Wear OS 3.0 (API 30) or higher.

### Build Environment
- **JDK:** 17
- **Android SDK:** Compile SDK 36 (configured via `ANDROID_HOME` or `local.properties`)
- **Gradle / Toolchain:** Gradle `9.7.1` (wrapper included), Android Gradle Plugin `9.3.0`, Kotlin `2.1.20`

---

## Build & Installation from Scratch

### 1. Configure Android SDK
Ensure `local.properties` in the repository root points to your local Android SDK installation (or set `ANDROID_HOME`):

```properties
sdk.dir=/path/to/Android/Sdk
```

### 2. Build Release APKs
Run the Gradle wrapper from the project root:

```bash
./gradlew assembleRelease
```

> **Note:** By default in `build.gradle.kts`, `release` builds use the debug signing config for quick local sideloading. Replace `signingConfig` with your own release keystore before public distribution.

Generated APKs will be located at:
- **Phone / Tablet:** `mobile/build/outputs/apk/release/mobile-release.apk`
- **Wear OS Watch:** `wear/build/outputs/apk/release/wear-release.apk`

### 3. Install via ADB

**Phone or Tablet (USB or Wireless ADB):**
```bash
adb install -r mobile/build/outputs/apk/release/mobile-release.apk
```

**Wear OS Watch (Wireless Debugging):**
1. On the watch, enable **Developer Options** → **ADB Debugging** → **Wireless Debugging**.
2. Pair and connect from your computer:
   ```bash
   adb pair <watch-ip>:<pair-port>
   adb connect <watch-ip>:<connect-port>
   ```
3. Install the Wear APK:
   ```bash
   adb -s <watch-ip>:<connect-port> install -r wear/build/outputs/apk/release/wear-release.apk
   ```

---

## Accessibility Service & Permissions Setup

### On the Android Phone / Tablet (`:mobile`)
1. Open **TouchGuard** and tap **Open Accessibility Settings** (*Erişilebilirlik Ayarlarını Aç*).
2. Enable **TouchGuard** under *Installed Apps / Downloaded Services*.
   - **Android 13+ Restricted Settings:** If the toggle is blocked when sideloaded, open **System Settings → Apps → TouchGuard → ⋮ (top-right menu) → Allow restricted settings**, then return to Accessibility settings and enable the service.
3. **Disable Battery Optimization:** Tap **Remove Battery Restriction** (*Pil Kısıtlamasını Kaldır*) (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) so OEM background task killers do not put the Accessibility/BLE service to sleep.
4. **Bluetooth Permissions (Android 12+):** Grant `BLUETOOTH_ADVERTISE` and `BLUETOOTH_CONNECT` when prompted so the device can advertise as a BLE GATT server for Tablet mode (`TAB`).

### On the Wear OS Watch (`:wear`)
- **Phone Mode (`TEL`):** Works immediately over the paired Wear OS Data Layer (`com.google.android.gms:play-services-wearable`).
- **Tablet Mode (`TAB`):** Grant Nearby Devices (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`) — or Location (`ACCESS_FINE_LOCATION`) on Wear OS / Android 11 (API 30) — when switching to the `TAB` target.
- **Optional Tile:** Swipe to add the **TouchGuard** tile to your watch's tile carousel for one-tap Freeze/Unlock and Screen Lock.

---

## Declared Permissions Summary

- **`:mobile`:** `VIBRATE`, `INTERNET`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` (`BLUETOOTH` / `BLUETOOTH_ADMIN` on API ≤ 30), `BIND_ACCESSIBILITY_SERVICE`.
- **`:wear`:** `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT` (`BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION` on API ≤ 30).

---

## Release

- **Current Version:** `v1.4.1` (`versionCode = 7`)
