# Inspect the packaged APK. A development build may pass rehearsal checks
# while still containing tools that must never ship to the public.
param(
    [Parameter(Mandatory)] [string] $Apk,
    [switch] $ReleaseCandidate,
    [string] $ExpectedPackage,
    [string] $ExpectedSignerSha256,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }),
    [string] $Jdk = 'C:\Program Files\Android\Android Studio\jbr'
)
$ErrorActionPreference = 'Stop'
$path = (Resolve-Path -LiteralPath $Apk).Path
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$xml = & "$tools\aapt2.exe" dump xmltree --file AndroidManifest.xml $path
if ($LASTEXITCODE -or !$xml) { throw 'Could not inspect packaged manifest.' }
$signature = & "$Jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" verify --print-certs --verbose $path
if ($LASTEXITCODE -or !($signature -match 'Verified using v[23] scheme .*: true')) {
    throw 'Required Android signature verification failed.'
}
$manifest = $xml -join "`n"
$package = [regex]::Match($manifest,'A: package="([^"]+)"').Groups[1].Value
$certificate = [regex]::Match(($signature -join "`n"),'certificate SHA-256 digest: ([a-fA-F0-9]{64})').Groups[1].Value
$issues = [System.Collections.Generic.List[string]]::new()
function Check-PackageRule([bool] $Passed, [string] $Reason) {
    if (!$Passed) { $issues.Add($Reason) }
}
Check-PackageRule ($manifest -match ':allowBackup\([^)]+\)=false') 'System backup must be disabled.'
Check-PackageRule ($manifest -match ':usesCleartextTraffic\([^)]+\)=false') 'Cleartext traffic must be disabled.'
Check-PackageRule ($manifest -notmatch ':debuggable\([^)]+\)=true') 'Debugging is enabled.'
Check-PackageRule ($manifest -match 'android.intent.category.LAUNCHER') 'Missing launcher.'
Check-PackageRule ($certificate.Length -eq 64) 'No signing fingerprint found.'

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($path)
try {
    $files = $archive.Entries.FullName
    Check-PackageRule (!($files -match '\.(p12|jks|keystore|dpapi|sqlite|pem|key)$')) 'Unexpected private file in APK.'
    $hasCertificate = $files -contains 'assets/fern.cer'
} finally {
    $archive.Dispose()
}

if ($ReleaseCandidate) {
    Check-PackageRule ($ExpectedPackage -and $ExpectedPackage -eq $package) 'Missing or incorrect production application ID.'
    Check-PackageRule ($ExpectedSignerSha256 -and $ExpectedSignerSha256 -eq $certificate) 'Missing or incorrect production signer.'
    Check-PackageRule (!($signature -match 'CN=Android Debug')) 'Development signing certificate.'
    Check-PackageRule ($package -notmatch '(owner036|journalqa|privatebeta|offlinepilot|qacheck)$') 'Pilot or test application ID.'
    Check-PackageRule ($manifest -notmatch 'E: instrumentation') 'Test instrumentation found.'
    Check-PackageRule (!$hasCertificate -and $manifest -notmatch 'FernWifiActivity|FernTrialActivity|SharingDemoActivity') 'Demonstration features present.'
} else {
    Check-PackageRule ($package -eq 'au.equinoxsolstice.enchiridion.owner036') 'Unexpected owner package.'
    Check-PackageRule ($manifest -match 'FernWifiActivity[^\n]*\n\s+A: [^ \n]*:exported\([^)]+\)=false') 'Wi-Fi screen missing or exposed.'
    Check-PackageRule ($manifest -notmatch 'LiveChecks|FernTrialActivity|BackupTestDocument') 'QA tools in owner package.'
    Check-PackageRule $hasCertificate 'Missing public Wi-Fi certificate.'
}
Write-Output "Inspected $package"
Write-Output ("APK SHA-256 " + (Get-FileHash -LiteralPath $path).Hash)
if ($issues.Count) { throw ($issues -join ' ') }
Write-Output 'APK checks passed for the selected mode. Independent reviews and a launch decision are still required.'
