# Installs the built APK onto a TV box over the network.
#
# On the box first (one time):
#   Settings > System > About > click "Android TV OS build" 7 times  (enables Developer options)
#   Settings > System > Developer options > turn on "USB debugging"
#   Settings > Network & Internet > your network  (note the IP address)
#
#   .\install.ps1 192.168.1.50
#
# The first connection shows an "Allow USB debugging?" prompt on the TV; accept it.
param([Parameter(Mandatory = $true)][string]$TvAddress)

$ErrorActionPreference = 'Stop'
$adb = 'C:\Users\paras\android-toolchain\sdk\platform-tools\adb.exe'
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw "No APK yet. Run .\build.ps1 first." }

$target = if ($TvAddress -match ':\d+$') { $TvAddress } else { "${TvAddress}:5555" }
& $adb connect $target
& $adb -s $target install -r $apk
if ($LASTEXITCODE -ne 0) { throw "Install failed. Check the TV for an 'Allow USB debugging' prompt and run this again." }
& $adb -s $target shell am start -n local.beacon.tv/.MainActivity | Out-Null
"Installed and started Beacon on $target"
