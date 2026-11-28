# Third-party notices

This is a summary prepared from the author's knowledge of each project's licence. **The licence texts themselves are not bundled here and the
licence of each exact version was not checked online** (the network was restricted). Before distributing, take the full licence texts and any
NOTICE files from each project's published artifacts and add them to the release.

| Component | Used for | Licence (as understood) | Notes |
|---|---|---|---|
| ZXing core ("Zebra Crossing") | QR matrix generation; readability verification | Apache License 2.0 | Copyright ZXing authors. Compiled locally from the `zxing-3.5.3` source tag for verification; the Gradle build uses the Maven artifact. |
| AndroidX (Compose, Material 3, Navigation, Lifecycle, Activity, CameraX, Room, DataStore, Core, Test) | UI, camera, storage | Apache License 2.0 | Copyright The Android Open Source Project |
| Material icons (extended set) | Icons | Apache License 2.0 | Copyright Google |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Language runtime, concurrency, JSON | Apache License 2.0 | Copyright JetBrains s.r.o. and contributors |
| Google ML Kit Barcode Scanning (bundled model) | On-device barcode detection | Google's ML Kit terms of service (proprietary SDK; not open source) | Review the current terms at developers.google.com/ml-kit/terms and the Play distribution requirements before publishing. Google documents that ML Kit sends diagnostics and may contact Google servers when network access exists (see PRIVACY.md); the app's offline flavor has no network permission. |
| JUnit 4 (and Hamcrest) | Tests only, not shipped | EPL 1.0 (JUnit); BSD-3-Clause (Hamcrest) | |
| Gradle wrapper | Build | Apache License 2.0 | |

Apache License 2.0 full text: <https://www.apache.org/licenses/LICENSE-2.0>

## Not used

No SECUSO code, name, logo, icon or artwork is used. The launcher icon (`app/src/main/res/drawable/ic_launcher_foreground.xml`) is original artwork for this project.
Google Web Risk (online flavor only, opt-in) is a network service used under its own terms with a key or proxy supplied by the user; no Google client library is bundled for it.
PhishTank (phishtank.com), operated by Cisco Talos Intelligence Group: its public list of verified phishing addresses can be downloaded or imported by the user (opt-in). Phishing data: PhishTank. Its current terms of use and attribution requirements were **not verified**; check them before distributing.
