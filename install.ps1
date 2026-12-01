param([Parameter(Mandatory=$true)][string]$Device)
$ErrorActionPreference = 'Stop'
$adbPath = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$apkPath = Join-Path $PSScriptRoot 'dist\1Breath.apk'
if (-not (Test-Path -LiteralPath $apkPath)) { throw 'Run .\build.ps1 first.' }
& $adbPath -s $Device install -r $apkPath
if ($LASTEXITCODE -ne 0) { throw 'Install failed.' }
& $adbPath -s $Device shell am start -n dev.kalle.onebreath/.MainActivity
