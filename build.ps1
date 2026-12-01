param([switch]$SkipChecks, [switch]$Release)
$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
if (-not $env:JAVA_HOME) {
    $localJdk = Get-ChildItem -LiteralPath 'E:/Codex/BedtimePlayer/.tools/jdk' -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($localJdk) { $env:JAVA_HOME = $localJdk.FullName }
}
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to a JDK 21 installation.' }
# Reuse the installed Android dependencies from Blund when available.
if (-not $env:GRADLE_USER_HOME -and (Test-Path 'E:/Codex/BedtimePlayer/.tools/gradle-home')) {
    $env:GRADLE_USER_HOME = 'E:/Codex/BedtimePlayer/.tools/gradle-home'
}
New-Item -ItemType Directory -Force -Path "$projectRoot/.signing", "$projectRoot/dist" | Out-Null
$signingKey = Join-Path $projectRoot '.signing/debug.keystore'
if (-not (Test-Path -LiteralPath $signingKey)) {
    & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore $signingKey -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Readwing Development'
    if ($LASTEXITCODE -ne 0) { throw 'Could not create development signing key.' }
}
Push-Location -LiteralPath $projectRoot
try {
    $variant = if ($Release) { 'Release' } else { 'Debug' }
    $tasks = @(if (-not $SkipChecks) { "test${variant}UnitTest"; "lint${variant}" }; "assemble${variant}")
    & ./gradlew.bat @tasks --no-daemon --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Build failed ($LASTEXITCODE)." }
    $variantPath = $variant.ToLowerInvariant()
    Copy-Item -LiteralPath "app/build/outputs/apk/$variantPath/app-$variantPath.apk" -Destination dist/Readwing.apk
    Write-Output "APK: $projectRoot/dist/Readwing.apk"
} finally { Pop-Location }
