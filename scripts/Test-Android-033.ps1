param(
    [Parameter(Mandatory=$true)][string[]] $Serial,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" }),
    [string] $Jdk = 'C:\Program Files\Android\Android Studio\jbr',
    [string] $KeyStore = "$env:USERPROFILE\.android\debug.keystore"
)
$ErrorActionPreference = 'Stop'
if ($Serial.Count -lt 1 -or ($Serial | Select-Object -Unique).Count -ne $Serial.Count) {
    throw 'Supply distinct, explicitly selected adb serials.'
}
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$aapt = Join-Path $Sdk 'build-tools\35.0.0\aapt2.exe'
foreach ($tool in @($adb,$aapt)) { if (!(Test-Path -LiteralPath $tool)) { throw "Missing Android tool: $tool" } }
foreach ($id in $Serial) {
    $state = & $adb -s $id get-state
    if ($LASTEXITCODE -or "$state".Trim() -ne 'device') { throw "ADB device is not authorised and connected: $id" }
}
& (Join-Path $PSScriptRoot 'Build-Android.ps1') -JournalQA -Sdk $Sdk -Jdk $Jdk -KeyStore $KeyStore
$root = Split-Path $PSScriptRoot -Parent
$apk = Join-Path $root 'build\android-journalqa\enchiridion-journalqa.apk'
$badging = (& $aapt dump badging $apk) -join "`n"
if ($LASTEXITCODE -or $badging -notmatch "package: name='au\.equinoxsolstice\.enchiridion\.journalqa' versionCode='35' versionName='0\.33'") {
    throw 'Refusing to install: expected offline 0.33 sandbox package.'
}
if ($badging -match 'android\.permission\.INTERNET') { throw 'Refusing a network-enabled sandbox.' }
foreach ($id in $Serial) {
    Write-Host "Testing synthetic appointment records on $id"
    & $adb -s $id install -r $apk
    if ($LASTEXITCODE) { throw 'Installation failed. Do not uninstall or clear the app to retry.' }
    $output = & $adb -s $id shell am instrument -w -e phase appointment au.equinoxsolstice.enchiridion.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks
    $result = $output -join "`n"
    $output | Write-Host
    if ($LASTEXITCODE -or $result -notmatch 'INSTRUMENTATION_CODE:\s*-1' -or $result -notmatch 'Passed \d+ appointment checks and UI actions') {
        throw "Appointment checks were not confirmed for $id."
    }
}
Write-Host 'Selected devices passed the synthetic appointment phase. Replacement-phone file recovery still requires manual 0.34 verification.'
