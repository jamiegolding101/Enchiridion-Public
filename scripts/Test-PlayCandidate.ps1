# Run only the network-disabled synthetic companion. Never open the owner package.
param(
    [Parameter(Mandatory=$true)][string[]] $Serial,
    [string[]] $Phases = @('recent-summaries','daily-layout','review-flow','backup','backup-ui','backup-review','backup-access','backup-read-error','restore-return','manual-lock','discoveries','appointment','draft-restart','ask-journal',
        'milestones','search-filters','journal-search','calendar-periods','insight-windows',
        'prepare-writing','verify-writing','prepare-retry','verify-retry',
        'single-recovery','multipart-recovery','late-recovery','year-history','pdf','sharing'),
    [string] $TestApk,
    [switch] $UseInstalled,
    [string] $Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)
$ErrorActionPreference = 'Stop'
$adb = "$Sdk\platform-tools\adb.exe"
$package = 'au.equinoxsolstice.enchiridion.play.journalqa'
$apk = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\android-playqa\enchiridion-playqa.apk'
if ($TestApk) { $apk = (Resolve-Path -LiteralPath $TestApk).Path }
$expected = (Get-FileHash -LiteralPath $apk).Hash
if (!$Phases.Count -or @($Phases | Where-Object { $_ -cnotmatch '^[a-z-]+$' }).Count) {
    throw 'Choose named offline test phases.'
}
$badge = (& "$Sdk\build-tools\36.0.0\aapt2.exe" dump badging $apk) -join ' '
if ($LASTEXITCODE -or !$badge.Contains("package: name='$package'") -or $badge.Contains('android.permission.INTERNET') -or !$badge.Contains("targetSdkVersion:'36'")) {
    throw 'Expected only the offline API 36 Play sandbox.'
}
$failed = @()
foreach ($id in $Serial) {
    if (!$UseInstalled) {
        & $adb -s $id install -r $apk
        if ($LASTEXITCODE) { throw 'Sandbox install failed. Preserve existing data.' }
    }
    # Multiple 0.99 builds exist. Record the exact APK, never the phone serial.
    $installed = & $adb -s $id shell pm path $package
    if ($LASTEXITCODE -or @($installed).Count -ne 1 -or $installed -notmatch '^package:(/data/app/[a-zA-Z0-9_./~=-]+/base\.apk)$') {
        throw 'Expected a single installed offline companion.'
    }
    $digest = & $adb -s $id shell sha256sum $Matches[1]
    if ($LASTEXITCODE -or ($digest -split '\s+')[0] -ine $expected) { throw 'Different installed test build.' }
    Write-Output "Verified offline QA SHA-256 $expected"
    foreach ($phase in $Phases) {
        Write-Output "Checking $phase"
        $result = (& $adb -s $id shell am instrument -w -e phase $phase "$package/au.equinoxsolstice.enchiridion.dev.LiveChecks") -join [Environment]::NewLine
        if ($LASTEXITCODE -or $result -cnotmatch '(?m)^INSTRUMENTATION_CODE: -1\r?$' -or
            $result -cnotmatch '(?m)^INSTRUMENTATION_RESULT: checks=Passed [^\r\n]+') {
            $failed += $phase
            break
        }
        Write-Output "Passed $phase"
    }
}
if ($failed.Count) { throw "Unconfirmed phases: $($failed -join ', ')" }
