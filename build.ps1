param([switch]$SkipChecks)
$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
$knownJdk = Join-Path (Split-Path $projectRoot -Parent) 'BedtimePlayer\.tools\jdk\jdk-21.0.12.1+1'
if (Test-Path -LiteralPath (Join-Path $knownJdk 'bin\javac.exe')) { $env:JAVA_HOME = $knownJdk }
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to JDK 21, or select JDK 21 in Android Studio.' }
Push-Location -LiteralPath $projectRoot
try {
    New-Item -ItemType Directory -Force -Path '.signing','dist' | Out-Null
    $tasks = if ($SkipChecks) { @('assembleRelease') } else { @('testDebugUnitTest','lintDebug','assembleRelease') }
    & .\gradlew.bat @tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
    Copy-Item -LiteralPath 'app\build\outputs\apk\release\app-release.apk' -Destination 'dist\1Breath.apk'
    Write-Output "APK: $(Join-Path $projectRoot 'dist\1Breath.apk')"
} finally { Pop-Location }
