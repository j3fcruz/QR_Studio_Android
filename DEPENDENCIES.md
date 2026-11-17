# Dependencies

## Status: mostly UNVERIFIED (no Gradle resolution possible here)

A real `./gradlew :app:assembleOfflineDebug` was run (Gradle 8.10.2) and **failed at the first step**: the Android Gradle Plugin could not be resolved because DNS for
`dl.google.com`, `maven.google.com`, `repo.maven.apache.org` and `plugins.gradle.org` fails in the build sandbox (`docs/verification-logs/network-reachability.log`,
`gradle-assembleOfflineDebug.log`). That is an environment limit, not evidence about the versions. Nothing was downloaded from Maven, so **no artifact was resolved or compiled against**.
Some existence and compatibility facts were checked in documentation instead; the evidence and its strength are in `docs/verification-logs/research-notes.md`.
Newer stable releases exist for several libraries (for example CameraX is at 1.6.x); versions were deliberately **not** bumped because a bump could not be build-tested.

| Library | Version in catalog | Evidence |
|---|---|---|
| Gradle | 8.10.2 | **Executed**: distribution downloaded from GitHub releases, `gradle --version` runs; AGP 8.7 needs >= 8.9 (official notes) |
| Android Gradle Plugin | 8.7.3 | Exists and supports API 35, JDK 17 (official release notes). **Not resolved**, so not compiled with |
| Kotlin / Compose compiler plugin | 2.0.21 | **Executed**: compiler 2.0.21 compiled and tested the pure modules |
| KSP | 2.0.21-1.0.28 | unverified |
| kotlinx.coroutines | 1.9.0 | unverified (local runs used the older jar bundled with the Kotlin compiler) |
| kotlinx.serialization-json | 1.7.3 | unverified |
| Compose BOM | 2024.10.01 | Exists, maps to material3 1.3.1 / ui 1.7.5 (secondary source). Not resolved |
| Activity-Compose / Navigation-Compose / Lifecycle | 1.9.3 / 2.8.4 / 2.8.7 | unverified |
| CameraX | 1.4.0 | Stable release announced 2024-10-30 (official group). Not resolved; newer 1.6.x exists |
| ML Kit barcode-scanning (bundled) | 17.3.0 | Coordinate seen in a tutorial (secondary). Not resolved. Network behaviour documented by Google, see PRIVACY.md |
| ZXing core | 3.5.3 | **Executed**: source of tag `zxing-3.5.3` compiled with javac and used by 30 tests; Maven coordinates not checked |
| Room / DataStore / core-ktx | 2.6.1 / 1.1.1 / 1.15.0 | unverified |
| JUnit 4 and AndroidX Test | 4.13.2 and others | unverified (a local stand-in was used) |

## Compatibility assumptions (from recollection, unchecked)

- AGP 8.7.x requires Gradle 8.9 or newer, and supports `compileSdk 35`.
- Kotlin 2.0.x uses the built-in `org.jetbrains.kotlin.plugin.compose` plugin; KSP's version prefix must equal the Kotlin version.
- ML Kit and CameraX 1.4 both support `minSdk 21+`; this project uses 29.
- Compose BOM 2024.10.01 maps to Material 3 1.3.1. Some icon names (for example `Icons.Rounded.Dangerous`) and opt-in annotations were written from memory.

## How to verify (once you have network access)

```bash
./gradlew :app:dependencies --configuration offlineDebugRuntimeClasspath   # does everything resolve?
./gradlew :app:assembleOfflineDebug                                        # does it compile?
```
Then check each coordinate on <https://maven.google.com> / <https://central.sonatype.com>, read the release notes of anything you bump,
and bump Kotlin/KSP/Compose-plugin together.

## Network-service assumption

The online flavor's Safe Browsing request/response shape (`v4/threatMatches:find`) is from memory of the public documentation; the service's current
availability, terms and any v5 replacement were not checked. It is covered only by unit tests of the codec against that assumed shape.

## Tools used only for local verification (not shipped)

Kotlin 2.0.21 compiler (GitHub release), ZXing 3.5.3 source (GitHub tag, compiled locally), a JDK 21 installed from the OS package manager,
and the minimal JUnit stand-in in `scripts/minijunit`.
