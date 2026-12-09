param(
    [Parameter(Mandatory = $true)]
    [string]$ApiBaseUrl
)

$ErrorActionPreference = 'Stop'

$android = $PSScriptRoot
$project = Split-Path -Parent $android

$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.16.8-hotspot'
$env:ANDROID_HOME = 'C:\Users\Japin\Android\Sdk'

Set-Location -LiteralPath $android

$base = $ApiBaseUrl.Trim().TrimEnd('/')
if ([string]::IsNullOrWhiteSpace($base)) { throw 'ApiBaseUrl is required' }

Write-Host "Building signed APK against $base ..."
& (Join-Path $android 'gradlew.bat') assembleRelease "-PapiBaseUrl=$base" --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }

$src = Join-Path $env:TEMP 'techmatch-android-build\app\outputs\apk\release\app-release.apk'
if (-not (Test-Path -LiteralPath $src)) { throw "Release APK not found at $src" }

$signed = Join-Path $project 'TechMatch-phone-signed.apk'
Copy-Item -LiteralPath $src -Destination $signed -Force
Copy-Item -LiteralPath $src -Destination (Join-Path $project 'TechMatch-phone.apk') -Force

Write-Host "Done. Signed APK written to $signed"
