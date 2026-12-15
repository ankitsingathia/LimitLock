# Builds a release APK ready to attach to a GitHub Release.
# Usage (from the project folder):  powershell -File scripts/release.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

if (-not (Test-Path 'keystore/keystore.properties')) { throw 'keystore/keystore.properties is missing: the release must be signed with the LimitLock key.' }
$sdk = ((Get-Content local.properties | Where-Object { $_ -like 'sdk.dir=*' }) -replace '^sdk.dir=', '') -replace '\\:', ':'
if (-not $sdk) { $sdk = $env:ANDROID_HOME }
$bt = Get-ChildItem "$sdk/build-tools" -Directory | Sort-Object { [version]$_.Name } | Select-Object -Last 1

$gradle = Get-Content app/build.gradle.kts -Raw
$version = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value
$code = [regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value
Write-Host "Building LimitLock $version (code $code)"

& ./gradlew.bat testDebugUnitTest lintRelease assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Build, tests or lint failed.' }

$apk = 'app/build/outputs/apk/release/app-release.apk'
& "$($bt.FullName)/apksigner.bat" verify --print-certs $apk | Select-String 'Signer #1 certificate DN'
if ($LASTEXITCODE -ne 0) { throw 'APK signature check failed.' }
$badge = & "$($bt.FullName)/aapt2.exe" dump badging $apk | Select-String '^package:'
if ("$badge" -notmatch "versionCode='$code'.*versionName='$version'") { throw "APK version doesn't match build.gradle.kts: $badge" }

New-Item -ItemType Directory -Force dist | Out-Null
$out = "dist/LimitLock-$version.apk"
Copy-Item $apk $out -Force
$hash = (Get-FileHash $out -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "Ready: $out"
Write-Host "SHA-256: $hash"
Write-Host ""
Write-Host "Next (see docs/RELEASING.md):"
Write-Host "  git tag v$version; git push origin main --tags"
Write-Host "  gh release create v$version $out --title `"LimitLock $version`" --notes-file notes.md"
