param([string]$Device)
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'
$deviceArgs = @(if ($Device) { '-s'; $Device })
& $adb @deviceArgs install -r "$PSScriptRoot/dist/Readwing.apk"
if ($LASTEXITCODE -ne 0) { throw 'Installation failed.' }
& $adb @deviceArgs shell am start -n dev.kalle.leaf/.MainActivity
