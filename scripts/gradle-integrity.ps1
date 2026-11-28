# Windows PowerShell version of gradle-integrity.sh. Needs network access to Google Maven / Maven Central.
# The verification metadata records what THIS machine downloaded (trust on first use): review it, and compare key checksums with the publishers'.
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')

Write-Host '== wrapper distribution checksum pinned in gradle-wrapper.properties:'
Select-String -Path gradle/wrapper/gradle-wrapper.properties -Pattern 'distributionSha256Sum'
Write-Host '== official value (should match):'
try { (Invoke-WebRequest -UseBasicParsing https://services.gradle.org/distributions/gradle-8.10.2-bin.zip.sha256).Content } catch { Write-Host '(could not fetch; compare manually at https://gradle.org/release-checksums/)' }
Write-Host '== wrapper jar sha256 (compare with Gradle''s published wrapper checksums):'
(Get-FileHash gradle/wrapper/gradle-wrapper.jar -Algorithm SHA256).Hash.ToLower()

Write-Host '== 1/2 lock files'
./gradlew.bat :domain:dependencies :qr:dependencies :data:dependencies :app:dependencies --write-locks
if ($LASTEXITCODE -ne 0) { throw 'lock generation failed' }

Write-Host '== 2/2 verification metadata'
./gradlew.bat --write-verification-metadata sha256 `
  :domain:test :qr:test :data:testDebugUnitTest :app:testOfflineDebugUnitTest :app:testOnlineDebugUnitTest `
  :app:lintOfflineDebug :app:lintOnlineDebug :app:assembleOfflineDebug :app:assembleOnlineDebug `
  :app:assembleOfflineDebugAndroidTest :data:assembleDebugAndroidTest :app:assembleOfflineRelease
if ($LASTEXITCODE -ne 0) { throw 'verification metadata generation failed' }
Write-Host 'Done. Review gradle/verification-metadata.xml and the lock files before committing.'
