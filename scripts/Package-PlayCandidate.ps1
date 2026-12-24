# Called by Build-Android.ps1 -PlayCandidate. Never sign a Play bundle with a debug key.
param(
    [switch] $CommercialPreview,
    [Parameter(Mandatory=$true)][string] $Folder,
    [Parameter(Mandatory=$true)][string] $Jdk,
    [Parameter(Mandatory=$true)][string] $VersionCode,
    [Parameter(Mandatory=$true)][string] $VersionName
)
$ErrorActionPreference = 'Stop'
$build = Split-Path $Folder -Parent
$tool = Join-Path $build 'bundletool-1.18.3.jar'
$expected = 'a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29'
if (!(Test-Path -LiteralPath $tool)) {
    Invoke-WebRequest 'https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar' -OutFile $tool
}
if ((Get-FileHash -LiteralPath $tool).Hash -ne $expected) { throw 'Check the Google bundletool download.' }
function Invoke-BundleTool([string[]] $Options) {
    & "$Jdk\bin\java.exe" -jar $tool @Options
    if ($LASTEXITCODE) { throw "bundletool failed at $($Options[0])" }
}

# A module zip has a separate folder for the manifest and for all executable code.
Add-Type -AssemblyName System.IO.Compression.FileSystem
$module = Join-Path $Folder 'base'
[IO.Compression.ZipFile]::ExtractToDirectory("$Folder\resources.apk", $module)
New-Item -ItemType Directory -Path "$module\manifest","$module\dex" | Out-Null
Move-Item -LiteralPath "$module\AndroidManifest.xml" -Destination "$module\manifest\AndroidManifest.xml"
Copy-Item -Path "$Folder\dex\classes*.dex" -Destination "$module\dex"
if ($CommercialPreview) {
    if (Test-Path "$module\assets\fern.cer") { throw 'Unexpected trial certificate.' }
    if (Get-ChildItem "$Folder\classes" -Recurse -Filter '*.class' | Where-Object { $_.Name -match '^(Fern|SharingDemoActivity|ReportAccess|ReportInvitation)' }) {
        throw 'Trial classes in the commercial preview.'
    }
}
if ((!$CommercialPreview -and !(Test-Path "$module\assets\fern.cer")) -or !(Test-Path "$module\dex\classes.dex")) { throw 'Incomplete bundle.' }
& "$Jdk\bin\jar.exe" --create --file "$Folder\base.zip" --no-manifest -C $module .
if ($LASTEXITCODE) { throw 'Could not package the base module.' }
$name = "Enchiridion-$VersionName-$VersionCode-UNSIGNED.aab"
if ($CommercialPreview) { $name = "CommercialPreview-$name" }
$bundle = Join-Path $Folder $name
Invoke-BundleTool @('build-bundle',"--modules=$Folder\base.zip","--output=$bundle")
Invoke-BundleTool @('validate',"--bundle=$bundle")
$xml = Invoke-BundleTool @('dump','manifest',"--bundle=$bundle")
$xml | Set-Content -Encoding utf8 "$Folder\manifest-verified.xml"
[xml] $manifest = $xml -join [Environment]::NewLine
$app = $manifest.manifest.application
if ($manifest.manifest.package -ne 'au.equinoxsolstice.enchiridion' -or
    $manifest.manifest.versionCode -ne $VersionCode -or $manifest.manifest.versionName -ne $VersionName -or
    $manifest.manifest.'uses-sdk'.targetSdkVersion -ne '36' -or
    $app.debuggable -eq 'true' -or $app.allowBackup -ne 'false' -or $app.usesCleartextTraffic -ne 'false' -or
    $manifest.manifest.instrumentation -or $app.'activity-alias' -or
    @($app.provider).Count -ne 1 -or $app.provider.name -ne 'au.equinoxsolstice.enchiridion.dev.PatientPdf' -or
    $app.provider.authorities -ne 'au.equinoxsolstice.enchiridion.patientpdf' -or
    $app.provider.exported -ne 'false' -or $app.provider.grantUriPermissions -ne 'true') { throw 'Unexpected release manifest.' }
$activities = @($app.activity)
$exported = @($activities | Where-Object { $_.exported -ne 'false' })
$expectedActivities = if ($CommercialPreview) { 2 } else { 4 }
if ($CommercialPreview -and $activities.name -notcontains 'au.equinoxsolstice.enchiridion.dev.BackupActivity') { throw 'Backup activity missing.' }
if ($activities.Count -ne $expectedActivities -or $exported.Count -ne 1 -or $exported[0].name -ne 'au.equinoxsolstice.enchiridion.dev.JournalActivity' -or
    (!$CommercialPreview -and $activities.name -notcontains 'au.equinoxsolstice.enchiridion.dev.FernWifiActivity')) { throw 'Check launcher and pilot activities.' }

# Review additions to permissions and entry points before creating a new Play artifact.
$allowed = @('INTERNET','ACCESS_NETWORK_STATE','USE_BIOMETRIC','POST_NOTIFICATIONS','RECEIVE_BOOT_COMPLETED')
$expectedPermissions = @($allowed | ForEach-Object { "android.permission.$_" })
if (Compare-Object $expectedPermissions @($manifest.manifest.'uses-permission'.name)) { throw 'Review permissions.' }
if ($app.service.permission -ne 'android.permission.BIND_JOB_SERVICE' -or $app.receiver.exported -ne 'false') {
    throw 'Check backup service and reminder receiver access.'
}
$archive = [IO.Compression.ZipFile]::OpenRead($bundle)
try {
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match '^base/assets/' -and
            $entry.FullName -notmatch '^base/assets/(fern\.cer$|com/tom_roush/)') { throw 'Unexpected packaged asset.' }
        if ($entry.FullName -match '\.(jks|keystore|pfx|p12|dpapi|pem|key|sqlite|db|pdf)$') { throw 'Unexpected private file type.' }
    }
} finally { $archive.Dispose() }

# Inspect the assembled bytecode as well as the inputs before copying the result.
if ($CommercialPreview) { & "$PSScriptRoot\Test-CommercialPreview.ps1" -Bundle $bundle }

# Publish a local copy only after validation, with an explicit unsigned filename.
$destination = Join-Path $build $name
Copy-Item -LiteralPath $bundle -Destination $destination -Force
Write-Output "Validated unsigned candidate $destination"
Write-Output "SHA-256 $((Get-FileHash -LiteralPath $destination).Hash)"
