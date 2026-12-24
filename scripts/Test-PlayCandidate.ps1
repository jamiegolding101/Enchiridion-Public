# Run only the network-disabled synthetic companion. Never open the owner package.
param(
    [Parameter(Mandatory=$true)][string[]] $Serial,
    [string[]] $Phases = @('recent-summaries','daily-layout','review-flow','backup','backup-ui','backup-review','backup-access','backup-read-error','restore-return','manual-lock','discoveries','appointment','ask-journal',
        'milestones','search-filters','journal-search','calendar-periods','insight-windows',
        'prepare-writing','verify-writing','prepare-retry','verify-retry',
        'single-recovery','multipart-recovery','year-history','pdf','sharing'),
    [string] $Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)
$ErrorActionPreference = 'Stop'
$adb = "$Sdk\platform-tools\adb.exe"
$package = 'au.equinoxsolstice.enchiridion.play.journalqa'
$apk = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android-playqa\enchiridion-playqa.apk'
$badge = (& "$Sdk\build-tools\36.0.0\aapt2.exe" dump badging $apk) -join ' '
if ($LASTEXITCODE -or !$badge.Contains("package: name='$package'") -or $badge.Contains('android.permission.INTERNET') -or !$badge.Contains("targetSdkVersion:'36'")) {
    throw 'Expected only the offline API 36 Play sandbox.'
}
$failed = @()
foreach ($id in $Serial) {
    & $adb -s $id install -r $apk
    if ($LASTEXITCODE) { throw 'Sandbox install failed. Preserve existing data.' }
    foreach ($phase in $Phases) {
        if ($phase -notmatch '^[a-z-]+$') { throw 'Invalid test phase.' }
        Write-Output "$id $phase"
        $result = (& $adb -s $id shell am instrument -w -e phase $phase "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks") -join [Environment]::NewLine
        Write-Output $result
        if ($LASTEXITCODE -or $result -notmatch 'INSTRUMENTATION_CODE:\s*-1' -or $result -notmatch 'Passed') {
            $failed += "$id $phase"
        }
    }
}
if ($failed.Count) { throw "Unconfirmed phases: $($failed -join ', ')" }
