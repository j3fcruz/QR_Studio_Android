#!/usr/bin/env bash
# Compiles and runs the PURE-JVM parts of the project (domain + qr modules) WITHOUT Gradle or Android.
#
#   * Kotlin compiler and ZXing core source are downloaded from github.com (not Maven) into $TOOLS (default ./.tools).
#   * The real JUnit 4 jar is NOT available this way, so the test sources are executed against scripts/minijunit,
#     a ~100-line stand-in for org.junit.Test/Assert. Tests are the same files Gradle runs with real JUnit.
#   * This does NOT replace ./gradlew test; it is an independent, partial verification. See docs/VERIFICATION_REPORT.md.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TOOLS="${TOOLS:-$ROOT/.tools}"; OUT="${OUT:-$ROOT/.build-pure}"
KOTLIN_VERSION=2.0.21; ZXING_VERSION=3.5.3
mkdir -p "$TOOLS" "$OUT"
command -v javac >/dev/null || { echo "javac (a JDK, not just a JRE) is required"; exit 2; }

if [ ! -x "$TOOLS/kotlinc/bin/kotlinc" ]; then
  echo "== downloading Kotlin $KOTLIN_VERSION compiler"
  curl -fsSL -o "$TOOLS/kotlinc.zip" "https://github.com/JetBrains/kotlin/releases/download/v$KOTLIN_VERSION/kotlin-compiler-$KOTLIN_VERSION.zip"
  unzip -q -o "$TOOLS/kotlinc.zip" -d "$TOOLS"
fi
if [ ! -f "$TOOLS/zxing-core.jar" ]; then
  echo "== downloading and compiling ZXing core $ZXING_VERSION from source"
  curl -fsSL -o "$TOOLS/zxing.zip" "https://codeload.github.com/zxing/zxing/zip/refs/tags/zxing-$ZXING_VERSION"
  unzip -q -o "$TOOLS/zxing.zip" "zxing-zxing-$ZXING_VERSION/core/src/main/java/*" -d "$TOOLS"
  mkdir -p "$TOOLS/zxing-classes"
  find "$TOOLS/zxing-zxing-$ZXING_VERSION/core/src/main/java" -name '*.java' > "$TOOLS/zx.txt"
  javac -nowarn -d "$TOOLS/zxing-classes" @"$TOOLS/zx.txt"
  jar cf "$TOOLS/zxing-core.jar" -C "$TOOLS/zxing-classes" .
fi
KC="$TOOLS/kotlinc/bin/kotlinc"; ZX="$TOOLS/zxing-core.jar"; CO="$TOOLS/kotlinc/lib/kotlinx-coroutines-core-jvm.jar"; STD="$TOOLS/kotlinc/lib/kotlin-stdlib.jar"
K="com/patronhubdevs/qrstudio"
rm -rf "$OUT"; mkdir -p "$OUT/shim" "$OUT/domain" "$OUT/domain-test" "$OUT/qr" "$OUT/qr-test"

echo "== minijunit shim"
javac -nowarn -d "$OUT/shim" $(find "$ROOT/scripts/minijunit" -name '*.java')

echo "== :domain (all packages; kotlinx-coroutines-core comes from the Kotlin compiler distribution)"
"$KC" -jvm-target 17 -nowarn -cp "$CO" -d "$OUT/domain" $(find "$ROOT/domain/src/main/kotlin/$K/domain/"{payload,security,scan,export,library,settings,crypto,privacy,about,shield} -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
echo "== :domain tests"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/domain:$OUT/shim:$CO" -d "$OUT/domain-test" $(find "$ROOT/domain/src/test" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
DOMAIN_TESTS=$(cd "$OUT/domain-test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
java -cp "$OUT/shim:$OUT/domain:$OUT/domain-test:$STD:$CO" MiniRunner $DOMAIN_TESTS

if [ -d "$ROOT/qr/src/main" ]; then
  echo "== :qr"
  "$KC" -jvm-target 17 -nowarn -cp "$OUT/domain:$ZX:$CO" -d "$OUT/qr" $(find "$ROOT/qr/src/main" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
  echo "== :qr tests"
  "$KC" -jvm-target 17 -nowarn -cp "$OUT/domain:$OUT/qr:$ZX:$OUT/shim:$CO" -d "$OUT/qr-test" $(find "$ROOT/qr/src/test" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
  QR_TESTS=$(cd "$OUT/qr-test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
  java -cp "$OUT/shim:$OUT/domain:$OUT/qr:$OUT/qr-test:$ZX:$STD:$CO" MiniRunner $QR_TESTS
fi

# --- :app, Android-free subset (ViewModels, permission/action/route logic) -------------------------------------------------
# androidx.lifecycle.ViewModel and kotlinx-coroutines-test are replaced by scripts/stubs (documented in docs/VERIFICATION_REPORT.md).
# Compose UI, CameraX, ML Kit, MediaStore and Room code cannot be compiled without Gradle + the Android SDK and are NOT covered here.
APP="$ROOT/app/src/main/kotlin/$K"
APP_PURE="$APP/feature/scan/ScanViewModel.kt $APP/feature/scan/CameraPermission.kt $APP/feature/create/CreateViewModel.kt $APP/feature/library/LibraryViewModel.kt $APP/feature/settings/SettingsViewModel.kt $APP/feature/common/PayloadActionsLogic.kt $APP/feature/common/LinkOpenPolicy.kt $APP/feature/common/ShieldBridge.kt $APP/feature/shield/ShieldHandoff.kt $APP/feature/shield/QRShieldViewModel.kt $APP/export/QrExporter.kt $APP/ui/nav/NavRoutes.kt"
mkdir -p "$OUT/app" "$OUT/app-test"
echo "== :app (Android-free subset)"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/domain:$OUT/qr:$ZX:$CO" -d "$OUT/app" $APP_PURE $(find "$ROOT/scripts/stubs" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
echo "== :app tests"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/app:$OUT/domain:$OUT/qr:$ZX:$OUT/shim:$CO" -d "$OUT/app-test" $(find "$ROOT/app/src/test" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
APP_TESTS=$(cd "$OUT/app-test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
java -cp "$OUT/shim:$OUT/app:$OUT/domain:$OUT/qr:$OUT/app-test:$ZX:$STD:$CO" MiniRunner $APP_TESTS

# --- online-flavor HTTPS transport (JDK only, no Android types) against real local sockets ------------------------------------------------
ONL="$ROOT/app/src/online/kotlin/$K/reputation"
mkdir -p "$OUT/online" "$OUT/online-test"
echo "== online flavor: HttpsTransport"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/domain:$CO" -d "$OUT/online" "$ONL/HttpsTransport.kt" 2>&1 | grep -v 'unable to find\|^$' || true
echo "== online flavor tests (real sockets, self-signed TLS server)"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/online:$OUT/domain:$OUT/shim:$CO" -d "$OUT/online-test" $(find "$ROOT/app/src/testOnline" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
ONL_TESTS=$(cd "$OUT/online-test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
java -cp "$OUT/shim:$OUT/online:$OUT/domain:$OUT/online-test:$STD:$CO" MiniRunner $ONL_TESTS

# --- reference backend (standalone, JDK only) -----------------------------------------------------------------------------------------------
mkdir -p "$OUT/backend" "$OUT/backend-test"
echo "== backend: webrisk-proxy"
"$KC" -jvm-target 17 -nowarn -d "$OUT/backend" $(find "$ROOT/backend/webrisk-proxy/src/main" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
echo "== backend tests (mock upstream on local sockets)"
"$KC" -jvm-target 17 -nowarn -cp "$OUT/backend:$OUT/shim" -d "$OUT/backend-test" $(find "$ROOT/backend/webrisk-proxy/src/test" -name '*.kt') 2>&1 | grep -v 'unable to find\|^$' || true
BE_TESTS=$(cd "$OUT/backend-test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
java -cp "$OUT/shim:$OUT/backend:$OUT/backend-test:$STD" MiniRunner $BE_TESTS
