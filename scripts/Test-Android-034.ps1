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
if ($LASTEXITCODE -or $badging -notmatch "package: name='au\.equinoxsolstice\.enchiridion\.journalqa' versionCode='36' versionName='0\.34'") {
    throw 'Refusing to install: expected offline 0.34 sandbox package.'
}
if ($badging -match 'android\.permission\.INTERNET') { throw 'Refusing a network-enabled sandbox.' }
$phases = [ordered]@{
    'backup' = 'Passed backup export, integrity, restore and conflict checks'
    'backup-ui' = 'Passed \d+ backup screen actions'
    'restore-return' = 'Passed \d+ restore return, lock and write checks'
    'prepare-restore-interrupt' = 'Passed \d+ prepare-restore-interrupt checks and UI actions'
    'verify-restore-interrupt' = 'Passed \d+ verify-restore-interrupt checks and UI actions'
}
Write-Host "Sandbox SHA-256: $((Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash)"
foreach ($id in $Serial) {
    Write-Host "Testing synthetic recovery records on $id"
    & $adb -s $id install -r $apk
    if ($LASTEXITCODE) { throw 'Installation failed. Do not uninstall or clear the app to retry.' }
    foreach ($phase in $phases.Keys) {
        Write-Host "Running $phase on $id"
        $output = & $adb -s $id shell am instrument -w -e phase $phase au.equinoxsolstice.enchiridion.journalqa/au.equinoxsolstice.enchiridion.dev.LiveChecks
        $exitCode = $LASTEXITCODE
        $result = $output -join "`n"
        $output | Write-Host
        if ($exitCode -or $result -notmatch 'INSTRUMENTATION_CODE:\s*-1' -or $result -notmatch $phases[$phase]) {
            throw "$phase was not confirmed for $id. Preserve the sandbox for investigation."
        }
    }
}
Write-Host 'Selected devices passed the offline synthetic recovery phases. Real picker, credentials, storage and cross-phone recovery still require manual verification.'
