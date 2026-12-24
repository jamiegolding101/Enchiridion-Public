param(
    [Parameter(Mandatory=$true)][string[]] $Serial,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" }),
    [string] $Jdk = 'C:\Program Files\Android\Android Studio\jbr',
    [string] $KeyStore = "$env:USERPROFILE\.android\debug.keystore",
    [switch] $PlayQA,
    [switch] $UseExistingBuild
)
$ErrorActionPreference = 'Stop'
if ($Serial.Count -ne 2 -or $Serial[0] -eq $Serial[1] -or ($Serial -match '^\s*$')) {
    throw 'Select two different authorised Android devices.'
}
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$aapt = Join-Path $Sdk 'build-tools\35.0.0\aapt2.exe'
$package = 'au.equinoxsolstice.enchiridion.restore.journalqa'
$runner = "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks"
$apk = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android-recoveryqa\enchiridion-recoveryqa.apk'

if ($PlayQA) {
    $package = 'au.equinoxsolstice.enchiridion.play.journalqa'
    $runner = "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks"
    $apk = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android-playqa\enchiridion-playqa.apk'
    $aapt = Join-Path $Sdk 'build-tools\36.0.0\aapt2.exe'
}

function Invoke-RecoveryPhase([string]$Device, [string]$Phase) {
    $output = & $adb -s $Device shell am instrument -w -e phase $Phase $runner
    $status = $LASTEXITCODE
    $output | Write-Host
    if ($status -or !($output -match '^INSTRUMENTATION_CODE:\s*-1$') -or !($output -match "^INSTRUMENTATION_RESULT: checks=Passed $Phase$")) {
        throw "Failed $Phase. Keep the test app installed for investigation."
    }
}

function Read-TransferFixture([string]$Device, [ValidateSet('in','out')][string]$Direction) {
    $lines = & $adb -s $Device shell run-as $package base64 "cache/transfer-$Direction.enc"
    if ($LASTEXITCODE) { throw 'Fixture read failed.' }
    $encoded = ($lines -join '').Trim()
    if ($encoded.Length -lt 224 -or $encoded.Length -gt 65536 -or $encoded -notmatch '^[a-zA-Z0-9+/]+={0,2}$') {
        throw 'Unexpected synthetic file.'
    }
    return $encoded
}

foreach ($id in $Serial) {
    $state = & $adb -s $id get-state
    if ($LASTEXITCODE -or "$state".Trim() -ne 'device') { throw 'Both devices must be connected and authorised.' }
    $api = & $adb -s $id shell getprop ro.build.version.sdk
    if ($LASTEXITCODE -or [int]$api -lt 29) { throw 'The scoped Downloads check requires Android 10 or later.' }
    & $adb -s $id shell getprop ro.product.model
}
if (!$UseExistingBuild) {
    $variant = if ($PlayQA) { @{ PlayQA = $true } } else { @{ RecoveryQA = $true } }
    & (Join-Path $PSScriptRoot 'Build-Android.ps1') @variant -Sdk $Sdk -Jdk $Jdk -KeyStore $KeyStore
}
$badging = (& $aapt dump badging $apk) -join [Environment]::NewLine
if ($PlayQA -and !$badging.Contains("targetSdkVersion:'36'")) { throw 'Expected the API 36 test build.' }
if ($LASTEXITCODE -or !$badging.Contains("package: name='$package'") -or $badging.Contains('android.permission.INTERNET')) {
    throw 'Expected the dedicated offline recovery package.'
}
Write-Host "Offline APK SHA-256 $((Get-FileHash -LiteralPath $apk).Hash)"
foreach ($id in $Serial) {
    & $adb -s $id install -r $apk
    if ($LASTEXITCODE) { throw 'Install failed. Do not uninstall or clear existing apps.' }
    Invoke-RecoveryPhase $id 'transfer-export'
}
# Keep the encrypted fictional payload in memory. No shared host file or real journal access.
$fixtures = @(Read-TransferFixture $Serial[0] 'out'; Read-TransferFixture $Serial[1] 'out')
if ($fixtures[0] -ceq $fixtures[1]) { throw 'Expected two distinct encrypted exports.' }
for ($i=0; $i -lt 2; $i++) {
    $dest = $Serial[1-$i]
    $fixtures[$i] | & $adb -s $dest shell -T "run-as $package sh -c 'base64 -d > cache/transfer-in.enc'"
    if ($LASTEXITCODE -or (Read-TransferFixture $dest 'in') -cne $fixtures[$i]) { throw 'Transfer did not match.' }
}
foreach ($id in $Serial) {
    & $adb -s $id shell getprop ro.product.model
    foreach ($phase in @('transfer-password','transfer-key','transfer-verify')) {
        Invoke-RecoveryPhase $id $phase
    }
}
Write-Host 'Both transfers, independent restores, process restarts and later-edit checks passed.'
