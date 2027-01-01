# <img src="graphics/logo.png" width="48px" alt="Native Alpha Logo" style="vertical-align: middle;"> Native Alpha

[![GitHub release](https://img.shields.io/github/v/release/JoestarLabs/NativeAlpha?color=blueviolet&style=flat)](https://github.com/JoestarLabs/NativeAlpha/releases)
[![CI](https://github.com/JoestarLabs/NativeAlpha/actions/workflows/ci.yml/badge.svg)](https://github.com/JoestarLabs/NativeAlpha/actions/workflows/ci.yml)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-28-blue?style=flat)](https://developer.android.com)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-35-green?style=flat)](https://developer.android.com)

**Native Alpha** turns any website into a distraction-free, borderless Android app powered by Android System WebView — with per-site privacy controls, ad blocking, custom shortcuts, and Material 3 design.

---

## Features

- **Borderless Full-Screen**: Native, distraction-free web browsing with customizable navigation gestures.
- **Granular Privacy & Permissions**: Configure JavaScript, cookies, location, camera, and microphone per web app.
- **Integrated Ad Blocking**: Flexible ad-blocking engine with support for custom filter lists.
- **Material 3 Design**: Clean, modern interface supporting dynamic system dark mode and edge-to-edge layouts.
- **Shortcuts & Custom Icons**: Add web apps to the home screen with high-resolution icon caching and SVG support.
- **Sandboxed Sessions**: Keep web app data and cookies isolated across distinct sandboxed containers.
- **Biometric Protection**: Lock sensitive web apps with fingerprint or lockscreen PIN authentication.
- **16 KB Page Alignment**: Native C++ adblock engine built with NDK r28c, fully aligned for Android 15+ 16 KB page size devices.
- **Lightweight & Transparent**: Zero background bloatware, telemetry, or analytics.

---

## Download

> [!IMPORTANT]
> **Migrating from upstream:** A new signing key prevents in-place upgrades. Export a backup via **Settings → Backup & Restore** in the old app, then restore it here after installing.

<p><a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/JoestarLabs/NativeAlpha/releases"><img src=".github/assets/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a></p>

Download the **Universal** or **ARM64** (`arm64-v8a`) APK from [GitHub Releases](https://github.com/JoestarLabs/NativeAlpha/releases), or use Obtainium for automatic updates.

<details><summary>Verify APK signature &amp; provenance</summary>

- **Package ID:** `com.cylonid.nativealpha` (`standard` release flavor; CI debug builds use `com.cylonid.nativealpha.debug`)
- **Signing Certificate (SHA-256):**
  ```text
  0A:F2:E4:EA:46:D5:1E:BC:DD:49:CE:8E:1C:CC:73:F6:AA:E8:C0:E1:58:BA:7F:73:4C:B6:8F:A0:A4:9A:DF:B7
  ```
- **Build Provenance:** View attestations at [GitHub Attestations](https://github.com/JoestarLabs/NativeAlpha/attestations) and verify a downloaded APK with:
  ```bash
  gh attestation verify NativeAlpha-*.apk --repo JoestarLabs/NativeAlpha
  ```

</details>

<details><summary>Beta releases &amp; CI debug builds</summary>

Betas share the same app ID and signing key, so you can upgrade in-place. Back up first via **Settings → Backup & Restore** (downgrading requires uninstalling).

- **Obtainium**: **Change App Options** → enable **Include prereleases**.
- **GitHub**: Download **Pre-release** APKs from [GitHub Releases](https://github.com/JoestarLabs/NativeAlpha/releases).
- **CI Debug Builds**: Side-by-side `_DEBUG-Native Alpha` APKs (`com.cylonid.nativealpha.debug`) are attached to [CI](https://github.com/JoestarLabs/NativeAlpha/actions/workflows/ci.yml) runs.

</details>

---

## Screenshots

<details>
<summary><b>Click to expand screenshots</b></summary>
<br>
<div align="center">
  <img src="graphics/screenshots/mainScreen.png" alt="Main Screen" width="230"/>
  <img src="graphics/screenshots/addWebApp.png" alt="Add Web App" width="230"/>
  <img src="graphics/screenshots/webAppSettings.png" alt="Web App Settings" width="230"/>
  <img src="graphics/screenshots/globalSettings.png" alt="Global Settings" width="230"/>
</div>
</details>

---

## FAQ

<details>
<summary><b>Why use Native Alpha over a mobile browser?</b></summary>
<br>
Standard mobile browsers typically only offer fullscreen shortcuts if a website explicitly supplies a Progressive Web App (PWA) manifest. Native Alpha gives <i>every</i> website a native, borderless container while allowing independent permissions, cache controls, and adblock configurations per site.
</details>

<details>
<summary><b>Does Native Alpha use its own browser engine?</b></summary>
<br>
No. Native Alpha runs on top of the built-in Android System WebView (Chromium). Keep your device's System WebView updated to benefit from the latest web standards, performance, and security fixes.
</details>

<details>
<summary><b>Can I maintain separate logins for the same site?</b></summary>
<br>
Yes. Native Alpha supports sandboxed containers that isolate cookies, storage, and sessions across different instances of the same service.
</details>

<details>
<summary><b>How are website icons retrieved?</b></summary>
<br>
Native Alpha probes the site's manifest, apple-touch-icon, and favicon tags (including SVG favicons) to find the highest available resolution. Custom icons can also be applied.
</details>

---

## Building from Source

<details><summary>Show prerequisites &amp; build commands</summary>

### Prerequisites
- Android SDK (API Level 37.2)
- Android NDK (r28+) & CMake (3.22.1+)
- JDK 25
- Gradle 9.9+ (included wrapper)

### Build Debug APK
```bash
./gradlew assembleStandardDebug
```

### Build Release APK
```bash
./gradlew assembleStandardRelease
```

### Run Formatting, Unit Tests & Lint
```bash
./gradlew spotlessCheck testStandardDebugUnitTest lintStandardDebug
```

### 16 KB Page Size Compatibility
Native Alpha compiles `:adblock-client` from source with CMake and NDK r28c using `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON` and `-Wl,-z,max-page-size=16384`. All 64-bit ELF binaries (`arm64-v8a` and `x86_64`) are 16 KB aligned for Android 15+.

</details>

---

## Upstream & Credits

- **Native Alpha**: Originally designed and built by [cylonid](https://github.com/cylonid) in [NativeAlphaForAndroid](https://github.com/cylonid/NativeAlphaForAndroid). This repository is a modernized continuation maintained under [JoestarLabs](https://github.com/JoestarLabs). We are deeply grateful to the original author for the foundational project and open-source work.
- **Adblock Engine (`:adblock-client`)**: Sourced from [Edsuns/AdblockAndroid](https://github.com/Edsuns/AdblockAndroid), adapting [Brave's ad-block](https://github.com/brave/ad-block) C++ engine and [DuckDuckGo Android](https://github.com/duckduckgo/Android) bindings for Android WebView.

---

## License

Native Alpha is Free and Open Source Software licensed under the [GNU General Public License v3.0](LICENSE).
