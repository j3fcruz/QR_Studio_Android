# DBL1 — domain blocklist binary format (format version 1)

All integers big-endian. Producer: `scripts/build_domain_blocklist.py`. Reader: `DomainBlocklistFile.kt` / `DomainBlocklistStore.kt`.
The layout is exact: any truncated, extended or re-ordered file is rejected.

```
offset  size   field
0       4      magic "DBL1"
4       2      format version (1)
6       2      reserved (0)
8       4      recordCount N            (max 8,000,000)
12      4      metaLen                  (max 65,536)
16      8      builtAt, epoch seconds
24      4      hashesOff  (= 40 + metaLen)
28      4      attrsOff   (= hashesOff + 8N)
32      4      trailerOff (= attrsOff + 3N)
36      4      padding (0)
40      metaLen  metadata: UTF-8 "key=value\n" lines
                 dataset, version, built, builder, format=1, source.1=<name> … source.8
hashesOff 8N   hashes: strictly ascending, unsigned. hash = first 8 bytes of SHA-256(ASCII hostname)
attrsOff  3N   attrs[i] for hashes[i]: u16 category mask, u8 source mask (bit k-1 = source.k)
trailerOff 32  SHA-256 over every byte before the trailer
```
Max file size = 40 + 64 KiB + 11·8M + 32 bytes.

## Category bits
| bit | category | default verdict |
|---|---|---|
| 0 | PHISHING | Dangerous |
| 1 | SCAM | Dangerous |
| 2 | MALWARE | Dangerous |
| 3 | THREAT_INTEL | Dangerous |
| 4 | PORNOGRAPHY | Blocked category (user switch, default on) |
| 5 | GAMBLING | Blocked category (user switch, default on) |
| 6 | reserved | — |
| 7 | CONTENT_COMBINED (gambling/porn/fake-news in one list) | Blocked category if porn OR gambling is on |
| 8 | ADVERTISING | Informational (user switch, default off) |
| 9 | TRACKING | Informational (user switch, default off) |
| 10 | GENERAL | Informational |

A record must have a non-empty mask of known bits and only declared sources. Masks are per domain (union over lists); they do not say which list supplied which category.

## Hostname normalisation (builder and app must agree)
Lowercase; strip scheme, userinfo, port, path/query/fragment, trailing dots; IDN → ASCII (IDNA2003, as `java.net.IDN`); labels `[a-z0-9_-]`, ≤63 chars, host ≤253. IP literals are not stored. Shared test vectors: `domain/src/test/resources/domain-blocklist-vectors.json`.

## Lookup
Candidates = the host and each parent suffix, longest first, never a bare TLD, ≤20. Each candidate is hashed and binary-searched with positional reads (no mmap, no in-memory set). A hit on a parent matches every subdomain; the result reports the listed domain, categories and sources.

## Collisions
64-bit prefix: probability of a false match per lookup ≈ N/2^64 ≈ 2·10⁻¹³ at N=4.1M. The builder fails if two different hosts share a hash.

## Import checks (before activation)
size cap → header/layout/metadata → SHA-256 trailer → ascending unique hashes → known non-empty categories → declared sources → same checksum already installed? (no-op) → atomic move over the active file. Any failure keeps the previous list.

## Build
```
python3 scripts/build_domain_blocklist.py merged.csv -o domain-blocklist.dbl --built-at 2026-11-20T08:37:05Z
python3 scripts/build_domain_blocklist.py --verify domain-blocklist.dbl
```
Input CSV needs `url`, `category`, `source` columns (the 8-column PhishTank-layout CSV is accepted but is lossy: its `Other` target cannot distinguish phishing from general lists). Same input + same `--built-at` ⇒ byte-identical output. A `.manifest.json` with record count, format version, SHA-256 and per-category/source counts is written next to the file.
