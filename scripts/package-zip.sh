#!/usr/bin/env bash
# Builds a VERSIONED project archive: PatronHubDevs-QR-Studio-v<versionName>-build<versionCode>.zip
# versionName and versionCode are read from app/build.gradle.kts (the single source of truth, also shown in Settings > About).
# Usage: scripts/package-zip.sh [output-dir]   (default: the folder above the project)
# Refuses to overwrite an existing archive: bump versionCode (and versionName, with a Changelog entry) for every delivered build.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
GRADLE="$ROOT/app/build.gradle.kts"
VN="$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"[[:space:]]*$/\1/p' "$GRADLE" | head -1)"
VC="$(sed -n 's/^[[:space:]]*versionCode = \([0-9][0-9]*\).*$/\1/p' "$GRADLE" | head -1)"
[ -n "$VN" ] && [ -n "$VC" ] || { echo "cannot read versionName/versionCode from $GRADLE" >&2; exit 2; }
grep -q "version = \"$VN\"" "$ROOT/domain/src/main/kotlin/com/patronhubdevs/qrstudio/domain/about/Changelog.kt" \
  || { echo "Changelog.kt has no entry for version $VN" >&2; exit 3; }
OUT="${1:-$ROOT/..}"; mkdir -p "$OUT"
NAME="PatronHubDevs-QR-Studio-v${VN}-build${VC}.zip"
[ ! -e "$OUT/$NAME" ] || { echo "refusing to overwrite $OUT/$NAME: bump versionCode first" >&2; exit 4; }
( cd "$ROOT" && zip -r -q "$OUT/$NAME" . -x '.tools/*' '.build-pure/*' '*/build/*' 'build/*' '.gradle/*' '*/.gradle/*' '*.class' '*.pyc' '__pycache__/*' )
unzip -tq "$OUT/$NAME" >/dev/null
( cd "$OUT" && sha256sum "$NAME" | tee "$NAME.sha256" )
echo "created $OUT/$NAME ($(unzip -l "$OUT/$NAME" | tail -1 | awk '{print $2}') files)"
