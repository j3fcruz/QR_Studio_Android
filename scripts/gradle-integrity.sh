#!/usr/bin/env bash
# Generates the dependency lock files and Gradle dependency-verification metadata. Needs network access to Google Maven / Maven Central,
# so it could NOT be run where this project was prepared. Review the diff before committing: the metadata records what YOUR machine downloaded
# (trust on first use), so for high assurance compare key checksums with the publishers' .sha256/.asc files.
set -euo pipefail
cd "$(dirname "$0")/.."

echo "== wrapper distribution checksum pinned in gradle/wrapper/gradle-wrapper.properties:"
grep distributionSha256Sum gradle/wrapper/gradle-wrapper.properties
echo "== compare with the official value (should match):"
curl -fsSL https://services.gradle.org/distributions/gradle-8.10.2-bin.zip.sha256 || echo "(could not fetch; compare manually at https://gradle.org/release-checksums/)"
echo; echo "== wrapper jar sha256 (compare with Gradle's published wrapper checksums):"
sha256sum gradle/wrapper/gradle-wrapper.jar

echo "== 1/2 lock files"
./gradlew :domain:dependencies :qr:dependencies :data:dependencies :app:dependencies --write-locks

echo "== 2/2 verification metadata (runs the tasks so every artifact the build needs gets recorded)"
./gradlew --write-verification-metadata sha256 \
  :domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest :app:testOnlineDebugUnitTest \
  :app:lintOfflineDebug :app:lintOnlineDebug :app:assembleOfflineDebug :app:assembleOnlineDebug \
  :app:assembleOfflineDebugAndroidTest :data:assembleDebugAndroidTest :app:assembleOfflineRelease

echo "Done. Now: git add gradle/verification-metadata.xml '**/gradle.lockfile' gradle/dependency-locks && review the diff."
