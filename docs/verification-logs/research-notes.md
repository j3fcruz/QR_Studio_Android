# Research notes (web lookups made 2026-11-15)

Gradle could not resolve any artifact in this sandbox (DNS for Google Maven / Maven Central / Gradle plugin portal fails; see `network-reachability.log`),
so version existence and ML Kit behaviour were checked against documentation found through web search instead. Confidence is stated per item.
None of this is a substitute for a real resolve/build.

| # | Claim established | Source | Confidence |
|---|---|---|---|
| 1 | AGP 8.7.x supports API level 35, needs Gradle >= 8.9 (default 8.9), JDK 17; 8.7.3 exists (fixed-issues list) | developer.android.com/build/releases/agp-8-7-0-release-notes | high (official) |
| 2 | Google's data-disclosure page lists `com.google.mlkit:barcode-scanning` and says ML Kit SDKs collect device info, app info (package name, version), performance metrics, API configuration, event types and error codes "for diagnostics and usage analytics", over HTTPS, and use Firebase remote config and Firebase installations | developers.google.com/ml-kit/android-data-disclosure | high (official) |
| 3 | ML Kit terms: input data (images) is processed fully on-device and not sent to Google; but the APIs "may contact Google servers from time to time" for bug fixes, updated models and hardware-accelerator compatibility, and send metrics about performance and utilisation | Google ML Kit Terms of Service (2022-02-22 text, as copied in the AboutCode licence database) | high on content, medium on currency of the copy |
| 4 | Practical report: `barcode-scanning` pulls in `google-datatransport`, which registers a backend that uploads SDK-usage events when network access exists; removing `TransportBackendDiscovery`, `JobInfoSchedulerService` and `AlarmManagerSchedulerBroadcastReceiver` via `tools:node="remove"` stops it without breaking detection. The Firebase "data collection default disabled" flag is reported as not sufficient | github.com/DocGerd/pantry-tracker release v1.0.0 notes | low-medium (single third-party project, not independently confirmed) |
| 5 | Compose BOM 2024.10.01 exists and maps to material3 1.3.1 / ui 1.7.5 | android/nowinandroid pull request #1683 diff | medium (secondary) |
| 6 | CameraX 1.4.0 reached stable on 2024-10-30; newer stable versions (1.6.x) exist as of mid-2026 | CameraX discussion-group announcement; developer.android.com CameraX release table | high that 1.4.0 exists; version currency per release table |
| 7 | `com.google.mlkit:barcode-scanning:17.3.0` is a coordinate in current use | proandroiddev tutorial snippet | low-medium (secondary) |

Everything else in `gradle/libs.versions.toml` (Room, DataStore, KSP, serialization, coroutines, lifecycle, navigation, activity, core-ktx, test libraries) remains UNVERIFIED.

# QR Shield research notes (web lookups made 2026-11-17)

| # | Claim established | Source | Confidence |
|---|---|---|---|
| 8 | Web Risk Lookup API: `GET https://webrisk.googleapis.com/v1/uris:search?threatTypes=MALWARE&threatTypes=SOCIAL_ENGINEERING&threatTypes=UNWANTED_SOFTWARE&uri=<url-encoded>`; one URL per request; the URL need not be canonicalised; `{}` means "on no requested list"; a match returns `{"threat":{"threatTypes":[...],"expireTime":"..."}}`; `expireTime` is the cache limit: clients must not cache the match past it | cloud.google.com/web-risk/docs/lookup-api and the REST reference | high (official) |
| 9 | Google APIs accept the key as `key=` query parameter or in an `X-Goog-Api-Key` header; QR Shield uses the header so the key never appears in a URL | third-party API wrapper documentation that states Google's behaviour (wiki page for a Web Risk client) | medium |
| 10 | Web Risk pricing/quotas: not verified here. QR Shield enforces its own configurable client-side quota and treats HTTP 429/403 as "unavailable" | n/a | n/a |
| 11 | PhishTank is operated by Cisco Talos; downloadable database `https://data.phishtank.com/data/online-valid.csv(.gz|.bz2)` (JSON/XML also offered); with a registered app key the path is `/data/<app key>/online-valid.csv.gz`; files refresh hourly; without a key only a few downloads per day are allowed; a descriptive User-Agent (`phishtank/<name>`) is required; over-limit requests get HTTP 509; unlimited HEAD requests for the ETag with a key | phishtank.com developer information and API information pages (several mirrors/subdomains returned by search) | high on content, medium on which hostname is canonical |
| 12 | PhishTank CSV columns: `phish_id,url,phish_detail_url,submission_time,verified,verification_time,online,target` | same pages | high |
| 13 | PhishTank's own advice: if you do many lookups, download the database and look up locally. QR Shield therefore does NOT use the per-URL `checkurl` API (it would transmit every scanned URL) | same pages | high |
| 14 | Whether PhishTank currently issues NEW application keys, and the exact terms of use/attribution requirements, were NOT verified. The app credits PhishTank in the UI and notices; the user must check the terms before shipping | n/a | unverified |
