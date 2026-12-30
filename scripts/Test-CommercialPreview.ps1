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
        # Also reject named app stores. JSON and XML remain valid for ordinary resources.
        $privateStore = '(^|/)(native-journal\.xml|journal-settings\.xml|privacy\.xml|ai-summaries\.xml|scheduled-backup\.json|summaries\.json|(?:week-|month-|quarter-|year-)?\d{4}-\d\d-\d\d\.json|reports/[0-9a-f-]{36}\.json)$'
        # Include temporary copies from an interrupted write and Windows
        # separators from archive tools. Match the original filename too.
        $entryName = $entry.FullName.Replace('\','/')
        $originalName = $entryName -replace '(?:\.(?:tmp|part|partial|new))+$',''
        if ($originalName -match $privateStore -or
            $originalName -match '\.(cer|p8|p12|pem|jks|key|draft|enc|db|sqlite|sqlite3|(?:db|sqlite|sqlite3)-(?:wal|shm|journal)|dpapi|keystore|pdf|apks|xapk|apk|aab|ipa|pfx|bak)$') {
            throw 'Unexpected private or non-release file in preview.'
        }
        if ($entryName -notmatch '/dex/[^/]+\.dex$') { continue }
        # Class descriptors are ASCII strings in every Android bytecode file.
        $reader = [IO.StreamReader]::new($entry.Open(), [Text.Encoding]::ASCII)
        try { $code = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($code -match ($classes + '(Fern|ReportAccess|ReportInvitation|SharingDemo|LiveChecks|PdfChecks|PdfPickerChecks|RotationRetryChecks|BackendChecks|BackupChecks|ConnectionProtocolChecks|CredentialStoreChecks|ChatGptProtocolChecks|FieldFiles|FieldChecks|MigrationChecks|ReplacementChecks|DriveCheckActivity|OwnerPilot|BackupTestDocument|AccountRecoveryActivity|ChatGptConnectionCheck|SharingReviewActivity|TrendJournal|UpgradeChecks)') -or $code.Contains('fern.cer')) {
            throw 'Trial or test code is present. Keep this build out of release preparation.'
        }
        $required = @($required | Where-Object { !$code.Contains($classes + $_ + ';') })
    }
    if ($required.Count) { throw "Missing classes: $required" }
} finally { $archive.Dispose() }
Write-Output "Commercial preview contents passed. SHA-256 $((Get-FileHash -LiteralPath $path).Hash)"
