# Development

How to build, test, benchmark, and sign Kettu for Android. What the app does is in the [README](../README.md). Commands run from the repository's root.

## Modules

- `:kettu-kit`: Pure Kotlin JVM core library implementing Noise_IK / IKpsk1 encryption (`BouncyCastle`), direct TCP (2-byte length header) + WebSocket relay + self-hosted pinned relay (`OkHttp`), multi-region RTT discovery, pairing codes (`v1`–`v3`), same-account discovery, end-to-end push decryption, incremental `ThreadState` patches, full RPC clients (`HostClient`, `TerminalClient`, `MobileDeviceClient`), offline `DeviceCache`, and 18-language syntax highlighting. Verified against all shared protocol test vectors.
- `:app`: Native Jetpack Compose + Material 3 UI (`sh.kettu.android`, `minSdk = 26`, `targetSdk = 36`) covering Welcome onboarding, Home session tree & Needs You inline approvals, streaming Session view with desktop-style Model Picker & request cards, Bots tab & workbench, Workflow Tasks (Timeline + interactive Flowchart canvas), Files / Changes / VT100 Terminal / Remote Devices / Board / Sub-sessions / Model Requests panels, sandboxed Artifacts gallery & viewer (`page-runtime.js`), in-session GenUI renderer, Routines, Usage & Plan Limits charts/heatmap, Computers / Live Load / CameraX+ZXing QR pairing, Marketplace, You & Settings (6 app icons, instant EN/ZH switching, 7 text sizes, biometric lock), Share target, Notifications + Live Updates, and Jetpack Glance widgets.
- `:macrobenchmark`: Macrobenchmarks of startup and of a long session, and the generator of the app's Baseline Profile and Startup Profile ([docs/performance.md](./performance.md)).

## Building & Testing

With JDK 17 (`JAVA_HOME`) and the Android SDK (`ANDROID_HOME`):

```sh
./gradlew :kettu-kit:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

Launch with the built-in offline demo host (Debug builds only):

```sh
adb shell am start -n sh.kettu.android/.launcher.DefaultIcon --ez kettu_demo true
```

## Regenerating Shared Assets

With sibling checkouts of [`KettuAI/Kettu`](https://github.com/KettuAI/Kettu) and [`KettuAI/ios`](https://github.com/KettuAI/ios) next to this repository:

```sh
node tools/icons/generate.mjs
node tools/agent-marks/generate.mjs
node tools/l10n/generate.mjs
node tools/page-runtime/generate.mjs
```

The texts come from the iOS commit in `tools/l10n/ios-commit` and from `tools/l10n/android-*.json`. A text only Android has goes into `android-zh-Hans.json`. A key iOS has too uses the iOS text; `android-overrides.json` is for one that names something only Android has, and a word that means something else on Android gets a key of its own, with its English in `android-en.json`. To take newer iOS texts, put a newer commit into `ios-commit` and run the script again. CI runs it with `--check` and refuses a `KettuStrings.kt` that was edited by hand.

## Texts with a Count

Pass the count to `KettuStrings.tf`, and give a text that reads differently for one its form in `app/src/main/kotlin/sh/kettu/android/app/CountForms.kt`. CI refuses a text without one, and a count put into a text by hand:

```sh
node tools/l10n/check-counts.mjs
```

## A Computer's Times

The times a computer sends are its own clock's, which may be minutes off the phone's. `HostUiState.clockOffsetMs` is the difference, read from session snapshots. Read such a time with `phoneTime()` before it is compared with now, or compare it with `hostNow()`. A request to confirm a device says how long it has left instead (`DiscoveryConfirm.endsAt`).

## Terminals

[terminals.md](./terminals.md) has the rule for joining a terminal's replay with the output that follows it.

## Release & Signing

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and merge. Pushing a `v<versionName>` tag runs the Release workflow (`.github/workflows/release.yml`), building and signing `Kettu.apk` and `Kettu.aab` via `tools/sign.sh`.

Official releases are signed with the release signing certificate (SHA-256 fingerprint):

```text
F6:AF:20:01:C6:4F:83:95:55:59:45:7A:1D:85:D9:FD:D0:F0:6F:78:11:37:A8:61:C6:BB:5D:73:9A:E1:8C:3C
```
