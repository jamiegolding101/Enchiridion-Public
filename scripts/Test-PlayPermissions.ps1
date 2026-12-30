# Exercise a compiled manifest without editing it or publishing an app.
param([Parameter(Mandatory)][string]$File, [switch]$PersonalPreview)
$ErrorActionPreference='Stop'
$raw=Get-Content -LiteralPath $File -Raw
$check=Join-Path $PSScriptRoot 'Check-PlayPermissions.ps1'
& $check -Manifest ([xml]$raw) -PersonalPreview:$PersonalPreview
$permission = if ($PersonalPreview) { 'ACCESS_NETWORK_STATE' } else { 'INTERNET' }
foreach($bad in @(
    $raw.Replace('android:maxSdkVersion="28"',''),
    $raw.Replace('maxSdkVersion="28"','maxSdkVersion="29"'),
    $raw.Replace($permission,'CAMERA'),
    $raw.Replace($permission,'USE_BIOMETRIC'),
    $raw.Replace('uses-permission ','uses-permission-sdk-23 ')
)){
    [xml]$candidate=$bad
    $blocked=$false
    try { & $check -Manifest $candidate -PersonalPreview:$PersonalPreview } catch { $blocked=$true }
    if(!$blocked){throw 'Unsafe permission fixture accepted'}
}
Write-Output 'Passed compiled manifest and five rejected variants'
if ($PersonalPreview) {
    foreach ($bad in @(
        $raw.Replace('ACCESS_NETWORK_STATE','INTERNET'),
        $raw.Replace('android.intent.action.MAIN','android.intent.action.VIEW'),
        $raw.Replace('</activity>', '<intent-filter><action android:name="android.intent.action.VIEW"/></intent-filter></activity>')
    )) {
        $blocked = $false
        try { & $check -Manifest ([xml]$bad) -PersonalPreview } catch { $blocked = $true }
        if (!$blocked) { throw 'Personal allowed an internet permission or browser entry point.' }
    }
    Write-Output 'Passed three Personal exclusions'
}
