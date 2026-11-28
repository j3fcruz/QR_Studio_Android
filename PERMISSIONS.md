# Permissions

Source of truth: `app/src/main/AndroidManifest.xml` plus the flavor manifests. Checked by `scripts/check-sources.py` (source level, **passing**)
and `ManifestPermissionsTest` (inspects the merged, installed manifest; **written, not yet run: needs a device/emulator**).

| Permission / feature | Flavor | Why | How it is used |
|---|---|---|---|
| `android.permission.CAMERA` | both | Read codes live | Declared, but requested at runtime only after the user taps "Enable camera". Handles first request, denial with rationale, and permanent denial (offers app settings). The app works without it: gallery scanning, creating, library and settings stay available. |
| `uses-feature camera`, `camera.autofocus` | both | Store filtering | `required="false"`, so camera-less devices can still install. |
| `android.permission.INTERNET` | **online only** | QR Shield's optional Web Risk check and threat-list download (both opt-in) | Absent from the offline flavor: `tools:node="remove"` in `app/src/offline/AndroidManifest.xml` strips it (and `ACCESS_NETWORK_STATE`) even if a library adds them. Used only after explicit user confirmation. |
| `<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | both | Added by AndroidX at merge time | An internal signature-level permission, not a user-facing one. Allowed explicitly in the test. |

## Deliberately not requested

- **Storage / media permissions** (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`, `READ_MEDIA_*`): gallery access uses the Photo Picker; exports use MediaStore
  (scoped storage); backups use the Storage Access Framework (the user picks the file). `minSdk 29` makes this possible without fallbacks.
- **`VIBRATE`**: haptic feedback uses Compose's `HapticFeedback`, which needs no permission.
- Location, contacts, calendar, microphone, notifications, accounts: not used. "Add contact" / "Add to calendar" / "Open dialer" / "Compose SMS/email" only
  *launch the relevant app* with prefilled data; the app itself never reads or writes those stores and never calls or sends.

## Encryption and permissions

The Android Keystore and `javax.crypto` need no permission, and the privacy remediation added none (checked statically and by `ManifestPermissionsTest`, which still has to run on a device).

## ML Kit and the manifest

The offline manifest removes INTERNET and ACCESS_NETWORK_STATE even if ML Kit or another library declares them. The online manifest additionally removes three
google-datatransport components (ML Kit's usage-metrics pipeline) as defence in depth; this is based on a third-party report and is unverified (see `docs/verification-logs/research-notes.md`).

## Other exposure

- `FileProvider` is `exported="false"` and exposes only `cache/shared/` (wiped at every start), for sharing a PNG.
- `allowBackup="false"`, `usesCleartextTraffic="false"`.
- One exported component: `MainActivity` (the launcher).

## How to verify on a real build

```bash
aapt2 dump permissions app/build/outputs/apk/offline/debug/app-offline-debug.apk    # expect only CAMERA (+ the internal DYNAMIC_RECEIVER one)
./gradlew :app:connectedOfflineDebugAndroidTest --tests '*ManifestPermissionsTest'
```
