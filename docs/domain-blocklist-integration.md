# Domain blocklist — integration notes

Two stores, one verdict pipeline:
| | PhishTank list | Domain blocklist |
|---|---|---|
| Content | individually community-verified phishing URLs | ~4.1M domains from public community lists |
| Match | exact URL | exact host or parent domain |
| Engine id | `phishtank-list` | `domain-blocklist` |
| Wording | "verified phishing" | "blocklist listing, not an individually verified phishing report" |

Flow: `SecurityScanUseCase` → engines → `ThreatAssessmentEngine`. Verdicts: Phishing/Scam/Malware/Threat-intel → Dangerous; Porn/Gambling (switches on) → Blocked category; Ads/Tracking → informational only. A blocked category is never reported as phishing and is NOT unlocked by "Allow opening links confirmed dangerous" (turn the category off instead).

Files: `domain/.../shield/DomainBlocklist{Model,File,Store,Importer,Engine}.kt`; app: `ShieldDomainBlocklistController`, `AppContainer`, `QRShieldViewModel`, `ShieldScreen` (Security settings → Domain blocklist). Storage: `filesDir/threat-intel/domain-blocklist.dbl`. Import is a file picker; nothing is downloaded.

Using the data: build one `.dbl` (see format doc), put it on the phone, Security settings → Import. Do not import the 105 CSV chunks; the CSV is only builder input. The PhishTank CSV (`phishtank_online-valid.csv.gz`) goes to the PhishTank importer as one file.
