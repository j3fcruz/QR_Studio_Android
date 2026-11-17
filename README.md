# PatronHubDevs QR Studio

A privacy-first QR and barcode scanner/generator for Android, written in Kotlin with Jetpack Compose and Material 3.
Package: `com.patronhubdevs.qrstudio` · Version 0.1.0 · minSdk 29 · target/compile SDK 35.

> **Build status: BLOCKED until independently built with network access to Google Maven.** `./gradlew :app:assembleOfflineDebug` was actually run
> (Gradle 8.10.2) and stopped at plugin resolution because the sandbox cannot reach Google Maven / Maven Central. The Android modules have therefore never been
> compiled, linted or run on a device, and **no APK exists**. What *has* been executed (172 tests on the pure-JVM parts, with a stand-in JUnit) and what has only been inspected
> is spelled out in [VERIFICATION_REPORT.md](VERIFICATION_REPORT.md); the raw Gradle output is in `docs/verification-logs/`.

## What it does

| Area | Implemented |
|---|---|
| **Scan** | Live CameraX scanning (continuous autofocus, tap-to-focus, zoom slider, torch), single and continuous modes, gallery scanning through the system Photo Picker, all ML Kit 1D/2D formats, result sheet with copy / share / save / context actions. Nothing is ever opened automatically. |
| **Create** | URL, text, Wi-Fi, contact (vCard), email, SMS, phone, calendar event, geo coordinates, product, business. Colours, dot style, corner style, centre logo, error-correction level, PNG (512/1024/2048) and SVG export, share. Every design is rendered and read back with ZXing; exports are blocked if it fails. |
| **Library** | Scan history, created codes, favorites, folders, search, filters (kind / favorites / category / folder), rename, duplicate, edit, delete, JSON backup and restore (merge or replace). |
| **Security** | URL inspection before opening: dangerous schemes, plain http, embedded credentials, IP and obfuscated-IP hosts, shorteners, punycode, mixed-script look-alikes, odd ports and more. These are **heuristics**, labelled as such. Optional, user-initiated online reputation check exists only in the `online` flavor. |
| **Privacy** | No account, ads, or analytics of our own. The `offline` flavor removes the INTERNET permission from the merged manifest (source-verified), so nothing can leave the device. The `online` flavor has network access and Google ML Kit documents its own diagnostics traffic, so it is **not** network-silent (see [PRIVACY.md](PRIVACY.md)); do not ship it before verifying it. Camera permission is requested only after you tap "Enable camera". No storage permissions. |

## Project layout

```
:domain   pure Kotlin/JVM  payload models, encoder/parser/validator, URL inspector, repository interfaces
:qr       pure Kotlin/JVM  ZXing matrix encoding, styled layout, rasteriser, SVG export, readability verifier
:data     Android library  Room, DataStore, backup codec, Safe Browsing codec
:app      Android app      Compose UI, CameraX + ML Kit, exporters, ViewModels, navigation, flavors
```

Feature code in `:app` is organised by package (`feature/scan`, `create`, `library`, `settings`, `common`) rather than by Gradle module:
the features share almost all of their types, so per-feature modules would add build overhead without real isolation.

## Build

Requirements: JDK 17 or newer, Android Studio (or the Android SDK with platform 35 and build-tools), internet access for Gradle on first build.

```bash
./gradlew :app:assembleOfflineDebug            # Windows: gradlew.bat ...
# APK: app/build/outputs/apk/offline/debug/app-offline-debug.apk
```

Install by copying the APK to the phone (cloud drive, USB, any file transfer), opening it and allowing installs from that source.
`adb install` also works but is not required.

Flavors: `offline` (no network permission; start here) and `online` (adds INTERNET and the optional Safe Browsing check, application id suffix `.online`).

```bash
./gradlew :domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest   # JVM unit tests
./gradlew :app:lintOfflineDebug :data:lintDebug                                          # Android lint
./gradlew :app:connectedOfflineDebugAndroidTest :data:connectedDebugAndroidTest          # needs a device/emulator
./gradlew :app:assembleOfflineRelease                                                    # unsigned; add your own signingConfig
```

### Things to do on the first successful build

1. Commit `data/schemas/**/1.json` (Room generates it). `MigrationTestHelper` needs it, and every future schema change needs a new file plus a `Migration`.
2. Check the dependency versions in `gradle/libs.versions.toml`: **none were verified** against Google Maven / Maven Central (see [DEPENDENCIES.md](DEPENDENCIES.md)).
3. Compare `gradle/wrapper/gradle-wrapper.jar` with Gradle's published checksum (`gradle wrapper --gradle-version 8.10.2` regenerates it).
4. Run `aapt2 dump permissions app-offline-debug.apk` and confirm there is no INTERNET permission.
5. Before any `online` release: capture ML Kit's real network traffic and decide whether it is acceptable (see [PRIVACY.md](PRIVACY.md)). Google's documentation says it sends diagnostics when network access exists.

## Verification you can run without Gradle or Android

```bash
scripts/verify-pure.sh      # downloads Kotlin 2.0.21 + ZXing source from github.com, compiles and runs 172 tests (needs a JDK with javac)
python3 scripts/check-sources.py   # static checks: imports, packages, manifests, flavors, module dependencies, privacy/security call-site rules
```

`verify-pure.sh` uses a small JUnit-4-compatible stand-in and two stubs (`ViewModel`, coroutines-test helpers); the real libraries replace
them under Gradle. Details and limits: [VERIFICATION_REPORT.md](VERIFICATION_REPORT.md).

## Known limitations

- Android code is unverified (see above). The most likely first-build problems are listed in the verification report.
- UI text is hard-coded English (not yet in `strings.xml`); layouts are single-column phone layouts without tablet adaptations.
- Logos are not stored with library items (only their size), so re-pick the logo when editing. SVG export includes a logo only when it was loaded in the current session.
- "Verified" in the readability check means "read back by the ZXing reference decoder", not "every scanner will read it".
- The online reputation check is untested against the live service; the API key is stored unencrypted in app-private storage.
- Backups are plain JSON (no homemade cryptography; encrypt the file yourself if needed).
- ML Kit barcode scanning cannot read binary-only payloads that have no text form.
- No licence is chosen for this project yet; that is the owner's decision. Third-party notices: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- Inspired by the idea of SECUSO's Privacy Friendly QR Scanner; no SECUSO code, name, logo or artwork is used.
