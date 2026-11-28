#!/usr/bin/env python3
"""Tests for build_domain_blocklist.py. Run: python3 -m unittest scripts/test_build_domain_blocklist.py  (standard library only)."""
import csv, hashlib, json, os, struct, sys, tempfile, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import build_domain_blocklist as B

RES = os.path.join(HERE, "..", "domain", "src", "test", "resources")
HDR = ["phish_id", "url", "phish_detail_url", "submission_time", "verified", "verification_time", "online", "target", "category", "source"]


def write_csv(path, rows, header=HDR):
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, lineterminator="\n"); w.writerow(header)
        for r in rows:
            w.writerow(r)


def merged(rows):
    return [["", u, "", "", "", "", "", "", c, s] for u, c, s in rows]


class BuilderTest(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()

    def build(self, rows, name="out.dbl", extra=None, header=HDR, raw_rows=None):
        src = os.path.join(self.d, "in.csv")
        write_csv(src, raw_rows if raw_rows is not None else merged(rows), header)
        out = os.path.join(self.d, name)
        rc = B.main([src, "-o", out, "--built-at", "2026-11-20T00:03:39Z"] + (extra or []))
        self.assertEqual(rc, 0)
        return out

    def records(self, path):
        data = open(path, "rb").read()
        ver, _, n, mlen, built, hoff, aoff, toff = struct.unpack(">HHIIqIII", data[4:36])
        out = {}
        for i in range(n):
            h = data[hoff + 8 * i:hoff + 8 * i + 8]
            out[h.hex()] = (int.from_bytes(data[aoff + 3 * i:aoff + 3 * i + 2], "big"), data[aoff + 3 * i + 2])
        return out

    # ---- hostnames / vectors shared with the Kotlin tests ----
    def test_normalization_and_hash_vectors_match_the_kotlin_side(self):
        v = json.load(open(os.path.join(RES, "domain-blocklist-vectors.json"), encoding="utf-8"))
        for raw, expected in v["normalize"]:
            self.assertEqual(B.normalize_host(raw)[0], expected, raw)
        for host, hexv in v["hashes"].items():
            self.assertEqual(f"{B.host_hash(host):016x}", hexv, host)

    # ---- building ----
    def test_basic_build_is_sorted_verified_and_has_a_manifest(self):
        out = self.build([("a.example", "phishing", "HaGeZi"), ("b.example", "porn", "BlockListProject"), ("c.example", "gambling/porn/fakenews", "StevenBlack")])
        self.assertEqual(B.verify(out), [])
        m = json.load(open(os.path.splitext(out)[0] + ".manifest.json"))
        self.assertEqual(m["record_count"], 3); self.assertEqual(m["format_version"], 1)
        self.assertEqual(m["file_sha256"], B.sha256_file(out)); self.assertEqual(m["size_bytes"], os.path.getsize(out))
        self.assertEqual(m["categories"], {"CONTENT_COMBINED": 1, "PHISHING": 1, "PORNOGRAPHY": 1})
        self.assertEqual([s["name"] for s in m["sources"]], ["BlockListProject", "HaGeZi", "StevenBlack"])
        self.assertEqual(m["inputs"][0]["sha256"], B.sha256_file(os.path.join(self.d, "in.csv")))
        hashes = list(self.records(out)); self.assertEqual(hashes, sorted(hashes))

    def test_build_is_reproducible_and_built_at_changes_the_output(self):
        rows = [("a.example", "phishing", "HaGeZi"), ("b.example", "scam", "BlockListProject")]
        a = self.build(rows, "a.dbl"); b = self.build(rows, "b.dbl")
        self.assertEqual(open(a, "rb").read(), open(b, "rb").read())
        src = os.path.join(self.d, "in.csv"); c = os.path.join(self.d, "c.dbl")
        B.main([src, "-o", c, "--built-at", "2026-11-21T00:00:00Z"]); self.assertNotEqual(open(a, "rb").read(), open(c, "rb").read())
        with self.assertRaises(SystemExit):  # no build time and no SOURCE_DATE_EPOCH: refuse rather than embed "now"
            os.environ.pop("SOURCE_DATE_EPOCH", None); B.main([src, "-o", c])

    def test_duplicates_are_merged_with_the_union_of_categories_and_sources(self):
        out = self.build([("Dup.Example", "phishing", "HaGeZi"), ("dup.example.", "scam", "BlockListProject"), ("http://DUP.example/path?x", "porn", "StevenBlack")])
        r = self.records(out); self.assertEqual(len(r), 1)
        cats, srcs = next(iter(r.values())); self.assertEqual(cats, (1 << 0) | (1 << 1) | (1 << 4)); self.assertEqual(bin(srcs).count("1"), 3)
        m = json.load(open(os.path.splitext(out)[0] + ".manifest.json")); self.assertEqual(m["duplicate_hosts_merged"], 2); self.assertEqual(m["hash_collisions_merged"], 0)

    def test_invalid_hosts_ips_and_phishtank_rows_are_skipped_and_counted(self):
        out = self.build([("1.2.3.4", "phishing", "HaGeZi"), ("[::1]", "phishing", "HaGeZi"), ("localhost", "phishing", "HaGeZi"), ("a..b.com", "phishing", "HaGeZi"),
                          ("http://pt.example/x", "phishing", "PhishTank"), ("ok.example", "phishing", "HaGeZi;PhishTank")])
        m = json.load(open(os.path.splitext(out)[0] + ".manifest.json"))
        self.assertEqual(m["record_count"], 1); self.assertEqual(m["skipped"], {"ip": 2, "malformed": 2, "phishtank_excluded": 1})
        self.assertEqual([s["name"] for s in m["sources"]], ["HaGeZi"], "PhishTank is not a source of this file")

    def test_unknown_category_tokens_fail_unless_lenient_and_are_never_silently_dropped(self):
        rows = [("a.example", "brand-new-category", "HaGeZi")]
        src = os.path.join(self.d, "in.csv"); write_csv(src, merged(rows))
        with self.assertRaises(SystemExit): B.main([src, "-o", os.path.join(self.d, "x.dbl"), "--built-at", "2026-11-20T00:00:00Z"])
        out = self.build(rows, extra=["--lenient"]); m = json.load(open(os.path.splitext(out)[0] + ".manifest.json"))
        self.assertEqual(m["unknown_category_tokens"], {"brand-new-category": 1}); self.assertEqual(m["categories"], {"GENERAL": 1})

    def test_lossy_phishtank_layout_input_is_mapped_conservatively(self):
        hdr = HDR[:8]
        out = self.build(None, header=hdr, raw_rows=[
            ["1", "http://x.example/", "https://github.com/blocklistproject/Lists", "", "yes", "", "yes", "Pornography"],
            ["2", "http://y.example/", "https://github.com/hagezi/dns-blocklists", "", "yes", "", "yes", "Other"],
            ["3", "http://z.example/", "http://www.phishtank.com/phish_detail.php?phish_id=3", "", "yes", "", "yes", "Other"]])
        m = json.load(open(os.path.splitext(out)[0] + ".manifest.json"))
        self.assertEqual(m["categories"], {"GENERAL": 1, "PORNOGRAPHY": 1}, "'Other' cannot be resolved to phishing, so it is GENERAL")
        self.assertEqual(m["skipped"], {"phishtank_excluded": 1})

    def test_empty_result_and_missing_columns_fail(self):
        src = os.path.join(self.d, "e.csv"); write_csv(src, merged([("1.2.3.4", "phishing", "HaGeZi")]))
        with self.assertRaises(SystemExit): B.main([src, "-o", os.path.join(self.d, "e.dbl"), "--built-at", "2026-11-20T00:00:00Z"])
        write_csv(src, [["x"]], header=["nope"])
        with self.assertRaises(SystemExit): B.main([src, "-o", os.path.join(self.d, "e.dbl"), "--built-at", "2026-11-20T00:00:00Z"])

    # ---- verification ----
    def test_verify_detects_every_kind_of_damage(self):
        out = self.build([("a.example", "phishing", "HaGeZi"), ("b.example", "scam", "BlockListProject"), ("c.example", "porn", "HaGeZi")])
        good = open(out, "rb").read(); self.assertEqual(B.verify(out), [])
        def check(name, data):
            p = os.path.join(self.d, "bad.dbl"); open(p, "wb").write(data); self.assertNotEqual(B.verify(p), [], name)
        check("truncated", good[:-1]); check("extended", good + b"\0"); check("magic", b"X" + good[1:]); check("bit flip", good[:50] + bytes([good[50] ^ 1]) + good[51:])
        check("empty", b"")
        # valid checksum but unsorted hashes
        hoff = struct.unpack(">I", good[24:28])[0]; swapped = bytearray(good); swapped[hoff:hoff + 8], swapped[hoff + 8:hoff + 16] = good[hoff + 8:hoff + 16], good[hoff:hoff + 8]
        toff = struct.unpack(">I", good[32:36])[0]; swapped[toff:] = hashlib.sha256(bytes(swapped[:toff])).digest(); check("unsorted, checksum refreshed", bytes(swapped))

    def test_the_committed_fixture_matches_what_the_builder_produces_today(self):
        out = os.path.join(self.d, "fx.dbl")
        B.main([os.path.join(RES, "domain-blocklist-fixture.csv"), "-o", out, "--built-at", "2026-11-20T00:03:39Z", "--dataset-version", "fixture-1"])
        self.assertEqual(open(out, "rb").read(), open(os.path.join(RES, "domain-blocklist-fixture.dbl"), "rb").read(), "regenerate the fixture if the format changed on purpose")


if __name__ == "__main__":
    unittest.main()
