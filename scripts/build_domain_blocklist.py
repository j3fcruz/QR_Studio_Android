#!/usr/bin/env python3
"""Offline builder for the QR Shield domain blocklist binary (format DBL1).

Reads the merged blocklist CSV (columns include `url`, `category`, `source`; `url` may be a bare hostname or
`http://host/`), normalises and de-duplicates hostnames, and writes a sorted binary file the Android app can
memory-map and binary-search without parsing CSV. See docs/domain-blocklist-format.md for the byte layout.

    python3 scripts/build_domain_blocklist.py INPUT.csv [INPUT2.csv ...] -o out/domain-blocklist.dbl \
        --built-at 2026-11-20T08:37:05Z
    python3 scripts/build_domain_blocklist.py --verify out/domain-blocklist.dbl [--against INPUT.csv]

Reproducible: the same inputs + the same --built-at (or SOURCE_DATE_EPOCH) give byte-identical output.
Standard library only.
"""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import hashlib
import json
import os
import re
import struct
import sys
from array import array
from collections import Counter

FORMAT_VERSION = 1
MAGIC = b"DBL1"
HEADER_SIZE = 40
TRAILER_SIZE = 32
MAX_META = 64 * 1024
MAX_SOURCES = 8
BUILDER_VERSION = "1.0.0"

# Category bits. MUST match ThreatCategory in domain/.../shield/DomainBlocklistModel.kt.
CATEGORY_BITS = {
    "PHISHING": 0, "SCAM": 1, "MALWARE": 2, "THREAT_INTEL": 3, "PORNOGRAPHY": 4, "GAMBLING": 5,
    "RESERVED_6": 6,  # unused in format 1; reserved (formerly planned FAKE_NEWS)
    "CONTENT_COMBINED": 7, "ADVERTISING": 8, "TRACKING": 9, "GENERAL": 10,
}
KNOWN_MASK = sum(1 << b for n, b in CATEGORY_BITS.items() if not n.startswith("RESERVED"))

# Source-file category token -> category name. Tokens come from the merged CSV's `category` column.
TOKEN_MAP = {
    "phishing": "PHISHING", "scam": "SCAM", "malware": "MALWARE", "threat-intel": "THREAT_INTEL",
    "porn": "PORNOGRAPHY", "pornography": "PORNOGRAPHY", "gambling": "GAMBLING",
    # StevenBlack's combined extension lists gambling, porn and fake-news hosts together; the file does not say which
    # one a given host is, so it is kept as its own category instead of being guessed.
    "gambling/porn/fakenews": "CONTENT_COMBINED",
    "advertising": "ADVERTISING", "ads": "ADVERTISING", "tracking": "TRACKING", "trackers": "TRACKING",
    "nextdns-recommended": "GENERAL",
}
# Lossy fallback for the 8-column PhishTank-layout CSV (target column): 'Other' hides phishing vs general lists.
TARGET_MAP = {"scam": "SCAM", "gambling": "GAMBLING", "pornography": "PORNOGRAPHY", "threat intel": "THREAT_INTEL",
              "gambling/porn/fakenews": "CONTENT_COMBINED", "other": "GENERAL"}
SOURCE_URL_HINTS = {"github.com/mitchellkrogza/phishing.database": "Phishing.Database", "github.com/hagezi/dns-blocklists": "HaGeZi",
                    "github.com/blocklistproject/lists": "BlockListProject", "github.com/stevenblack/hosts": "StevenBlack"}

LABEL_RE = re.compile(r"^[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?$")
IPV4_RE = re.compile(r"^\d{1,3}(\.\d{1,3}){3}$")


def normalize_host(raw: str):
    """Returns (host, reason). host is lowercase ASCII (IDNA2003, like java.net.IDN) or None with a reason code."""
    h = raw.strip().lower()
    m = re.match(r"^[a-z][a-z0-9+.-]*://(?:[^/@]*@)?([^/:?#]+)", h)
    if m:
        h = m.group(1)
    h = h.rstrip(".")
    if not h:
        return None, "empty"
    if h.startswith("["):
        return None, "ip"
    if not h.isascii():
        try:
            h = h.encode("idna").decode("ascii")
        except UnicodeError:
            return None, "malformed"
    if IPV4_RE.match(h):
        return None, "ip"
    if len(h) > 253 or "." not in h:
        return None, "malformed"
    labels = h.split(".")
    if not all(LABEL_RE.match(l) for l in labels):
        return None, "malformed"
    if labels[-1].isdigit():
        return None, "ip"
    return h, None


def host_hash(host: str) -> int:
    return int.from_bytes(hashlib.sha256(host.encode("ascii")).digest()[:8], "big")


def sha256_file(path: str) -> str:
    d = hashlib.sha256()
    with open(path, "rb") as f:
        for blk in iter(lambda: f.read(1 << 20), b""):
            d.update(blk)
    return d.hexdigest()


def parse_built_at(value):
    if value:
        v = value.replace("Z", "+00:00")
        t = dt.datetime.fromisoformat(v)
        if t.tzinfo is None:
            t = t.replace(tzinfo=dt.timezone.utc)
        return int(t.timestamp())
    if os.environ.get("SOURCE_DATE_EPOCH"):
        return int(os.environ["SOURCE_DATE_EPOCH"])
    raise SystemExit("error: pass --built-at (ISO 8601) or set SOURCE_DATE_EPOCH so the build is reproducible")


def rows(path):
    """Yields (hostish, category_names:set, sources:list, skipped_reason|None) for each CSV row."""
    csv.field_size_limit(1 << 30)
    with open(path, newline="", encoding="utf-8", errors="replace") as f:
        r = csv.DictReader(f)
        cols = [c.strip().lower() for c in (r.fieldnames or [])]
        r.fieldnames = cols
        if "url" not in cols:
            raise SystemExit(f"error: {path}: no 'url' column")
        merged = "category" in cols and "source" in cols
        if not merged and "target" not in cols:
            raise SystemExit(f"error: {path}: need either category+source columns or a PhishTank-layout target column")
        for row in r:
            if merged:
                src = [s.strip() for s in row["source"].split(";") if s.strip()]
                toks = [t.strip().lower() for t in row["category"].split(";") if t.strip()]
                cats, unknown = set(), []
                for t in toks:
                    (cats.add(TOKEN_MAP[t]) if t in TOKEN_MAP else unknown.append(t))
                yield row["url"], cats, src, unknown
            else:
                detail = (row.get("phish_detail_url") or "").lower()
                if "phishtank.com" in detail:
                    yield row["url"], set(), ["PhishTank"], []
                    continue
                src = next((n for k, n in SOURCE_URL_HINTS.items() if k in detail), None)
                cat = TARGET_MAP.get((row.get("target") or "").strip().lower())
                yield row["url"], ({cat} if cat else set()), ([src] if src else []), ([] if cat else [row.get("target", "")])


def build(args):
    built_at = parse_built_at(args.built_at)
    skip = Counter()
    unknown_tokens = Counter()
    hashes, cats, srcs = array("Q"), array("H"), array("B")
    source_names = []  # stable, sorted after pass 1
    pending = []  # (hash, mask, source-name-list) kept compact below
    # Pass 1: collect sources so bit assignment is deterministic.
    seen_sources = set()
    total_rows = 0
    for path in args.inputs:
        for _, _, s, _ in rows(path):
            seen_sources.update(s)
    seen_sources.discard("PhishTank")  # PhishTank has its own store
    source_names = sorted(seen_sources)
    if len(source_names) > MAX_SOURCES:
        raise SystemExit(f"error: {len(source_names)} sources > {MAX_SOURCES}")
    sbit = {n: 1 << i for i, n in enumerate(source_names)}
    cat_counts, src_counts = Counter(), Counter()
    # Pass 2: build records.
    for path in args.inputs:
        for hostish, cset, slist, unknown in rows(path):
            total_rows += 1
            if slist and all(x == "PhishTank" for x in slist):
                skip["phishtank_excluded"] += 1  # PhishTank has its own exact-URL store in the app
                continue
            slist = [x for x in slist if x != "PhishTank"]
            host, why = normalize_host(hostish)
            if host is None:
                skip[why] += 1
                continue
            for u in unknown:
                unknown_tokens[u] += 1
            if unknown and not args.lenient:
                raise SystemExit(f"error: unknown category token(s) {sorted(set(unknown))}; map them in TOKEN_MAP or use --lenient (maps to GENERAL)")
            if unknown:
                cset = set(cset) | {"GENERAL"}
            if not cset:
                skip["no_category"] += 1
                continue
            if not slist:
                skip["no_source"] += 1
                continue
            mask = 0
            for c in cset:
                mask |= 1 << CATEGORY_BITS[c]
            smask = 0
            for s in slist:
                smask |= sbit[s]
            hashes.append(host_hash(host))
            cats.append(mask)
            srcs.append(smask)
    n_in = len(hashes)
    order = sorted(range(n_in), key=hashes.__getitem__)
    out_h, out_c, out_s = array("Q"), array("H"), array("B")
    merged_equal_hash = 0
    for i in order:
        if out_h and out_h[-1] == hashes[i]:
            out_c[-1] |= cats[i]
            out_s[-1] |= srcs[i]
            merged_equal_hash += 1
        else:
            out_h.append(hashes[i]); out_c.append(cats[i]); out_s.append(srcs[i])
    del hashes, cats, srcs, order
    dup_hosts = collisions = 0
    if merged_equal_hash:
        dup_hosts, collisions = classify_equal_hashes(args.inputs, out_h, merged_equal_hash)
    n = len(out_h)
    for c, s in zip(out_c, out_s):
        for name, b in CATEGORY_BITS.items():
            if c >> b & 1 and not name.startswith("RESERVED"):
                cat_counts[name] += 1
        for name, bit in sbit.items():
            if s & bit:
                src_counts[name] += 1
    if n == 0:
        raise SystemExit("error: no records survived normalisation")

    meta_lines = [f"dataset={args.dataset_name}", f"version={args.dataset_version or dt.datetime.fromtimestamp(built_at, dt.timezone.utc).strftime('%Y.%m.%d')}",
                  f"built={dt.datetime.fromtimestamp(built_at, dt.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')}", f"builder={BUILDER_VERSION}", f"format={FORMAT_VERSION}"]
    meta_lines += [f"source.{i}={name}" for i, name in enumerate(source_names)]
    meta = ("\n".join(meta_lines) + "\n").encode("utf-8")
    if len(meta) > MAX_META:
        raise SystemExit("error: metadata too large")
    hashes_off = HEADER_SIZE + len(meta)
    attrs_off = hashes_off + 8 * n
    trailer_off = attrs_off + 3 * n
    header = (MAGIC + struct.pack(">HHIIqIII", FORMAT_VERSION, 0, n, len(meta), built_at, hashes_off, attrs_off, trailer_off) + b"\0\0\0\0")
    assert len(header) == HEADER_SIZE, len(header)
    if sys.byteorder == "little":
        out_h.byteswap(); out_c.byteswap()
    hbytes = out_h.tobytes()
    abytes = bytearray(3 * n)  # per record: u16 BE category mask, u8 source mask
    cb = out_c.tobytes()
    abytes[0::3] = cb[0::2]
    abytes[1::3] = cb[1::2]
    abytes[2::3] = out_s.tobytes()
    body = header + meta + hbytes + bytes(abytes)
    trailer = hashlib.sha256(body).digest()
    tmp = args.output + ".tmp"
    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    with open(tmp, "wb") as f:
        f.write(body); f.write(trailer)
    os.replace(tmp, args.output)

    problems = verify(args.output, quiet=True)
    if problems:
        raise SystemExit("error: self-verification failed: " + "; ".join(problems))
    manifest = {
        "format": "DBL1", "format_version": FORMAT_VERSION, "dataset": args.dataset_name, "version": meta_lines[1].split("=", 1)[1],
        "built_at": meta_lines[2].split("=", 1)[1], "record_count": n, "size_bytes": len(body) + TRAILER_SIZE,
        "file_sha256": sha256_file(args.output), "content_sha256": trailer.hex(),
        "sources": [{"name": nme, "bit": 1 << i, "records": src_counts[nme]} for i, nme in enumerate(source_names)],
        "categories": {k: cat_counts[k] for k in sorted(cat_counts)},
        "inputs": [{"file": os.path.basename(p), "sha256": sha256_file(p)} for p in args.inputs],
        "input_rows": total_rows, "skipped": dict(sorted(skip.items())), "duplicate_hosts_merged": dup_hosts, "hash_collisions_merged": collisions,
        "unknown_category_tokens": dict(sorted(unknown_tokens.items())), "builder_version": BUILDER_VERSION,
        "notes": "Category and source masks are per domain (the union across the lists that contain it); they do not say which list supplied which category.",
    }
    mpath = os.path.splitext(args.output)[0] + ".manifest.json"
    with open(mpath, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2, sort_keys=True); f.write("\n")
    print(f"wrote {args.output}: {n} records, {manifest['size_bytes']} bytes, sha256 {manifest['file_sha256']}")
    print(f"wrote {mpath}; skipped={dict(skip)}; merged duplicate hosts={dup_hosts}, 64-bit hash collisions={collisions}")


def classify_equal_hashes(paths, final_hashes, expected):
    """Second pass over the input: separates genuine duplicate hosts from 64-bit hash collisions between different hosts.
    Returns (duplicate_hosts_merged, collision_merges). Only hashes that occur more than once are tracked."""
    first, distinct = {}, {}
    for path in paths:
        for hostish, cset, slist, unknown in rows(path):
            host, _why = normalize_host(hostish)
            if host is None:
                continue
            h = host_hash(host)
            if h not in first:
                first[h] = host
            elif first[h] != host or h in distinct:
                distinct.setdefault(h, {first[h]}).add(host)
    collision_merges = sum(len(v) - 1 for v in distinct.values())
    return max(expected - collision_merges, 0), collision_merges


def verify(path, against=None, quiet=False):
    """Independent integrity check of a DBL1 file. Returns a list of problems (empty = OK)."""
    problems = []
    data = open(path, "rb").read()
    if len(data) < HEADER_SIZE + TRAILER_SIZE or data[:4] != MAGIC:
        return ["bad magic or too short"]
    ver, _, n, mlen, built, hoff, aoff, toff = struct.unpack(">HHIIqIII", data[4:36])
    if ver != FORMAT_VERSION:
        problems.append(f"unsupported format_version {ver}")
    if mlen > MAX_META or hoff != HEADER_SIZE + mlen or aoff != hoff + 8 * n or toff != aoff + 3 * n or len(data) != toff + TRAILER_SIZE:
        return problems + ["offsets/length inconsistent"]
    if hashlib.sha256(data[:toff]).digest() != data[toff:]:
        problems.append("trailer SHA-256 mismatch")
    prev = -1
    for i in range(n):
        h = int.from_bytes(data[hoff + 8 * i:hoff + 8 * i + 8], "big")
        if h <= prev:
            problems.append(f"hashes not strictly ascending at record {i}")
            break
        prev = h
        mask = int.from_bytes(data[aoff + 3 * i:aoff + 3 * i + 2], "big")
        if mask == 0 or mask & ~KNOWN_MASK:
            problems.append(f"bad category mask {mask:#x} at record {i}")
            break
    if against and not problems:
        import random
        rng = random.Random(1234)
        sample = []
        for hostish, cset, slist, _ in rows(against):
            if slist and all(x == "PhishTank" for x in slist):
                continue  # PhishTank rows live in the exact-URL store, not here
            host, _w = normalize_host(hostish)
            if host and (slist or cset) and rng.random() < 0.0005:
                sample.append(host)
        hs = [data[hoff + 8 * i:hoff + 8 * i + 8] for i in range(n)]
        import bisect
        for host in sample[:2000]:
            k = hashlib.sha256(host.encode("ascii")).digest()[:8]
            j = bisect.bisect_left(hs, k)
            if j >= n or hs[j] != k:
                problems.append(f"sampled host missing from output: {host}")
        if not quiet:
            print(f"checked {min(len(sample), 2000)} sampled input hosts against the output")
    return problems


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("inputs", nargs="*", help="merged blocklist CSV file(s)")
    ap.add_argument("-o", "--output", default="domain-blocklist.dbl")
    ap.add_argument("--built-at", help="ISO-8601 build time (UTC) recorded in the file; default SOURCE_DATE_EPOCH")
    ap.add_argument("--dataset-name", default="QR Studio domain blocklist")
    ap.add_argument("--dataset-version", default=None)
    ap.add_argument("--lenient", action="store_true", help="map unknown category tokens to GENERAL instead of failing")
    ap.add_argument("--verify", metavar="FILE", help="verify an existing .dbl and exit")
    ap.add_argument("--against", metavar="CSV", help="with --verify: also confirm a random sample of CSV hosts is present")
    a = ap.parse_args(argv)
    if a.verify:
        p = verify(a.verify, a.against)
        print("OK" if not p else "FAILED:\n  " + "\n  ".join(p))
        return 1 if p else 0
    if not a.inputs:
        ap.error("no input CSV given")
    build(a)
    return 0


if __name__ == "__main__":
    sys.exit(main())
