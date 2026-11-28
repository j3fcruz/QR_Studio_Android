# Windows PowerShell version of package-zip.sh: PatronHubDevs-QR-Studio-v<versionName>-build<versionCode>.zip
# UNTESTED: written without access to PowerShell. It uses the tar.exe that ships with Windows 10/11 (bsdtar can write zip archives).
param([string]$OutDir = (Join-Path $PSScriptRoot '..\..'))
$ErrorActionPreference = 'Stop'
$root = Resolve-Path (Join-Path $PSScriptRoot '..')
$gradle = Get-Content (Join-Path $root 'app\build.gradle.kts') -Raw
$vn = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value
$vc = [regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value
if (-not $vn -or -not $vc) { throw 'cannot read versionName/versionCode from app\build.gradle.kts' }
$changelog = Get-Content (Join-Path $root 'domain\src\main\kotlin\com\patronhubdevs\qrstudio\domain\about\Changelog.kt') -Raw
if ($changelog -notmatch [regex]::Escape("version = `"$vn`"")) { throw "Changelog.kt has no entry for version $vn" }
$name = "PatronHubDevs-QR-Studio-v$vn-build$vc.zip"
$target = Join-Path (Resolve-Path $OutDir) $name
if (Test-Path $target) { throw "refusing to overwrite $target: bump versionCode first" }
Push-Location $root
try {
  tar.exe -a -c -f $target --exclude=.tools --exclude=.build-pure --exclude=build --exclude=.gradle --exclude='*.class' --exclude='*.pyc' .
  (Get-FileHash $target -Algorithm SHA256).Hash.ToLower() + "  $name" | Tee-Object -FilePath "$target.sha256"
} finally { Pop-Location }
