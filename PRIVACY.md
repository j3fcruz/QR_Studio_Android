# Privacy

**Publisher:** PatronHubDevs (add contact details before publishing). **Applies to:** QR Studio 0.1.0, both flavors, as designed.
This document describes the intended behaviour of the source in this repository. It has not been confirmed by running the app, and the
network claims below must be checked on a real build (see "What still needs checking").

## Short version

No account. No ads. No analytics or tracking of our own. Everything is processed and stored on your device. The `offline` build contains no network
permission, so it cannot send anything off the device. The `online` build has network access and uses Google ML Kit, whose documented diagnostics behaviour is explained under "Network".

## What the app stores (on your device only)

| Data | Where | How it is protected | How to delete |
|---|---|---|---|
| Ordinary scanned codes (content, format, time) | App-private database | **Not encrypted** (protected only by Android's app sandbox). Not secret content, but readable by anyone with root or a forensic image of the device | Settings → Clear scan history, delete items, or uninstall |
| **Sensitive** scans and created codes (see below) | App-private database, `content` column | **Encrypted** with AES-256-GCM using a non-extractable Android Keystore key; each value is bound to its row | Delete the item, or uninstall |
| Titles, favorites, folders | App-private database | Not encrypted. Titles of sensitive items are neutral ("One-time-password code") or only the Wi-Fi network name | As above |
| Settings (theme, defaults) | App-private DataStore | Not encrypted (no secrets) | Uninstall |
| QR Shield settings | Separate app-private DataStore | Switches and addresses are plain; **API key, proxy token and PhishTank key are Keystore-encrypted tokens** and are never displayed again | Uninstall |
| PhishTank list | App-private file | Hashes of addresses only (no readable URLs) | Delete in settings, or uninstall |
| Temporary share copies of PNGs | App cache, wiped on every app start | Not encrypted | Automatic |

### What counts as sensitive, and what happens to it

Wi-Fi codes that carry a password, `otpauth://` and `otpauth-migration://` one-time-password codes, payment and crypto-wallet requests (`bitcoin:`, `ethereum:`, `lightning:`, `upi:`, WalletConnect `wc:` and similar),
links with login details or a token/secret/password/API-key parameter, Wi-Fi codes the app cannot parse, and any text imitating the app's own encrypted-storage marker. Open Wi-Fi networks and ordinary links are not sensitive.
This is a pattern list, not a guarantee: a secret in a shape the list does not know is treated as ordinary content.

- A sensitive scan is **shown but never saved automatically**, even when "Save ordinary scans to library" is on. Saving it is an explicit tap on "Save securely", after which it is stored encrypted.
- On screen, secret values are masked until you choose to show them; copying a sensitive result marks the clipboard entry as sensitive (hidden from clipboard previews on Android 13+).
- Sensitive items are not searchable by content (only by title), because the content is encrypted.
- If encryption is unavailable on a device, saving a sensitive item **fails with a message**; the app never falls back to plaintext.
- The Keystore key belongs to this app on this device. After a reinstall, a device change or a lost key, encrypted items show as unreadable and can only be deleted. Use an encrypted backup to move them.
- Items stored in plaintext by an earlier build are encrypted at the next app start if they classify as sensitive.
- Content is in memory in plaintext while it is displayed. In continuous scanning mode, scans (including sensitive ones) stay in the on-screen list in memory until you leave the screen; they are not stored.
- Android's automatic cloud backup of app data is **disabled** (`allowBackup=false`).
- The encryption design has not been reviewed by an independent cryptography specialist, and it has not yet been run on a real device (see VERIFICATION_REPORT.md).

## Camera and images

The camera runs only while the Scan screen is open. Frames are analysed in memory by the on-device (bundled) ML Kit model and discarded.
They are never recorded, stored or sent. The permission prompt appears only after you tap "Enable camera". Gallery scanning uses the
system Photo Picker: the app sees only the single image you pick, and needs no storage permission.

## Files you create

PNG and SVG exports go to `Pictures/PatronHubDevs QR Studio` and `Download/PatronHubDevs QR Studio` through MediaStore. They are ordinary public files. SVG files contain no copy of the encoded text.

**Backups** are written where you choose, and you must choose a protection level every time:

- **Encrypted (recommended):** everything, including sensitive items, is encrypted with a password you pick (at least 10 characters). The file uses AES-256-GCM with a key derived from your password by PBKDF2-HMAC-SHA256 (600,000 iterations, random salt and IV per file); the header is authenticated, so any modification is detected. **If you forget the password nobody can recover the file.** PBKDF2 is not memory-hard, so a short or common password can still be guessed offline: use a long passphrase.
- **Unencrypted:** **not protected in any way.** Sensitive items are left out, and the app tells you how many.

Restoring checks the whole file (decryption, structure, sizes, ids) before the database is changed, and applies it in a single transaction. A wrong password and a modified file look the same by design, and neither changes anything. Sensitive items in a restored file are encrypted again with this device's key.

## Clipboard

Copying a Wi-Fi password, or anything classified as sensitive, marks the clip as sensitive on Android 13+, which hides it from clipboard previews. Ordinary content is copied without the flag.

## Logging

Scanned or generated content is never written to the system log. Events log only formats, lengths and exception class names; a static check and unit tests enforce this for the log helper.

## Network

- **Offline flavor:** the INTERNET and network-state permissions are explicitly removed from the merged manifest (source-level verified; the merged
  manifest of a real build has not been inspected yet). With no network permission, no library inside the app, including ML Kit, can send data.
- **Online flavor:** adds INTERNET for QR Shield only. Nothing is sent until you turn online checks on **and** accept a disclosure; an automatic check after each scan is a separate switch, off by default.
  Web Risk requests carry the address (credentials and fragment removed; the query removed when it looks like it holds a secret) to Google, either directly with your own key in a header, or to a proxy you operate.
  Google or your proxy operator may log them. The PhishTank list download sends no scanned address (PhishTank sees your network address and an optional application key).
- **ML Kit is not network-independent.** The scanner uses ML Kit's bundled model, so images are analysed on the device. But Google's own documentation says ML Kit
  SDKs also collect and send diagnostics (device information, package name and version, performance metrics, event and error codes) over HTTPS, use Firebase remote config and
  Firebase installations, and may contact Google servers for fixes, model updates and hardware-compatibility data. Google's terms say the image data itself is not sent.
  Therefore **the online build must not be described as "no analytics" or "network-silent".** It contains a manifest-level attempt to disable ML Kit's usage-metrics transport
  (three components removed, based on a third-party report), whose effect is **unverified** and which does not cover ML Kit's other network paths.
  If strict no-telemetry matters for the online build, replace ML Kit with ZXing-based decoding or verify ML Kit's traffic on a real build with a network monitor first.
- Heuristic URL warnings are computed on the device from the address text alone. They are not threat intelligence and the app says so.

## Opening links

Nothing is opened without your permission, and a link from a scan needs two explicit taps (permission, then the final button after a warning). The optional "check the link first" step (online build only) sends the full link to a third-party
service only after you tap it and confirm; the offline build has no such step. See "Network" above for what the online build can send.

## QR Shield

- Local analysis never leaves the device. Scanned addresses are never opened or fetched by the app, and QR images are never uploaded. No accounts, no analytics.
- Online checks (online build): off by default; need the switch plus an accepted disclosure; the automatic check is a separate default-off switch. What is sent: the address without credentials and fragment (and without its query if it looks secret-bearing) to Google Web Risk, or to your proxy. Cached answers are held in memory under hashed keys until they expire, never as readable addresses.
- Credentials: stored only as Keystore-encrypted tokens bound to their field; if encryption is unavailable nothing is saved (no plaintext fallback). They are never logged, never shown after saving, and not in the APK. A key typed into a phone app can be extracted from that phone, so restrict it in Google Cloud, or use a proxy that holds the key.
- Logging: shield code does not log; the reference proxy logs fixed event names only.
- PhishTank: only its downloadable list is used (hashes stored); its per-URL API is deliberately not used because it would send every scanned address. Attribution: PhishTank (phishtank.com), operated by Cisco Talos.
- Backups do not include the threat list or shield credentials.

## About screen

Settings → About shows version and publisher information that is built into the app; it makes no network request. The two website addresses open in your browser only when you tap them,
and the app itself sends nothing. (The websites are outside this app and have their own privacy practices; the product site's availability has not been checked.)

## Third parties

Google ML Kit (barcode scanning, bundled model): image analysis on the device; see the Network section for its diagnostics behaviour when a network permission exists.
ZXing (core) is used locally for generation and for checking readability. In the online flavor, the optional Web Risk check contacts Google (or your proxy) only after you have turned online checks on and accepted the disclosure; the PhishTank download contacts data.phishtank.com only after you opt in.

## What still needs checking (not yet done)

1. The merged manifest of a real offline build (`aapt2 dump permissions`): expected to contain only CAMERA.
2. On a real online build: what ML Kit actually sends (network monitor), and whether the removed transport components change that.
3. The live Web Risk and PhishTank behaviour (tested only against mocks and local servers), including quotas, pricing and PhishTank's current terms and key issuance.

## Children, accounts, data sharing

No accounts exist, so there is nothing to share or sell. The app is not directed at children and collects nothing about anyone.
