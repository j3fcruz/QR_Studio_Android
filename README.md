# PatronHubDevs QR Studio

A privacy-first QR and barcode scanner/generator for Android, written in Kotlin with Jetpack Compose and Material 3.
Package: `com.patronhubdevs.qrstudio` · Version 0.4.1 (build 5) · minSdk 29 · target/compile SDK 35.

> **Build status: BLOCKED until independently built with network access to Google Maven.** `./gradlew :app:assembleOfflineDebug` was actually run
> (Gradle 8.10.2) and stopped at plugin resolution because the sandbox cannot reach Google Maven / Maven Central. The Android modules have therefore never been
> compiled, linted or run on a device, and **no APK exists**. What *has* been executed (172 tests on the pure-JVM parts, with a stand-in JUnit) and what has only been inspected
> is spelled out in [VERIFICATION_REPORT.md](VERIFICATION_REPORT.md); the raw Gradle output is in `docs/verification-logs/`.

## What it does

| Area | Implemented |
|---|---|
| **Scan** | Live CameraX scanning (continuous autofocus, tap-to-focus, zoom slider, torch), single and continuous modes, gallery scanning through the system Photo Picker, all ML Kit 1D/2D formats, result sheet with copy / share / save / context actions. Nothing is ever opened automatically. |
| **Create** | URL, text, Wi-Fi, contact (vCard), email, SMS, phone, calendar event, geo coordinates, product, business. Colours, dot style, corner style, centre logo, error-correction level, PNG (512/1024/2048) and SVG export, share. Every design is rendered and read back with ZXing; exports are blocked if it fails. |
| **Library** | Scan history, created codes, favorites, folders, search, filters (kind / favorites / category / folder), rename, duplicate, edit, delete, **encrypted** backup and restore (password-protected AES-256-GCM, or an explicitly unprotected export that leaves sensitive items out; merge or replace). |
| **Sensitive data** | Wi-Fi passwords, one-time-password codes, payment requests and links with secrets are never saved automatically; saving is an explicit "Save securely" action and the content is then encrypted with an Android Keystore key. Secrets are masked on screen until revealed. See [PRIVACY.md](PRIVACY.md) for the exact scope and limits. |
| **Security** | URL inspection before opening: dangerous schemes, plain http, embedded credentials, IP and obfuscated-IP hosts, shorteners, punycode, mixed-script look-alikes, odd ports and more. These are **heuristics**, labelled as such. **QR Shield** (below) adds a verdict, a threat list and an optional, consent-gated online check (online flavor only). |
| **Privacy** | No account, ads, or analytics of our own. The `offline` flavor removes the INTERNET permission from the merged manifest (source-verified), so nothing can leave the device. The `online` flavor has network access and Google ML Kit documents its own diagnostics traffic, so it is **not** network-silent (see [PRIVACY.md](PRIVACY.md)); do not ship it before verifying it. Camera permission is requested only after you tap "Enable camera". No storage permissions. |

## About screen (PatronHubDevs Official Android About Signature v1.1)

Settings → **About QR Studio** shows, in the standard's order: application information (name, version, build number, publisher *PatronHubDevs IT Services*, package name, build type),
device information (Android version), technology information (ZXing, ML Kit Barcode Scanning and CameraX versions; no LibVLC entry because the app does not use LibVLC),
**What's New** for the installed version only, the **Official Product Website** (https://qr-studio.patronhubdevs.com, the address assigned by the product owner; the app does not check or claim that the site is online),
the **Official Website** (https://patronhubdevs.com) and the dynamic-year copyright line. Everything is read from the running app and system (BuildConfig, package metadata, `Build.VERSION`), works offline,
and websites open only on tap, in the default browser, and only if they pass the HTTPS-on-the-publisher's-domain check (no WebView). Library versions are the versions declared in the version catalog at build time.

## Opening scanned links

A link in a scanned code is never opened automatically, and **every** link needs your permission: a dialog asks "Open this link?" showing the address. If you continue, a second dialog warns you
("Before you open it"): it lists the specific warning signs found (from QR Shield where available), repeats that anyone can put any link in a QR code, and recommends a safer step. Where online checks exist (the `online` build), that step is
**checking the link first** with Google Web Risk through QR Shield; it sends the link to a third party, so it only starts when you tap it, after you have turned online checks on and accepted the disclosure, and after a second confirmation dialog. The offline build cannot check links and recommends comparing the address
with where you expected to go. The safe choice ("Don't open") is the prominent button; the button that opens the link is the quieter one, labelled "Open link", "Open anyway" or "Open anyway (high risk)" depending on the findings.
Dangerous or non-web addresses (`javascript:`, `file:`, `intent:` and similar) have no open button at all. Warnings are heuristics, not proof, and the app says so.

## QR Shield (version 0.4.0)

A security tab that inspects an address and gives one of four verdicts with a risk score and a report of every check. Verdict rules are deterministic and tested:

| Verdict | When |
|---|---|
| **Dangerous** | a threat-intelligence source (the stored PhishTank list, or Google Web Risk) lists the address. Nothing overrides this. Blocked by default. |
| **Suspicious** | strong local warning signs, enough weaker ones, or a moderate one backed by a high advisory score. Conflicting results use the more cautious verdict. |
| **No known threat** | at least one intelligence source actually answered "not listed" and nothing looks suspicious. This is **not** a guarantee. |
| **Unknown** | no intelligence source could be consulted (offline with no list, timeout, error, quota, stale list). **Never** shown as safe. |

Engines (each independent, behind the `ThreatEngine` interface): local heuristics (reusing `UrlInspector`; IP and obfuscated-IP hosts, IDN/punycode and look-alike homographs, brand impersonation in subdomains or near-miss names, credentials in the address, shorteners, unusual ports, redirect parameters, obfuscation, malformed input; HTTPS never counts as safe and HTTP is only a weak signal); an **advisory** feature scorer (a fixed, hand-weighted scoring function; it is **not** a trained or evaluated machine-learning model, no accuracy is claimed, and it can only support other evidence); the **PhishTank list** (stored on the device as hashes, imported from a downloaded file in every build, downloaded in the online build when you opt in; a list older than a week is not used to say "not listed"); and **Google Web Risk** (online build, off by default).

Online use needs *both* the "allow online checks" switch *and* an accepted disclosure; the automatic check after a scan is a separate, default-off switch. Web Risk is reached either through **your own proxy** (recommended; see `backend/webrisk-proxy`) or with **your own API key**, sent in a header and stored encrypted with the Android Keystore. No key is built into the app. Credentials, fragments and (when the query looks like it holds a secret) the query are removed before an address is sent. HTTPS uses the platform's default certificate checks; redirects are refused; responses are size-limited; the app never opens or fetches a scanned address.

Integration: the Shield tab (overview, inspection, threat result, engine-by-engine report, security settings); saved URL links show a local verdict in the Library and in the scan sheet; confirmed-dangerous links have no open button unless you enable an explicit override, and every open still goes through the permission and warning flow. Dependency injection stays the manual `AppContainer` (this repository has no Hilt).

Limits: the brand list and the registrable-domain logic are small approximations (no Public Suffix List); heuristics produce false positives and misses; the PhishTank list only holds reported, verified addresses; quotas and cost of Web Risk are your responsibility; nothing here has been run on a device.

## Versioning and release archives

`app/build.gradle.kts` is the single source of truth: `versionName` (shown in About, semantic version) and `versionCode` (the build number, increases by one for every delivered build).
Each new `versionName` needs an entry in `domain/.../about/Changelog.kt`; `scripts/check-sources.py` fails otherwise.
Archives are named **`PatronHubDevs-QR-Studio-v<versionName>-build<versionCode>.zip`** (for example `PatronHubDevs-QR-Studio-v0.4.1-build5.zip`) and come with a `.sha256` file:

```bash
scripts/package-zip.sh [output-dir]     # PowerShell: .\scripts\package-zip.ps1 (untested, written without PowerShell access)
```
The script refuses to overwrite an existing archive, so a new delivery cannot silently reuse a version.

## Project layout

```
:domain   pure Kotlin/JVM  payload models, encoder/parser/validator, URL inspector, repository interfaces
:qr       pure Kotlin/JVM  ZXing matrix encoding, styled layout, rasteriser, SVG export, readability verifier
:data     Android library  Room, DataStore (settings, encrypted shield credentials), backup codec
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

Flavors: `offline` (no network permission; start here) and `online` (adds INTERNET and QR Shield's optional Web Risk check and threat-list download, application id suffix `.online`).

```bash
./gradlew :domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest   # JVM unit tests
./gradlew :app:lintOfflineDebug :data:lintDebug                                          # Android lint
./gradlew :app:connectedOfflineDebugAndroidTest :data:connectedDebugAndroidTest          # needs a device/emulator
./gradlew :app:assembleOfflineRelease                                                    # unsigned; add your own signingConfig
```

### Windows PowerShell (the environment this project is built in)

```powershell
cd G:\My-Workspace\Android\PatronHubDevs-QR-Studio
.\gradlew.bat :app:assembleOfflineDebug
.\gradlew.bat :domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest
.\gradlew.bat :app:lintOfflineDebug :data:lintDebug
.\scripts\gradle-integrity.ps1      # writes lock files and verification metadata; review before committing
```

Keep your existing `data\schemas\` folder (Room writes it during your build): commit it, and do not overwrite it with an empty one.
The wrapper now verifies the Gradle download against a pinned checksum; if it refuses, see DEPENDENCIES.md rather than removing the check.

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
- The Web Risk client and the PhishTank downloader are tested only against mocks and local servers, never against the live services. Web Risk pricing/quotas and PhishTank's current key issuance and terms were not verified.
- Backups are plain JSON (no homemade cryptography; encrypt the file yourself if needed).
- ML Kit barcode scanning cannot read binary-only payloads that have no text form.
- No licence is chosen for this project yet; that is the owner's decision. Third-party notices: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- Inspired by the idea of SECUSO's Privacy Friendly QR Scanner; no SECUSO code, name, logo or artwork is used.
