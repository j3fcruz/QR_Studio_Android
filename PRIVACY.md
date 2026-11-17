# Privacy

**Publisher:** PatronHubDevs (add contact details before publishing). **Applies to:** QR Studio 0.1.0, both flavors, as designed.
This document describes the intended behaviour of the source in this repository. It has not been confirmed by running the app, and the
network claims below must be checked on a real build (see "What still needs checking").

## Short version

No account. No ads. No analytics or tracking of our own. Everything is processed and stored on your device. The `offline` build contains no network
permission, so it cannot send anything off the device. The `online` build has network access and uses Google ML Kit, whose documented diagnostics behaviour is explained under "Network".

## What the app stores (on your device only)

| Data | Where | Why | How to delete |
|---|---|---|---|
| Scanned codes (content, format, time) | App-private database | Scan history | Settings → Clear scan history, delete single items, or uninstall |
| Created codes (content, style) | App-private database | Library | Delete items, or uninstall |
| Favorites, folders, titles | App-private database | Library features | As above |
| Settings (theme, defaults, optional API key) | App-private DataStore | Preferences | Uninstall |
| Temporary share copies of PNGs | App cache, wiped on every app start | Sharing | Automatic |

The scan history can be switched off (Settings → "Save scans to library"); scans are then kept only when you tap Save.
Android's automatic cloud backup of app data is **disabled** (`allowBackup=false`).

## Camera and images

The camera runs only while the Scan screen is open. Frames are analysed in memory by the on-device (bundled) ML Kit model and discarded.
They are never recorded, stored or sent. The permission prompt appears only after you tap "Enable camera". Gallery scanning uses the
system Photo Picker: the app sees only the single image you pick, and needs no storage permission.

## Files you create

PNG and SVG exports go to `Pictures/PatronHubDevs QR Studio` and `Download/PatronHubDevs QR Studio` through MediaStore. SVG files deliberately
contain no copy of the encoded text. Backups are written where you choose, as **unencrypted JSON** containing your whole library, including
scanned content such as Wi-Fi passwords. Treat a backup like a password file.

## Clipboard

Copying a Wi-Fi password marks the clip as sensitive on Android 13+, which hides it from clipboard previews.

## Logging

Scanned or generated content is never written to the system log. Events log only formats, lengths and exception class names.

## Network

- **Offline flavor:** the INTERNET and network-state permissions are explicitly removed from the merged manifest (source-level verified; the merged
  manifest of a real build has not been inspected yet). With no network permission, no library inside the app, including ML Kit, can send data.
- **Online flavor:** adds INTERNET for one optional feature. A "Check with Google Safe Browsing" button appears on link results. Nothing is sent until you tap it
  **and** confirm a dialog explaining what is sent: the full link, your own API key and the app name. Google may log the request. The answer is shown separately from the
  on-device heuristics and labelled as third-party advice. This feature has not been tested against the live service.
- **ML Kit is not network-independent.** The scanner uses ML Kit's bundled model, so images are analysed on the device. But Google's own documentation says ML Kit
  SDKs also collect and send diagnostics (device information, package name and version, performance metrics, event and error codes) over HTTPS, use Firebase remote config and
  Firebase installations, and may contact Google servers for fixes, model updates and hardware-compatibility data. Google's terms say the image data itself is not sent.
  Therefore **the online build must not be described as "no analytics" or "network-silent".** It contains a manifest-level attempt to disable ML Kit's usage-metrics transport
  (three components removed, based on a third-party report), whose effect is **unverified** and which does not cover ML Kit's other network paths.
  If strict no-telemetry matters for the online build, replace ML Kit with ZXing-based decoding or verify ML Kit's traffic on a real build with a network monitor first.
- Heuristic URL warnings are computed on the device from the address text alone. They are not threat intelligence and the app says so.

## Third parties

Google ML Kit (barcode scanning, bundled model): image analysis on the device; see the Network section for its diagnostics behaviour when a network permission exists.
ZXing (core) is used locally for generation and for checking readability. In the online flavor, the optional Safe Browsing check contacts Google only after your confirmation.

## What still needs checking (not yet done)

1. The merged manifest of a real offline build (`aapt2 dump permissions`): expected to contain only CAMERA.
2. On a real online build: what ML Kit actually sends (network monitor), and whether the removed transport components change that.
3. The live Safe Browsing request/response behaviour.

## Children, accounts, data sharing

No accounts exist, so there is nothing to share or sell. The app is not directed at children and collects nothing about anyone.
