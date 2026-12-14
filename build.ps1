# Builds the installable APK (and runs the unit tests) with the self-contained
# toolchain in C:\Users\paras\android-toolchain. Nothing needs to be on PATH.
#
#   .\build.ps1            build app\build\outputs\apk\release\app-release.apk
#   .\build.ps1 -Test      also run the unit tests
param([switch]$Test)

$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = 'C:\Users\paras\android-toolchain\jdk17'
$env:ANDROID_HOME = 'C:\Users\paras\android-toolchain\sdk'

$tasks = @('assembleRelease')
if ($Test) { $tasks = @('testDebugUnitTest') + $tasks }

Push-Location $PSScriptRoot
try {
    & .\gradlew.bat --no-daemon -q @tasks
    if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)" }
    $apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'
    "Built $apk ({0:N1} MB)" -f ((Get-Item $apk).Length / 1MB)
} finally {
    Pop-Location
}
