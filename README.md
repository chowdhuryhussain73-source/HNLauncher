# HN Launcher — Lightweight Android TV Gaming Console Launcher

A native Kotlin **Android TV Home Launcher** inspired by the PlayStation console home screen — built specifically for low-end Android TV Boxes such as **Amlogic S905W (2 GB RAM, 16 GB storage)**.

- **Target:** Android 9 (API 28)
- **Minimum:** Android 7.1 (API 25)
- **Compile SDK:** 35 (supports Android 11+ `<queries>` app visibility cleanly)
- **Dependencies:** Pure Android Framework + Kotlin stdlib (**zero heavy libraries, zero ads, zero analytics, zero background services**)

---

## Key Features

- **PlayStation-Inspired Console UI:** Deep black/charcoal gradient, electric blue accent highlights, large focusable tiles, clean typography, live clock & RAM/storage readout, 16:9 responsive scaling.
- **100% Real Installed App Discovery:**
  - Automatically discovers launchable apps (`LEANBACK_LAUNCHER` + `LAUNCHER`), deduplicated by package name.
  - Main Home row surfaces **YouTube**, **Google Play Store**, and **Settings** **only if actually installed**.
  - Never shows fake, hardcoded, or uninstalled apps.
  - Automatically refreshes when APKs are installed, updated, or removed (`PackageChangeReceiver` + resume refresh).
- **Application Library (`Apps` tab):** 5-column A–Z grid of every real installed launchable app.
- **Full Controller & Gamepad Support:**
  - D-pad Up / Down / Left / Right
  - **OK / Enter / Button A:** Launch app or open setting
  - **Hold OK / Menu / Button X:** Open quick options (**Launch**, **App Info**, **Uninstall**)
  - **L1 / R1:** Cycle between **Home / Apps / Settings** tabs
  - **Back / Button B:** Return to Home tab (keeps launcher alive)
  - **Home button:** Return to Home tab first tile
  - **Left Analog Stick & Hat Switch:** Deadzone + throttled directional focus navigation
- **System Settings (`Settings` tab):** Opens genuine Android system settings activities for Wi-Fi, Bluetooth, Display, Sound, Date & Time, Storage, Installed Apps, Default Launcher, plus a live **System Info** modal and honest non-root Power/Restart note.
- **Genuine Home Launcher Integration:** Implements `CATEGORY_HOME` + `CATEGORY_DEFAULT` + `LEANBACK_LAUNCHER` with `singleTask` launch mode (no root required).

---

## Built APKs

After building with Gradle:
- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`
- **Release APK:** `app/build/outputs/apk/release/app-release.apk` *(minified & resource-shrunk with R8)*

*(Note: By default, local release builds use the standard Android debug keystore so you can sideload and test immediately. To sign with your own keystore, set environment variables `HN_KEYSTORE_PATH`, `HN_KEYSTORE_PASSWORD`, `HN_KEY_ALIAS`, and `HN_KEY_PASSWORD` before running `assembleRelease`.)*

---

## Installation & Testing Instructions

### 1. Sideload via ADB (Recommended)
```powershell
adb connect <TV_BOX_IP>:5555
adb install -r app\build\outputs\apk\release\app-release.apk
```

### 2. Set HN Launcher as Default Home App
1. Press the **Home** button on your TV remote or controller.
2. When Android asks *"Select a Home app"*, choose **HN Launcher** → **Always**.
   *(Or open HN Launcher → **Settings** tab → **Default Launcher**.)*

### 3. Build from Source (Android Studio / CLI)
Open `D:\Github\HNLauncher` in **Android Studio**, or build via CLI:
```powershell
gradle assembleDebug assembleRelease
```

### 4. Testing Checklist
- [ ] Verify **Home** tab shows only actually installed apps (no fake icons).
- [ ] Test **D-pad**, **Analog Stick**, **OK / A**, **Back / B**, **L1 / R1**, and **Home** button.
- [ ] Hold **OK** (or press **Menu / X**) on any tile to verify **Launch / App Info / Uninstall**.
- [ ] Install or uninstall any small APK and verify HN Launcher updates automatically.
- [ ] Open each **Settings** tile (Wi-Fi, Bluetooth, Display, Sound, Date & Time, Storage, Apps, System Info).
- [ ] Reboot the TV box after setting HN Launcher as default and confirm it boots straight into HN Launcher.
