# Verification report: version 0.4.0 (build 4): QR Shield, link-opening permission, About signature, privacy remediation, ZIP versioning

Status legend (as requested): **PASS** executed successfully · **FAIL** executed and failed · **BLOCKED** could not be executed · **UNVERIFIED** source inspection only.

## Headline

**There is still no successful Android build, no genuine Gradle/JUnit run and no APK.** The sandbox cannot resolve Google Maven or Maven Central, so
`./gradlew :app:assembleOfflineDebug` fails at plugin resolution (exit code 1). That is a demonstrable external blocker, not a project result.
Everything that *can* be executed without Android was executed: 375 JVM tests pass on a custom harness (the app, qr and domain modules, the online-flavor HTTPS transport against real local sockets, and the reference backend). Nothing below claims a build, lint, device or compliance result that was not obtained.

## 1. Reconciliation of the workspace

- The three Kotlin fixes from your Windows build are **present** in the sandbox workspace (`PayloadDetails.kt` has the `dp` import; `PayloadSheetContent.extraActions` is `@Composable () -> Unit`; no `FlowRowScope` remains).
- No newer build log than `docs/verification-logs/user-build-1-windows.log` exists. I cannot see your local tree: the sandbox copy had not changed since the last ZIP before this phase started. If your local files differ, **your tree wins**: copy over the files named in section 6.
- Not rebuilt after those fixes (by anyone), and a lot of new Android code was added in this phase (section 4), so the next real build may report new compile errors.

## 2. Status by requirement

| # | Requirement | Status | Evidence |
|---|---|---|---|
| 2 | `./gradlew :app:assembleOfflineDebug` | **FAIL** (executed in the sandbox, exit 1, external blocker: DNS for `dl.google.com`, `maven.google.com`, `repo.maven.apache.org`, `plugins.gradle.org`) | `docs/verification-logs/phase2.1-gradle-assembleOfflineDebug.log` |
| 2 | Your real Windows build before the three fixes | **FAIL** (3 compile errors, since fixed in source) | `user-build-1-windows.log` |
| 2 | Build after the fixes | **BLOCKED** here; **not yet run** by you | n/a |
| 3 | `testOfflineDebugUnitTest`, `lintOfflineDebug` | **BLOCKED** (cannot configure the build) | Phase 2 logs |
| 3 | Genuine Gradle/JUnit results | **none exist** | n/a |
| 3 | Custom-harness JVM tests | **PASS**: 375 / 375 | `docs/verification-logs/v0.4.0-build4-verify-pure.log` (earlier phase logs are kept alongside) |
| 4 | Do not auto-persist sensitive payloads | **PASS** in the harness (5 tests fail if the guard is removed); device behaviour **UNVERIFIED** | `ScanViewModelTest` |
| 4 | Explicit consent to save; encrypted storage | consent logic **PASS** (harness); Keystore/Room storage **UNVERIFIED** (written, never compiled or run) | section 4 |
| 4 | Encrypted backups with authenticated encryption | crypto **PASS** (JDK primitives, harness: round trip, wrong password, every-byte tamper, truncation); file I/O path **UNVERIFIED** | `BackupCryptoTest` |
| 4 | Validate imports before touching the database | order enforced statically; decode/validate tests written but **BLOCKED** (kotlinx.serialization) | `check-sources.py`, `BackupCodecTest`, `BackupManagerTest` |
| 4 | No sensitive payload in logs | log-description function **PASS** (harness); `SafeLog` usage **PASS** (static); Logcat **UNVERIFIED** | `SensitivityTest`, checker |
| 5 | Room schema JSON generated and committed | **BLOCKED**: Room's compiler cannot run here. Schema/Entities/DAO/database files are byte-identical to the last delivery and the privacy work needs **no schema change** (encryption lives in the existing `content` column), so no migration or migration test is required. The first real build generates `data/schemas/…/1.json`: commit it | `cmp` against last ZIP; checker enforces version 1 and 14 columns |
| 6 | Wrapper checksum | **Pinned** (`distributionSha256Sum`); provenance in `DEPENDENCIES.md`; official comparison **UNVERIFIED** | `gradle/wrapper/gradle-wrapper.properties` |
| 6 | Dependency locking | **Enabled in configuration**; lock files **BLOCKED** | `build.gradle.kts`, `scripts/gradle-integrity.*` |
| 6 | Dependency verification metadata | **BLOCKED** (needs resolution); none shipped on purpose | `DEPENDENCIES.md` |
| 6 | Versions vs. resolved artifacts | **UNVERIFIED** (no resolved report captured) | `DEPENDENCIES.md` |
| 7 | Offline manifest permission restrictions | source and static check **PASS**; merged manifest/installed APK **UNVERIFIED**; `ManifestPermissionsTest` **BLOCKED** | checker, test source |

## 3. Test taxonomy

| Kind | Result | Scope |
|---|---|---|
| A. Genuine Gradle / real JUnit | **none executed** | n/a |
| B. Standalone JVM harness (`scripts/verify-pure.sh`: Kotlin 2.0.21 compiler, JUnit stand-in, stubbed `ViewModel`/coroutines-test, ZXing built from source) | **375 passed, 0 failed**: `:domain` 208, `:qr` 30, `:app` Android-free subset 116, online `HttpsTransport` 9, backend proxy 12 | everything not touching Android APIs |
| C. Static source checks (`scripts/check-sources.py`, 106 Kotlin files) | **PASS** | imports, packages, module deps, manifests, flavors, resources, catalog, privacy and crypto call-site rules |
| D. Instrumented tests written, never run | **BLOCKED**: `:data` 45, `:app` 74 | Room, encryption at rest, Keystore, backup files, Compose, camera, export, manifest |
| E. Gradle JVM tests written, never run | **BLOCKED**: `:data` 11 (`BackupCodecTest`; the Safe Browsing codec and its tests were removed) | needs the kotlinx.serialization runtime |

New tests this phase: 23 domain (crypto, sensitivity, redaction, titles, log non-leakage), 17 app ViewModel tests, plus 15 written-but-blocked instrumented/unit tests for Room encryption, backup files and Keystore, and one Compose masking test.

### Mutation checks (do the new tests notice breakage?)
- Removing the sensitive auto-save guard: **5 tests failed** (`sensitiveScans_areShown…`, `ordinaryHistoryStillWorks…`, `continuousMode_neverPersists…`, `galleryScansOfSensitiveCodes…`, `aFailedSensitiveSave…`). Source restored.
- Removing the AAD on content encryption: `ContentProtectorTest.roundTrip…` failed. Source restored.
- Removing the header AAD in `BackupCrypto` was **not detected, and cannot be by black-box tests**: every header byte already feeds the key, the IV or validation, so tampering fails either way (an equivalent mutant). The AAD stays as defence in depth.
- Static checker: weakening the fail-closed default, the repository write path, the plain-export filter, or adding `startActivity` to a ViewModel were each flagged (restored afterwards).

## 4. Privacy remediation (what changed)

| Finding | Change | Status |
|---|---|---|
| **PRV-01** plaintext scans by default | `SensitivityClassifier` (Wi-Fi password, OTP, payment/crypto, credentials or token parameters in links, unparseable Wi-Fi, marker imitation). Sensitive scans are shown, never auto-saved; "Save securely" is explicit; saved items are encrypted (AES-256-GCM, Android Keystore key, row id as associated data); the UI claims "Saved" only after the write succeeded; neutral titles; secrets masked on screen; clipboard flagged sensitive. Repository classifies every write defensively and **fails closed** (no plaintext fallback). Legacy plaintext rows are encrypted at the next start | logic **PASS** (harness); storage/Keystore/UI **UNVERIFIED** |
| **PRV-02** plaintext backup | Backup export asks every time: password (PBKDF2-HMAC-SHA256 600k iterations, AES-256-GCM, authenticated header) or an explicitly unprotected export that leaves sensitive items out and says it is not protected; restore validates fully before the database changes, applies one transaction, re-encrypts sensitive items with the device key, never trusts a file's "not sensitive" flag | crypto **PASS**; file/UI path **UNVERIFIED** |
| PRV-04 clipboard | Sensitive results are copied with the sensitive flag; ordinary content is not | partial, **UNVERIFIED** on device |
| DAT-01 | no schema change; schema JSON generation **BLOCKED** | see section 2 |
| SUP-01 | wrapper pin, locking enabled, scripts provided | partial; metadata/locks **BLOCKED** |

### Limits of the remediation (stated plainly)
- A pattern list decides what is sensitive. Secrets in unknown shapes are treated as ordinary content.
- Titles, favorites, folders and settings (including the optional API key) are **not** encrypted; ordinary history is stored unencrypted. Sensitive content is not searchable.
- The Keystore key is device-bound: reinstall, device change or key loss leaves encrypted items unreadable (the UI says so and offers delete). Backup snapshots skip unreadable items without listing them.
- Backups depend on password strength; PBKDF2 is not memory-hard. A forgotten password cannot be recovered.
- The cryptographic design uses only standard JCE/Keystore primitives but **has not had independent review** and has not run on a device. No compliance or "secure" claim is made.
- Decrypted content lives in memory while displayed; continuous-mode scans stay in RAM until the screen is left.
- The online flavor still includes ML Kit with its documented network behaviour (see PRIVACY.md); it was not built.

## 4a. Link-opening permission and warning (new in 0.3.0 build 3)

| Item | Status | Evidence |
|---|---|---|
| Every scanned link needs permission, including links with no warnings; other actions (dial, SMS, email, map, contact, calendar) do not | **PASS** (harness) | `LinkOpenPolicyTest` |
| After permission, a warning with the specific findings, the general warning and a recommendation; clean links get a warning that does not call them safe | **PASS** (harness, text and rules) | `LinkOpenPolicyTest` |
| Recommended safer step: check the link first (online build only), offered but never automatic; offline build says online checks are unavailable and recommends manual comparison; a clean result is "not a guarantee"; an "unsafe" result means "do not open" | **PASS** (harness) | `LinkOpenPolicyTest` |
| Dangerous / non-web addresses have no open path | **PASS** (harness) | `LinkOpenPolicyTest`, `PayloadActionsTest` |
| Dialog flow: two steps, the safe button is the prominent default, outside tap/back opens nothing, only the warning step's explicit button opens; reputation consent still separate | wiring **PASS** by static check (mutation-tested earlier for similar rules); actual dialogs **UNVERIFIED** (`OpenLinkFlowTest`, 9 tests, written, never run; Compose code never compiled) | checker, test source |

Replaced rule: the earlier "confirm only if flagged" check (`needsConfirmation`) is gone; its test was replaced by the stricter policy tests.

## 4b. About signature (standard v1.1) and release versioning (new in 0.2.0 build 2)

| Item | Status | Evidence |
|---|---|---|
| Fixed publisher identity ("PatronHubDevs IT Services", https://patronhubdevs.com, "Official Website") and product website (https://qr-studio.patronhubdevs.com, "Official Product Website", your assigned address) | **PASS** (constants and labels, harness); the product site's availability was **not checked** and the app does not claim it | `AboutTest`, static check |
| Link safety: HTTPS only, publisher domain only, no userinfo/port/homoglyph/look-alike hosts, product site pinned to its own host, another product's site refused | **PASS** (20 refused and 2 accepted address cases) | `AboutTest` |
| Field mapping, Android version format, build-type casing, Technology section omitted when empty (no LibVLC), dynamic-year copyright, publisher never replaced | **PASS** (harness) | `AboutTest` |
| Version-specific What's New: exact match on the installed version (the `-online` suffix ignored), **no fallback** to newer or other versions, no cross-version content, an entry required for the current version | **PASS** (harness + static check, mutation-tested) | `AboutTest`, checker |
| Values really read from BuildConfig / package metadata / `Build.VERSION` / runtime package name | wiring **PASS** by static check; actual values on a device **BLOCKED** (`AboutBuildInfoTest`, 4 tests, never run) | checker, test source |
| Compose screen: section order, light and dark themes, clickable distinct links, omitted sections, back button, offline | **UNVERIFIED** (written; `AboutScreenTest`, 9 tests, never run; Compose code never compiled) | test source |
| Links open in the default browser through an HTTPS-validated ACTION_VIEW intent, no WebView | **UNVERIFIED** on a device (`AboutBuildInfoTest` covers the intent shape); no `WebView` anywhere (static check) | checker |
| Navigation: About under Settings, bottom bar stays on Settings | route logic **PASS** (harness); UI **UNVERIFIED** | `NavRoutesTest` |
| ZIP versioning: `PatronHubDevs-QR-Studio-v<versionName>-build<versionCode>.zip` + `.sha256`, derived from `app/build.gradle.kts`, refuses to overwrite, requires a changelog entry | **PASS** for `package-zip.sh` (used to create this delivery); `package-zip.ps1` **UNVERIFIED** (no PowerShell here) | this delivery |

Known limits: library versions in About are the versions **declared** in the version catalog at build time (a transitive upgrade could differ); the changelog text describes what is in the source, none of which has been run on a device;
this version has never been installed anywhere, so "What's New" cannot yet reflect field-tested behaviour.

## 4c. QR Shield (new in 0.4.0 build 4)

| Item | Status | Evidence |
|---|---|---|
| Deterministic verdict aggregation: confirmed intelligence = Dangerous (nothing overrides it); strong local signals = Suspicious; conflicts take the cautious result; provider failure = Unknown for that provider; nothing consulted = Unknown, never safe; every verdict has an explanation | **PASS** (harness) | `ThreatAssessmentEngineTest` (12), `SecurityScanUseCaseTest` (16) |
| URL normalisation (canonical form, obfuscated IPv4, IDN, percent-encoded host, credentials, malformed input) | **PASS** (harness) | `UrlNormalizerTest` |
| Local heuristics: IP and obfuscated IP, homographs and punycode, brand deception, shorteners, odd ports, redirect parameters, obfuscation, malformed; HTTPS never "safe", HTTP only weak; hostile-input fuzz without exceptions | **PASS** (harness) | `UrlHeuristicAnalyzerTest` |
| Advisory scorer: deterministic, explainable, labelled as a hand-weighted scorer that is **not** a trained or evaluated model; **no accuracy is claimed or known**; cannot create or override a verdict | **PASS** for behaviour; **accuracy: not evaluated** | `FeatureUrlClassifierTest` |
| Web Risk client: official endpoint, key in a header, credentials/fragment/secret queries removed before sending, proxy mode, timeouts, HTTP errors, bad JSON and TLS failures become "unavailable", credentials never in results | **PASS** against mocks; **never run against the live service** | `WebRiskEngineTest` (11) |
| PhishTank list: CSV parsing, hashed store, damaged-file handling, stale rule, updater (limits, conditional requests, backoff, size cap, failures keep the old list) | **PASS** against mocks; **never run against the live service** | `ThreatFeedTest` (13) |
| Cache expiry, quota, consent gating, offline operation, provider crashes contained | **PASS** (harness) | `SecurityScanUseCaseTest`, `QRShieldViewModelTest` |
| Credentials stored only as Keystore-encrypted tokens; plaintext in a slot reads as empty; no plaintext fallback | codec **PASS** (harness); real DataStore file and Keystore **UNVERIFIED** | `CredentialCodecTest` (4); `ShieldSettingsStoreTest` (6, never run) |
| HTTPS transport: HTTPS only, redirects refused, size and total-time limits, private addresses refused, **a self-signed certificate is rejected over a real TLS handshake** | **PASS** (real local sockets) | `HttpsTransportTest` (9) |
| Reference proxy: key never reaches the client or logs, scanned address never fetched (SSRF test with a local victim server), no open relay, token, rate limit, sanitised output | **PASS** (mock upstream) ; **not deployed** | `WebRiskProxyTest` (12) |
| Safe defaults and structural rules (online off, consent needed, offline build has no transport, no custom TLS trust, no embedded keys, credentials only via the codec, PhishTank per-URL API never used) | **PASS** by static check; each rule mutation-tested | `scripts/check-sources.py` |
| Shield tab, result and settings screens, consent dialogs, sheet and library integration, dark theme | **UNVERIFIED**: written, never compiled or run | `ShieldScreenTest` (27, never run) |
| Navigation: five tabs, Shield top-level | route logic **PASS**; UI **UNVERIFIED** | `NavRoutesTest` |

Defects the new tests found and that were fixed: a "No known threat" verdict with no explanation; an uncaught exception from a malformed gzip file; trailing-slash lookups that only matched one way; a homograph rule that missed look-alikes of official domains; case-sensitive response headers; and a static-check rule that ignored string literals.

Not verified: any behaviour on a device or emulator; any Android compilation of the new code (Compose screens, ViewModel factory wiring, navigation, DataStore, the feed controller); live Web Risk and PhishTank behaviour, pricing, quotas and terms; whether PhishTank still issues application keys. The brief assumed Hilt; this repository uses a manual `AppContainer`, which was kept.

## 5. Not done / blocked, honestly

No APK, lint report, Gradle test report, generated Room schema, lock files, verification metadata, device run or Logcat review. Localisation, tablet layouts, TalkBack testing and the other Phase 1 findings not listed in section 4 (for example the camera-provider callback race LIF-01, DataStore write-path guard REL-03, process-death state REL-02) are **not addressed in this phase**.

## 6. Your next steps (Windows PowerShell)

1. Extract the ZIP over your tree, but **keep your local `data\schemas\`**. Files changed in this phase (copy these if you prefer): `domain\…\crypto\*`, `domain\…\privacy\*`, `domain\…\library\LibraryModels.kt`, `data\…\db\Mappers.kt`, `data\…\repo\RoomLibraryRepository.kt`, `data\…\backup\*`, `data\…\crypto\*`, `data\…\DataModule.kt`, `app\…\QrStudioApp.kt`, the Scan/Create/Library/Settings feature files, `PayloadDetails.kt`, `PayloadSheet.kt`, `build.gradle.kts`, `gradle\wrapper\gradle-wrapper.properties`, tests and scripts.
2. `.\gradlew.bat :app:assembleOfflineDebug` and send the first errors. If Gradle rejects the wrapper download, the checksum pin needs checking (see `DEPENDENCIES.md`); do not delete it.
3. Then `:domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest`, `:app:lintOfflineDebug :data:lintDebug`, and `scripts\gradle-integrity.ps1`.
4. On a phone: scan a Wi-Fi code and an `otpauth://` code (must not be saved until you tap Save securely; masked until revealed), export an encrypted backup, restore it, change one byte in it and try again (must be rejected), and confirm there is no INTERNET permission (`aapt2 dump permissions`).
