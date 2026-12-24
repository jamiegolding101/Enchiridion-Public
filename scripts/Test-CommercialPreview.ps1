# Inspect the final ZIP contents, independently of the source folders used to compile it.
# This test does not sign anything, contact Play or authorise a release.
param([Parameter(Mandatory=$true)][string]$Bundle)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$path = (Resolve-Path -LiteralPath $Bundle).Path
$archive = [IO.Compression.ZipFile]::OpenRead($path)
try {
    if (!$archive.GetEntry('base/manifest/AndroidManifest.xml')) { throw 'Missing bundle manifest.' }
    $required = @('JournalActivity','BackupActivity','PatientPdf','AutomaticBackup','JournalReminders')
    $classes = 'Lau/equinoxsolstice/enchiridion/dev/'
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match '\.(cer|p12|pem|jks|key|db|sqlite|dpapi|keystore|apk)$') {
            throw "Unexpected file in preview: $($entry.FullName)"
        }
        if ($entry.FullName -notmatch '/dex/[^/]+\.dex$') { continue }
        # Class descriptors are ASCII strings in every Android bytecode file.
        $reader = [IO.StreamReader]::new($entry.Open(), [Text.Encoding]::ASCII)
        try { $code = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($code -match ($classes + '(Fern|ReportAccess|ReportInvitation|SharingDemo|LiveChecks|OwnerPilot|BackupTestDocument)') -or $code.Contains('fern.cer')) {
            throw 'Trial or test code is present. Keep this build out of release preparation.'
        }
        $required = @($required | Where-Object { !$code.Contains($classes + $_ + ';') })
    }
    if ($required.Count) { throw "Missing classes: $required" }
} finally { $archive.Dispose() }
Write-Output "Commercial preview contents passed. SHA-256 $((Get-FileHash -LiteralPath $path).Hash)"
