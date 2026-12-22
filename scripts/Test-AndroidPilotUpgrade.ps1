# Run against existing synthetic 0.36 sandboxes only. Never uninstall or clear a journal.
param(
    [Parameter(Mandatory)][string] $Serial,
    [Parameter(Mandatory)][ValidateSet("owner036","onboardingqa")][string] $Variant,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" })
)
$ErrorActionPreference = 'Stop'
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$aapt = Join-Path $Sdk 'build-tools\35.0.0\aapt2.exe'
$root = Split-Path $PSScriptRoot -Parent
$apk = Join-Path $root "build\android-$Variant\enchiridion-$Variant.apk"
$package = if ($Variant -eq "owner036") { "au.equinoxsolstice.enchiridion.owner036" } else { "au.equinoxsolstice.enchiridion.start.journalqa" }
$badge = (& $aapt dump badging $apk) -join "`n"
if ($LASTEXITCODE -or !$badge.Contains("package: name='$package' versionCode='46' versionName='0.37'")) { throw 'Unexpected upgrade build' }
if ($Variant -eq 'onboardingqa' -and $badge.Contains('android.permission.INTERNET')) { throw 'Expected offline sandbox' }
if ($Variant -eq 'owner036' -and $badge.Contains('application-debuggable')) { throw 'Unexpected debuggable owner app' }

function Get-PilotVersion {
    $info = (& $adb -s $Serial shell dumpsys package $package) -join "`n"
    if ($LASTEXITCODE -or $info -notmatch 'firstInstallTime=([^\r\n]+)') { throw 'No original installation' }
    $stamp = $Matches[1]
    if ($info -notmatch 'versionName=([^\s]+)') { throw 'Missing version' }
    return @{ Stamp=$stamp; Version=$Matches[1] }
}
function Get-FixtureChecksums {
    # The owner package is never inspected here.
    if ($Variant -ne 'onboardingqa') { throw 'Only synthetic fixtures may be compared' }
    $sums = & $adb -s $Serial shell run-as $package sha256sum shared_prefs/native-journal.xml shared_prefs/journal-settings.xml shared_prefs/privacy.xml shared_prefs/ai-summaries.xml
    if ($LASTEXITCODE -or $sums.Count -ne 4) { throw 'Missing 0.36 fixtures' }
    return ($sums -join "`n")
}
$old = Get-PilotVersion
if ($old.Version -ne '0.36') { throw 'Expected previous 0.36 install' }
if ($Variant -eq 'onboardingqa') { $before = Get-FixtureChecksums }
& $adb -s $Serial install --no-incremental -r $apk
if ($LASTEXITCODE) { throw 'Upgrade failed. Leave original installation intact.' }
$new = Get-PilotVersion
if ($new.Version -ne '0.37' -or $old.Stamp -ne $new.Stamp) { throw 'In-place upgrade not verified' }
Write-Output "$Variant 0.36 to 0.37, first install time unchanged"
if ($Variant -eq 'onboardingqa') {
    if ((Get-FixtureChecksums) -ne $before) { throw 'Synthetic data changed on installation' }
    Write-Output 'Journal, settings, privacy and AI preference files unchanged'
    $entry = "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks"
    $result = (& $adb -s $Serial shell am instrument -w -e phase day-reopen $entry) -join "`n"
    if ($LASTEXITCODE -or $result -notmatch 'Passed day-reopen' -or $result -notmatch 'INSTRUMENTATION_CODE: -1') { throw 'Journal reopen failed' }
    Write-Output 'Passed day-reopen after upgrade'
} else {
    & "$PSScriptRoot\Test-AndroidOwner.ps1" -Serial $Serial -Sdk $Sdk -Phase reopen
    & "$PSScriptRoot\Test-AndroidOwner.ps1" -Serial $Serial -Sdk $Sdk -Phase config
}
