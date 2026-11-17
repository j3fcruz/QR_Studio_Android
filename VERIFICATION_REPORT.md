# Verification report (build-stabilisation pass)

Run date: 2026-11-15. Sandbox: Linux, JDK 21, no Android SDK, no device. DNS resolves `github.com` but **not** `dl.google.com`, `maven.google.com`,
`repo.maven.apache.org`, `plugins.gradle.org` or `services.gradle.org` (`docs/verification-logs/network-reachability.log`).

## Build iteration 1 (real build by the project owner, Windows)

The owner ran `./gradlew assembleDebug` with network access (`docs/verification-logs/user-build-1-windows.log`). Dependency resolution, AGP, and KSP/Room processing succeeded, which
is the first real evidence that the catalog's versions resolve together. `:app:compileOfflineDebugKotlin` then failed with **3 errors**, all fixed in source (not yet rebuilt):

1. `PayloadDetails.kt`: missing `androidx.compose.ui.unit.dp` import.
2. and 3. `LibraryScreen.kt` / `ScanScreen.kt`: callers of `PayloadSheetContent` hit "layout API is experimental" because its `extraActions` parameter was typed `FlowRowScope.() -> Unit`
   (an experimental type). Root-cause fix: the parameter is now a plain `@Composable () -> Unit`; the sheet itself still opts in where `FlowRow` is used. No opt-in suppression was added in the callers.

Compile errors are reported per pass, so more may appear after these. The unit-test, lint and instrumented stages have still not run.

## Headline

| Item | Status |
|---|---|
| Real Gradle build of the Android app (`:app:assembleOfflineDebug`) | **FAILED, blocked by environment** at plugin resolution |
| Real Gradle/JUnit unit tests (`testOfflineDebugUnitTest`) | **NOT RUN** (build cannot be configured) |
| Android lint (`lintOfflineDebug`) | **NOT RUN** (same) |
| APK (offline debug / online) | **NOT PRODUCED** |
| Standalone JVM tests with custom harness (domain, qr, Android-free app code) | **PASS**: 172 / 172 |
| Static source checks | **PASS** (inspection, not compilation) |
| Instrumented tests (Room, Compose UI, camera lifecycle, export, manifest) | **NOT EXECUTED** (written only) |
| Device validation | **BLOCKED** (no device or emulator) |
| Dependency versions | mostly **UNVERIFIED**; a few confirmed from documentation |

**No Android build, lint, instrumented-test or device success is claimed.**

## Test taxonomy (what each number really is)

| Kind | Where | Result | Notes |
|---|---|---|---|
| A. Real Gradle / real JUnit | none | **none executed** | Needs AGP, Room, Compose etc. from Google Maven |
| B. Standalone JVM tests, custom harness | `scripts/verify-pure.sh`, log `verify-pure.log` | **172 passed, 0 failed** (domain 80, qr 30, app Android-free 62) | Kotlin 2.0.21 compiler; JUnit replaced by `scripts/minijunit`; `ViewModel` and coroutines-test helpers replaced by `scripts/stubs`; ZXing built from source |
| C. Static source checks | `scripts/check-sources.py`, log `check-sources.log` | **pass** (97 Kotlin files) | Imports, packages, module deps, manifests, flavors, resources, catalog, privacy call-site rules. Cannot find type or API errors |
| D. Instrumented tests, written but not executed | `data/src/androidTest`, `app/src/androidTest` | 16 (data) + 24 (app) = 40 methods, **0 run** | Room, migration, backup file round trip, Compose screens, camera lifecycle and `ImageProxy` closing, MediaStore export, merged-manifest permissions |
| E. JVM tests written for Gradle but not executable here | `data/src/test` (`BackupCodecTest` 9, `SafeBrowsingCodecTest` 4) | **0 run** | Need kotlinx.serialization runtime (the Kotlin distribution ships the compiler plugin but not the runtime) |

Mutation checks showed the harness and the checker detect real breakage (two behaviour breaks caught by two named tests; broken import, weakened offline manifest, `startActivity` in a ViewModel and a weakened consent step all caught by the checker; sources restored each time).

## Phase 1: real Gradle build

1. `./gradlew --version`: the wrapper tried to download `gradle-8.10.2-bin.zip` and failed with `UnknownHostException: services.gradle.org` (`gradle-version.log`).
2. Gradle 8.10.2 was obtained from GitHub release assets (136 MB) and run directly: `gradle --version` works (JDK 21; AGP 8.7 requires JDK 17+, so compatible).
3. `gradle :app:assembleOfflineDebug` failed at configuration: `Plugin [id: 'com.android.application', version: '8.7.3'] was not found` in Google, MavenRepo and the Gradle plugin portal
   (`gradle-assembleOfflineDebug.log`). The cause is DNS failure for those hosts, not an invalid version: AGP 8.7.3 exists per Android's release notes (research-notes #1).
   `testOfflineDebugUnitTest` and `lintOfflineDebug` fail identically (`gradle-*.log`).
4. Because nothing past plugin resolution ran, **no Compose / Material 3 / CameraX / Room / KSP API problem could be observed, and none were guessed at or "fixed".**
   No project code was changed to chase errors that were never seen.

Compatibility facts confirmed from documentation: AGP 8.7.x supports API 35 and needs Gradle >= 8.9 and JDK 17 (wrapper 8.10.2 satisfies it); Compose BOM 2024.10.01 exists; CameraX 1.4.0 is a stable release.
Not confirmed: Kotlin 2.0.21 + KSP 2.0.21-1.0.28 + Room 2.6.1 working together, ML Kit 17.3.0 resolution, and everything else in the catalog.

## Phase 3: privacy and security

| Check | How established | Result |
|---|---|---|
| Offline manifest excludes INTERNET | Source: `tools:node="remove"` for INTERNET and ACCESS_NETWORK_STATE; main manifest requests only CAMERA (static check). Merged manifest **not** inspected | source **PASS**, merged manifest **UNVERIFIED** |
| No unnecessary permissions | Static check: only CAMERA in main; no storage/location/vibrate/etc. in any manifest. `ManifestPermissionsTest` would check the installed APK | source **PASS**, installed APK **UNVERIFIED** |
| No automatic URL launching | Domain/pure modules and all ViewModels contain no intent or launch code (static check); `startActivity` exists only in four reviewed files; link opening needs a tap plus an extra confirmation for any flagged link (`PayloadActionsTest`, JVM); dangerous schemes get no open action at all (JVM) | **PASS** (logic JVM-tested; UI wiring source-inspected) |
| No hidden network requests | Static check: network APIs (`HttpURLConnection`, `java.net.URL`, sockets, OkHttp) appear only in the online flavor's `SafeBrowsingProvider`; none in domain, qr, data or app main | source **PASS** for first-party code. **Third-party libraries were not inspected** (see ML Kit) |
| Safe Browsing needs explicit consent | `provider.check` has exactly one caller (`ReputationController.confirmAndCheck`), reachable only after `requestCheck` shows the confirm dialog (static check, mutation-tested); the offline flavor has no provider code | source **PASS**; live behaviour **UNTESTED** |
| QR payloads handled safely | Parser/inspector never throw on 30,000 random hostile inputs and pathological shapes; malformed structured content becomes `Malformed` text; dangerous schemes flagged; SVG exports contain no payload text; file names sanitised (all JVM-executed) | **PASS** (JVM harness) |
| No sensitive content in logs | `SafeLog` is the only logger; static check forbids other `Log` use and payload variables in `SafeLog` calls; events log only format, length, exception class | source **PASS**; Logcat **NOT observed** |
| Backup/restore validation | `BackupCodec` rejects garbage, wrong format, newer versions, oversize, bad ids, unknown kinds; merge never overwrites; repository restore runs in one transaction; `restore` is bounded to 20 MB | tests written (E, D) but **NOT RUN**; logic by inspection only |
| ML Kit dependency and network behaviour | Web research (research-notes #2–#4). **Google documents that ML Kit is not network-independent**: images are processed on-device, but the SDK sends diagnostics (device info, package name and version, performance metrics, event/error codes) over HTTPS, uses Firebase remote config and installations, and may contact Google servers for fixes, model updates and hardware-compatibility data | **Finding.** Offline flavor: cannot (no permission). Online flavor: **will not be silent**; its manifest removes ML Kit's transport components as defence in depth, effect **UNVERIFIED**. In-app and written privacy text were corrected accordingly |

Defects found and fixed in this pass:
- The online flavor's in-app privacy text and the README/PRIVACY wording said "no analytics" without qualification. That is not supportable for a build with network access and ML Kit; corrected.

Actual AAR contents of `com.google.mlkit:barcode-scanning` (its manifest, transitive dependencies, and runtime traffic) were **not inspected**: the artifact could not be downloaded.

## Phase 4: device validation

**BLOCKED.** No `adb`, no emulator, no USB devices, no APK. Not tested: install, launch, camera permission flow, scanning, flashlight, zoom, gallery scanning, generation for all payload types,
PNG/SVG export, history/favorites/backup on a device, Logcat. These are covered only by the written instrumented tests (never run) and the manual checklist below.

## Phase 5: release preparation

- Offline debug APK: **not generated**. Online flavor: **not generated** (its permissions and dependencies are not verified, and ML Kit's network behaviour makes it unfit to ship as-is).
- Package identity: `com.patronhubdevs.qrstudio` (offline) / `com.patronhubdevs.qrstudio.online` (online) **from configuration only**; not verified from an APK.
- Updated: README, PRIVACY, PERMISSIONS, DEPENDENCIES, THIRD_PARTY_NOTICES, this report, `docs/verification-logs/` (Gradle logs, network log, research notes, harness and checker logs).

## Remaining defects and limitations

1. **Android code is uncompiled.** Expected first-build problems: Compose/Material 3 API names or opt-ins, icon names (`Dangerous`, `ShoppingBag`, `QrCodeScanner`), Room/KSP and the `LIKE … ESCAPE` query,
   CameraX 1.4.0 API details, lint findings (`abortOnError = true`), version incompatibilities, and the unverified ML Kit manifest component names.
2. Instrumented tests, Room schema export (`1.json` to be committed), migration test and all UI behaviour are unexecuted.
3. Online flavor: not network-silent (ML Kit), Safe Browsing request shape unverified against the live service, API key stored unencrypted.
4. UI text hard-coded English; phone-only layouts; logos not persisted; TalkBack never tried; readability check means "read by ZXing only".
5. No licence chosen; licence texts not bundled (see THIRD_PARTY_NOTICES).

## Manual checklist for the first real run (not yet performed)

1. `./gradlew :app:assembleOfflineDebug` with network access; send the first errors.
2. `aapt2 dump permissions app-offline-debug.apk`: only CAMERA expected.
3. Install; deny, then allow camera; scan a QR code, an EAN-13 barcode, a Wi-Fi code, a `javascript:` code (must show no Open button), and a shortened link (must ask for confirmation).
4. Torch, zoom, tap-to-focus, gallery scan, continuous mode.
5. Create each of the 11 types; export PNG and SVG; re-scan the PNG with another phone; try a low-contrast design (export must be disabled).
6. Favorite, folder, search, rename, duplicate, edit, delete; export a backup, delete data, restore (merge and replace); try restoring a text file (must fail cleanly).
7. Watch Logcat for scanned text (must not appear) and for crashes.
