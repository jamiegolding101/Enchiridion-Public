param(
    [Parameter(Mandatory)][string] $Serial,
    [ValidateSet('config','reauth','live','reopen')][string] $Phase = 'config',
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" })
)
$ErrorActionPreference = 'Stop'
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$package = 'au.equinoxsolstice.enchiridion.owner036'
$classes = 'au.equinoxsolstice.enchiridion.dev'
$version = & $adb -s $Serial shell dumpsys package $package | Select-String 'versionName=0\.39$'
if ($LASTEXITCODE) { throw 'Check the USB connection and debugging authorisation before retrying.' }
if (!$version) { throw 'Install the 0.39 OwnerPilot build on this phone first.' }

# A locked screen prevents the owner activity from resuming. Fail before launching
# instrumentation so a blocked UI cannot be mistaken for a missing archive.
$policy = (& $adb -s $Serial shell dumpsys window policy) -join ' '
if ($policy -match 'mKeyguardUnlocked=\s*false|KeyguardServiceDelegate\s+showing=true') {
    throw 'Unlock the phone before running the owner check.'
}

# Log only the runner's fixed milestones. Never print a browser URL, token or journal.
$passed = $false
$complete = $false
& $adb -s $Serial shell am instrument -w -e phase $Phase "$package/$classes.OwnerPilot" | ForEach-Object {
    if ($_ -match '^INSTRUMENTATION_(STATUS: stage|RESULT: (checks|stopped))=') { Write-Output $_ }
    if ($_ -match "^INSTRUMENTATION_RESULT: checks=Passed $Phase( without sending)?$") { $passed = $true }
    if ($_ -eq 'INSTRUMENTATION_CODE: -1') { $complete = $true }
}
$exit = $LASTEXITCODE
# Instrumentation ends the app process. Otherwise Android can expose Chrome's
# old sign-in page even after a verified connection. Only open the owner app.
if ($exit -eq 0) {
    & $adb -s $Serial shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$package/$classes.JournalActivity" | Out-Null
    if ($LASTEXITCODE) { throw 'Could not reopen the owner app.' }
}
if ($exit -ne 0 -or !$passed -or !$complete) { throw "Owner check did not pass ($Phase). Check the last stage before continuing." }
Write-Output "Passed $Phase. Owner app reopened."
