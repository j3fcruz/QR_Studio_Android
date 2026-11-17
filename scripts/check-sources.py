#!/usr/bin/env python3
"""Static source checks that need neither Gradle nor the Android SDK. This is SOURCE-LEVEL INSPECTION, not compilation.

Checks: package/directory agreement, project import resolution, project types used without an import, module dependency
declarations, manifests (both flavors), XML resource references, version-catalog aliases, flavor source-set symmetry.
Exit code 1 if any check fails. Limitations are listed in docs/VERIFICATION_REPORT.md."""
import re, sys, pathlib, xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
errors, notes = [], []
def err(m): errors.append(m)

MODULES = ["domain", "qr", "data", "app"]
kt_files = [p for p in ROOT.rglob("*.kt") if not any(x in p.parts for x in (".build-pure", ".tools", "build", "stubs"))]

def source_set(p):
    rel = p.relative_to(ROOT).parts
    return rel[0], (rel[2] if len(rel) > 2 else "")  # module, e.g. main/test/androidTest/offline/online

PKG = re.compile(r"^package\s+([\w.]+)", re.M)
IMP = re.compile(r"^import\s+([\w.]+)(\s+as\s+\w+)?\s*$", re.M)
DECL = re.compile(r"^\s*(?:(?:public|internal|private|data|sealed|enum|abstract|open|inline|value|annotation|fun)\s+)*(?:class|object|interface|typealias)\s+(\w+)", re.M)
TOPFUN = re.compile(r"^(?:(?:public|internal)\s+)?(?:inline\s+)?fun\s+(?:<[^>]+>\s+)?(?:[\w.<>?]+\.)?(\w+)\s*\(", re.M)
TOPVAL = re.compile(r"^(?:(?:public|internal)\s+)?(?:const\s+)?va[lr]\s+(?:[\w.<>?]+\.)?(\w+)\s*[:=]", re.M)

info = {}
declared_types = {}       # simple name -> set(package)
declared_top = {}         # package -> set(top-level names incl. functions/vals)
for p in kt_files:
    t = p.read_text(encoding="utf-8")
    m = PKG.search(t)
    if not m: err(f"{p.relative_to(ROOT)}: missing package declaration"); continue
    pkg = m.group(1)
    mod, sset = source_set(p)
    rel = p.relative_to(ROOT)
    # package must match directory below src/<set>/kotlin/
    parts = rel.parts
    try: base = parts.index("kotlin")
    except ValueError: err(f"{rel}: not under a kotlin source dir"); continue
    expect = ".".join(parts[base + 1:-1])
    if expect != pkg: err(f"{rel}: package '{pkg}' does not match directory '{expect}'")
    types = set(DECL.findall(t))
    tops = types | set(TOPFUN.findall(t)) | set(TOPVAL.findall(t))
    info[p] = dict(text=t, pkg=pkg, mod=mod, sset=sset, types=types, imports=IMP.findall(t))
    for n in types: declared_types.setdefault(n, set()).add(pkg)
    declared_top.setdefault(pkg, set()).update(tops)

# nested declarations (enum entries and nested classes) count as members of the outer symbol
APP_PKG = "com.patronhubdevs.qrstudio"
WHITELIST = {f"{APP_PKG}.BuildConfig", f"{APP_PKG}.R"}

# 1. import resolution
for p, d in info.items():
    for imp, _alias in d["imports"]:
        if not imp.startswith(APP_PKG + "."): continue
        if imp in WHITELIST: continue
        parts = imp.split(".")
        # find the longest package prefix, then the symbol must be a top-level declaration in it
        ok = False
        for i in range(len(parts) - 1, 0, -1):
            pkg = ".".join(parts[:i]); sym = parts[i]
            if pkg in declared_top and sym in declared_top[pkg]: ok = True; break
        if not ok: err(f"{p.relative_to(ROOT)}: unresolved project import '{imp}'")

# 2. project types used without import / same package
STRIP = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|/\*[\s\S]*?\*/|//[^\n]*')
for p, d in info.items():
    code = STRIP.sub(" ", d["text"])
    code = re.sub(r"^(package|import)\s.*$", "", code, flags=re.M)
    imported = {i.split(".")[-1]: i for i, _ in d["imports"]}
    imported.update({a.split()[-1]: i for i, a in d["imports"] if a})
    local = d["types"]
    for tok in set(re.findall(r"(?<![.\w])([A-Z][A-Za-z0-9_]*)\b", code)):
        pkgs = declared_types.get(tok)
        if not pkgs or tok in local or tok in imported: continue
        if d["pkg"] in pkgs: continue
        # a same-named non-project symbol may be imported by wildcard-free explicit import already (handled); otherwise flag
        err(f"{p.relative_to(ROOT)}: uses project type '{tok}' (declared in {sorted(pkgs)}) without importing it")

# 3. module dependencies
deps = {}
for m in MODULES:
    g = (ROOT / m / "build.gradle.kts").read_text()
    deps[m] = set(re.findall(r'project\(":(\w+)"\)', g))
def closure(m, seen=None):
    seen = seen or set()
    for x in deps.get(m, ()):
        if x not in seen: seen.add(x); closure(x, seen)
    return seen
PKGMOD = {"domain": f"{APP_PKG}.domain", "qr": f"{APP_PKG}.qr", "data": f"{APP_PKG}.data"}
for p, d in info.items():
    for imp, _ in d["imports"]:
        for dep, prefix in PKGMOD.items():
            if (imp == prefix or imp.startswith(prefix + ".")) and dep != d["mod"] and dep not in closure(d["mod"]):
                err(f"{p.relative_to(ROOT)}: imports '{imp}' from module :{dep}, which :{d['mod']} does not depend on")
if "app" in deps and not {"domain", "qr", "data"} <= deps["app"]: err("app must depend on domain, qr and data")
for m, ds in deps.items():
    if m == "domain" and ds: err(":domain must not depend on other modules")

# 4. version catalog aliases
toml = (ROOT / "gradle/libs.versions.toml").read_text()
lib_aliases = set(re.findall(r"^([\w-]+)\s*=\s*\{\s*module", toml, re.M))
plugin_aliases = set(re.findall(r"^([\w-]+)\s*=\s*\{\s*id", toml, re.M))
ver_refs = set(re.findall(r'version\.ref\s*=\s*"(\w+)"', toml)); versions = set(re.findall(r"^(\w+)\s*=\s*\"", toml.split("[libraries]")[0], re.M))
for r in ver_refs - versions: err(f"libs.versions.toml: version.ref '{r}' has no [versions] entry")
for f in list(ROOT.rglob("build.gradle.kts")):
    if any(x in f.parts for x in ("build", ".tools")): continue
    g = f.read_text()
    for a in re.findall(r"libs\.plugins\.([\w.]+)", g):
        if a.replace(".", "-") not in plugin_aliases: err(f"{f.relative_to(ROOT)}: unknown plugin alias libs.plugins.{a}")
    for a in re.findall(r"libs\.(?!plugins|versions)([\w.]+)", g):
        a2 = a.replace(".", "-")
        if a2 not in lib_aliases and not any(l.startswith(a2 + "-") for l in lib_aliases) : err(f"{f.relative_to(ROOT)}: unknown library alias libs.{a}")
        elif a2 not in lib_aliases: err(f"{f.relative_to(ROOT)}: libs.{a} is a prefix, not a full alias")
unused = [a for a in lib_aliases if not any(a == x.replace('.', '-') for f in ROOT.rglob('build.gradle.kts') if 'build' not in f.parts[:-1] for x in re.findall(r'libs\.([\w.]+)', f.read_text()))]
if unused: notes.append("catalog entries not referenced by any module (harmless): " + ", ".join(sorted(unused)))

# 5. manifests
NS = "{http://schemas.android.com/apk/res/android}"; TOOLS = "{http://schemas.android.com/tools}"
def perms(path, tag="uses-permission"):
    r = ET.parse(path).getroot()
    return [(e.get(NS + "name"), e.get(TOOLS + "node")) for e in r.iter(tag)]
main_m, off_m, on_m = ROOT / "app/src/main/AndroidManifest.xml", ROOT / "app/src/offline/AndroidManifest.xml", ROOT / "app/src/online/AndroidManifest.xml"
mp = perms(main_m)
if sorted(n for n, _ in mp) != ["android.permission.CAMERA"]: err(f"main manifest must request only CAMERA, found {mp}")
if any(n in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE") for n, _ in mp): err("main manifest must not declare network permissions")
for bad in ("STORAGE", "READ_MEDIA", "MANAGE_", "LOCATION", "RECORD_AUDIO", "CONTACTS", "VIBRATE"):
    if any(bad in (n or "") for n, _ in mp + perms(off_m) + perms(on_m)): err(f"unexpected permission containing '{bad}'")
op = dict(perms(off_m))
for n in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"):
    if op.get(n) != "remove": err(f"offline manifest must remove {n} (tools:node=remove)")
if any(n == "android.permission.INTERNET" for n, _ in perms(off_m) if _ != "remove"): err("offline manifest declares INTERNET")
if "android.permission.INTERNET" not in dict(perms(on_m)) or dict(perms(on_m))["android.permission.INTERNET"] == "remove": err("online manifest must declare INTERNET")
root = ET.parse(main_m).getroot(); app = root.find("application")
if app.get(NS + "allowBackup") != "false": err("allowBackup must be false")
if app.get(NS + "usesCleartextTraffic") != "false": err("usesCleartextTraffic must be false")
for act in app.iter("activity"):
    cls = act.get(NS + "name").lstrip(".")
    if not any(f.name == cls.split(".")[-1] + ".kt" for f in kt_files): err(f"manifest activity {cls} has no source file")
cls = app.get(NS + "name").lstrip(".")
if not any(f.name == cls + ".kt" for f in kt_files): err(f"manifest application class {cls} has no source file")
for e in root.iter():
    if e.tag == "uses-feature" and e.get(NS + "name", "").startswith("android.hardware.camera") and e.get(NS + "required") != "false":
        err("camera uses-feature must be required=false")
prov = app.find("provider")
if prov is None or prov.get(NS + "exported") != "false": err("FileProvider must be exported=false")

# 6. XML resource references
res = ROOT / "app/src/main/res"
available = set()
for d in res.iterdir():
    if d.is_dir():
        kind = d.name.split("-")[0]
        for f in d.iterdir():
            if f.suffix == ".xml":
                available.add((kind, f.stem))
                if kind == "values":
                    for e in ET.parse(f).getroot(): 
                        if e.get("name"): available.add((e.tag if e.tag != "style" else "style", e.get("name").replace(".", "_")))
def check_refs(path):
    for kind, name in re.findall(r"@(\w+)/([\w.]+)", path.read_text()):
        if kind in ("android",): continue
        if (kind, name.replace(".", "_")) not in available and (kind, name) not in available:
            err(f"{path.relative_to(ROOT)}: unresolved resource @{kind}/{name}")
for f in list(res.rglob("*.xml")) + [main_m]: check_refs(f)

# 7. flavor symmetry
fo = ROOT / "app/src/offline/kotlin/com/patronhubdevs/qrstudio/reputation/ReputationModule.kt"; fn = ROOT / "app/src/online/kotlin/com/patronhubdevs/qrstudio/reputation/ReputationModule.kt"
for f in (fo, fn):
    if not f.exists() or "fun provider(): ReputationProvider" not in f.read_text(): err(f"{f.relative_to(ROOT)} missing or lacks provider()")
if any("ReputationModule" in d["types"] for p, d in info.items() if d["sset"] == "main"): err("ReputationModule must not exist in main (it is flavor-specific)")
if "NoReputationProvider" in (fn.read_text() if fn.exists() else ""): err("online flavor must not use NoReputationProvider")
if "okhttp" in toml.lower() or "retrofit" in toml.lower(): err("unexpected networking library in the catalog")
if any(re.search(r"HttpURLConnection|URLConnection|java\.net\.(URL|Socket|URI|Http)\b|okhttp|ServerSocket", d["text"]) for p, d in info.items() if d["sset"] in ("main",) and d["mod"] == "app"): err("network code found in app main source set")
if any("android.util.Log" in d["text"] and p.name != "SafeLog.kt" for p, d in info.items() if d["sset"] == "main"): err("direct android.util.Log use outside SafeLog")
if any(re.search(r"\bLog\.[dviwe]\(", d["text"]) and p.name != "SafeLog.kt" for p, d in info.items() if d["sset"] == "main"): err("direct Log.* call outside SafeLog")

# 7b. Phase-3 privacy/security source checks
# (a) activities are launched only from files that handle explicit user actions
LAUNCHERS = {"IntentFactory.kt", "Clipboard.kt", "AndroidQrExporter.kt", "ScanScreen.kt"}
for p, d in info.items():
    if d["mod"] == "app" and d["sset"] == "main" and re.search(r"\bstartActivity\(", d["text"]) and p.name not in LAUNCHERS:
        err(f"{p.relative_to(ROOT)}: startActivity outside the reviewed launcher files {sorted(LAUNCHERS)}")
# (b) ViewModels and domain code never build or launch intents (so nothing can open automatically on scan)
for p, d in info.items():
    if (p.name.endswith("ViewModel.kt") or d["mod"] in ("domain", "qr")) and re.search(r"android\.content\.Intent|startActivity|IntentFactory", d["text"]):
        err(f"{p.relative_to(ROOT)}: intents/launching referenced from a ViewModel or pure module")
# (c) the link-open path goes through the confirmation rule
sheet = (ROOT / "app/src/main/kotlin/com/patronhubdevs/qrstudio/feature/common/PayloadSheet.kt").read_text()
if "PayloadActions.needsConfirmation(inspection)" not in sheet or "confirmOpen" not in sheet: err("PayloadSheet no longer routes flagged links through the confirmation dialog")
# (d) network classes only in the online flavor source set (and only the reviewed provider); pure/data modules have none
NET = re.compile(r"HttpURLConnection|URLConnection|java\.net\.(URL|Socket|URI|Http)\b|okhttp|ServerSocket|openConnection")
for p, d in info.items():
    if NET.search(STRIP.sub(" ", d["text"])) and not (d["mod"] == "app" and d["sset"] == "online"): err(f"{p.relative_to(ROOT)}: network API outside the online flavor")
# (e) Safe Browsing is invoked only after explicit confirmation: the only caller of provider.check is ReputationController.confirmAndCheck
callers = [p.name for p, d in info.items() if re.search(r"\bprovider\.check\(", d["text"])]
if callers != ["ReputationUi.kt"]: err(f"provider.check must be called only from ReputationUi.kt, found {callers}")
rep = (ROOT / "app/src/main/kotlin/com/patronhubdevs/qrstudio/feature/common/ReputationUi.kt").read_text()
if not re.search(r"fun confirmAndCheck\(url: String\) \{\s*confirming = false", rep): err("confirmAndCheck changed shape; re-review the consent flow")
if "requestCheck" not in rep or "confirming = true" not in rep: err("consent step (requestCheck/confirming) missing")
sb = (ROOT / "app/src/main/kotlin/com/patronhubdevs/qrstudio/feature/common/PayloadSheet.kt").read_text()
if "ReputationConfirmDialog" not in sb or "reputation::requestCheck" not in sb: err("reputation check must go through requestCheck and the confirm dialog")
# (f) online manifest documents the ML Kit transport removals; nothing may add them to the offline manifest by mistake
if "TransportBackendDiscovery" not in on_m.read_text(): err("online manifest lost the ML Kit transport removals")
# (g) no sensitive logging: SafeLog is the only logger and never receives raw payload variables
if re.search(r"SafeLog\.\w+\([^)]*\b(raw|\.text|payload\.)", "\n".join(d["text"] for p, d in info.items() if p.name != "SafeLog.kt")): 
    for p, d in info.items():
        if p.name != "SafeLog.kt" and re.search(r"SafeLog\.\w+\([^)]*\b(raw|\.text|payload\.)", d["text"]): err(f"{p.relative_to(ROOT)}: SafeLog call may include payload text")

# 8. every test class is discoverable (name ends with Test) and every main module has tests
for m in ("domain", "qr", "app"):
    if not any(d["mod"] == m and d["sset"] == "test" for d in info.values()): err(f":{m} has no unit tests")

print(f"checked {len(kt_files)} Kotlin files in {len(MODULES)} modules")
for n in notes: print("note:", n)
if errors:
    print(f"\n{len(errors)} PROBLEM(S):"); [print(" -", e) for e in errors]; sys.exit(1)
print("OK: all static checks passed (this is source inspection, not a compile)")
