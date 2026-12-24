param(
    [switch] $PlayCandidate,
    [switch] $CommercialPreview,
    [switch] $PlayQA,
    [switch] $QA,
    [switch] $OwnerPilot,
    [switch] $OfflinePilot,
    [switch] $PilotQA,
    [switch] $OnboardingQA,
    [switch] $JournalQA,
    [switch] $RecoveryQA,
    [switch] $ScheduleQA,
    [switch] $PdfQA,
    [switch] $AccessQA,
    [switch] $BackendQA,
    [switch] $UpgradeQA,
    [switch] $Previous,
    [switch] $Tester,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" }),
    [string] $Jdk = 'C:\Program Files\Android\Android Studio\jbr',
    [string] $KeyStore = "$env:USERPROFILE\.android\debug.keystore"
)

$ErrorActionPreference = 'Stop'
# Keep the Play bundle separate from every instrumented and development build.
if ($CommercialPreview) { $PlayCandidate = $true }
if ($PlayCandidate -and ($PSBoundParameters.Keys | Where-Object { $_ -notin 'PlayCandidate','CommercialPreview','Sdk','Jdk' })) {
    throw 'Build the Play candidate alone, without test flags or a signing key.'
}
if ($PlayQA) {
    if ($PSBoundParameters.Keys | Where-Object { $_ -notin 'PlayQA','Sdk','Jdk','KeyStore' }) { throw 'Build Play QA alone.' }
    $JournalQA = $true
}
$isolatedTests = @($ScheduleQA, $PdfQA, $AccessQA, $BackendQA) | Where-Object { $_ }
if (@($isolatedTests).Count -gt 1) { throw 'Build one isolated test package at a time.' }
if ($ScheduleQA -or $PdfQA -or $AccessQA -or $BackendQA) {
    if ($RecoveryQA -or $OnboardingQA -or $Previous) { throw 'Build isolated checks separately.' }
    $JournalQA = $true
}
$root = Split-Path $PSScriptRoot -Parent
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$api = Join-Path $Sdk 'platforms\android-35\android.jar'
if (($OfflinePilot -or $PilotQA) -and ($QA -or $OnboardingQA -or $JournalQA -or $RecoveryQA -or $UpgradeQA -or $Tester -or $OwnerPilot -or ($OfflinePilot -and $PilotQA))) {
    throw 'Build one pilot variant at a time.'
}
if ($PilotQA) { $JournalQA = $true }
if ($OnboardingQA) {
    if ($RecoveryQA) {throw 'Choose one offline package.'}
    $JournalQA = $true
}
if ($OwnerPilot -and ($QA -or $JournalQA -or $RecoveryQA -or $UpgradeQA -or $Tester)) {throw 'Owner pilot must be built separately.'}
if ($RecoveryQA) { $JournalQA = $true }
if (($QA -and $JournalQA) -or ($UpgradeQA -and ($QA -or $JournalQA))) { throw 'Choose one QA variant.' }
if ($Previous -and !$UpgradeQA) { throw 'The previous source tree is for upgrade tests only.' }
if ($Tester -and ($QA -or $JournalQA -or $UpgradeQA)) { throw 'Tester builds cannot contain QA instrumentation.' }
$variant = if ($Previous) { 'upgrade012' } elseif ($UpgradeQA) { 'upgrade-current' } elseif ($JournalQA) { 'journalqa' } elseif ($QA) { 'qa' } else { 'debug' }
if ($Tester) { $variant = 'tester' }
if ($RecoveryQA) { $variant = 'recoveryqa' }
if ($ScheduleQA) { $variant = 'scheduleqa' }
if ($PdfQA) { $variant = 'pdfqa' }
if ($AccessQA) { $variant = 'accessqa' }
if ($BackendQA) { $variant = 'backendqa' }
if ($OnboardingQA) { $variant = 'onboardingqa' }
if ($OfflinePilot) { $variant = 'offlinepilot' }
if ($PilotQA) { $variant = 'pilotqa' }
# Keep the existing owner app identity so the upgrade retains its local state.
if ($OwnerPilot) { $variant = 'owner036' }
$target = '35'
if ($PlayCandidate -or $PlayQA) {
    $target = '36'
    $tools = Join-Path $Sdk 'build-tools\36.0.0'
    $api = Join-Path $Sdk 'platforms\android-36\android.jar'
}
if ($PlayQA) { $variant = 'playqa' }
if ($PlayCandidate) { $variant = 'play-' + [guid]::NewGuid().ToString('N') }
$out = Join-Path $root "build\android-$variant"
$apk = Join-Path $out "enchiridion-$variant.apk"
$sourceRoot = if ($Previous) { Join-Path $root 'build\upgrade-012' } else { $root }
$main = Join-Path $sourceRoot 'android\app\src\main'
$config = Get-Content (Join-Path $sourceRoot 'android\app\build.gradle') -Raw
$versionCode = [regex]::Match($config, 'versionCode\s+(\d+)').Groups[1].Value
$versionName = [regex]::Match($config, "versionName\s+'([^']+)'").Groups[1].Value
$package = if ($JournalQA) { 'au.equinoxsolstice.enchiridion.journalqa' } elseif ($QA) { 'au.equinoxsolstice.enchiridion.qacheck' } else { 'au.equinoxsolstice.enchiridion.privatebeta' }
if ($PlayQA) { $package = 'au.equinoxsolstice.enchiridion.play.journalqa' }
if ($UpgradeQA) { $package = 'au.equinoxsolstice.enchiridion.upgradeqa' }
if ($RecoveryQA) { $package = 'au.equinoxsolstice.enchiridion.restore.journalqa' }
if ($ScheduleQA) { $package = 'au.equinoxsolstice.enchiridion.schedule.journalqa' }
if ($PdfQA) { $package = 'au.equinoxsolstice.enchiridion.pdf.journalqa' }
if ($AccessQA) { $package = 'au.equinoxsolstice.enchiridion.access.journalqa' }
if ($BackendQA) {
    $package = 'au.equinoxsolstice.enchiridion.backend.journalqa'
    $versionName = '0.90'
    $versionCode = '58'
}

if ($OnboardingQA) { $package = 'au.equinoxsolstice.enchiridion.start.journalqa' }
if ($OfflinePilot) { $package = 'au.equinoxsolstice.enchiridion.offlinepilot' }
if ($PilotQA) { $package = 'au.equinoxsolstice.enchiridion.offlinepilot.journalqa' }
if ($OwnerPilot) {
    $package = 'au.equinoxsolstice.enchiridion.owner036'
}

if ($PlayCandidate) {
    $package = 'au.equinoxsolstice.enchiridion'
}
if ($PlayCandidate -and !$CommercialPreview) {
    $certificate = Join-Path $root 'build\android-owner036\fern-public\fern.cer'
    if (!(Test-Path -LiteralPath $certificate)) { throw 'Missing public Fern pilot certificate. Build the owner pilot first.' }
}

function Invoke-Tool($exe, [string[]] $arguments) {
    & $exe @arguments
    if ($LASTEXITCODE) { throw "$exe failed with code $LASTEXITCODE" }
}
$inputs = @("$tools\aapt2.exe", $api, "$Jdk\bin\javac.exe")
if (!$PlayCandidate) { $inputs += $KeyStore }
foreach ($required in $inputs) {
    if (!(Test-Path -LiteralPath $required)) { throw "Required build input missing: $required" }
}
New-Item -ItemType Directory -Force -Path $out,"$out\generated","$out\classes","$out\dex" | Out-Null
$manifest = [IO.File]::ReadAllText("$main\AndroidManifest.xml")
$manifest = $manifest.Replace('<manifest xmlns:', '<manifest package="au.equinoxsolstice.enchiridion.dev" xmlns:')
$manifest = $manifest.Replace('${applicationId}.patientpdf', $package + '.patientpdf')
# The offline trial never offers a background export, even through a storage provider.
if ($OfflinePilot -or $PilotQA) {
    $manifest = $manifest.Replace('<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>','')
    $manifest = [regex]::Replace($manifest, '(?s)<service android:name="\.AutomaticBackup"[^>]*/>', '')
    if ($manifest -match 'AutomaticBackup|ACCESS_NETWORK_STATE') { throw 'Unexpected offline backup service.' }
}
$label = if ($JournalQA) { 'Enchiridion (Sandbox)' } elseif ($QA) { 'Enchiridion (QA)' } else { 'Enchiridion (Test)' }
if ($OwnerPilot) {
    $label = "Enchiridion (Owner $versionName)"
    $manifest = $manifest.Replace('</manifest>', ('<instrumentation android:name="au.equinoxsolstice.enchiridion.dev.OwnerPilot" android:targetPackage="' + $package + '"/></manifest>'))
}
if ($OfflinePilot) {
    $label = "Enchiridion (Offline $versionName)"
    $manifest = $manifest.Replace('<uses-permission android:name="android.permission.INTERNET"/>','')
    $manifest = [regex]::Replace($manifest, '(?s)<intent-filter>\s*<action android:name="android.intent.action.VIEW".*?</intent-filter>', '')
    if ($manifest -match 'android.permission.INTERNET|BROWSABLE|instrumentation') { throw 'Unexpected offline pilot capability.' }
}
if ($PlayCandidate) { $label = 'Enchiridion' }
$manifest = $manifest.Replace('@string/launcher_label', $label)
if ($CommercialPreview) {
    $manifest = [regex]::Replace($manifest, '(?s)<activity android:name="\.SharingDemoActivity"[^>]*/>', '')
} elseif ($PlayCandidate -or $OwnerPilot -or $BackendQA) {
    # Only these builds have the public certificate for this computer.
    $manifest = $manifest.Replace('</application>', '<activity android:name=".FernWifiActivity" android:exported="false" android:configChanges="orientation|screenSize|keyboardHidden|uiMode"/></application>')
}
if ($JournalQA -or $UpgradeQA) {
    # Only the backend test needs network access. Keep every offline check offline.
    if (!$BackendQA) {
        $manifest = $manifest.Replace('<uses-permission android:name="android.permission.INTERNET"/>','')
    } elseif ($package -ne 'au.equinoxsolstice.enchiridion.backend.journalqa') {
        throw 'Unexpected package for backend test.'
    }
    $manifest = $manifest.Replace('android:scheme="enchiridion-journal"', 'android:scheme="enchiridion-sandbox"')
    # Only instrumentation needs to start the synthetic activity. Leave the
    # normal launcher free of look-alike test journals.
    $manifest = $manifest.Replace('<category android:name="android.intent.category.LAUNCHER"/>','')
    $manifest = $manifest.Replace('android:exported="true"', 'android:exported="false"')
    if (!$BackendQA -and $manifest.Contains('android.permission.INTERNET')) { throw 'The journal sandbox must remain offline.' }
    if ($JournalQA) {
        $manifest = $manifest.Replace('</application>', ('<provider android:name=".BackupTestDocument" android:authorities="' + $package + '.backup" android:exported="false"/></application>'))
    }
    if ($BackendQA) {
        $manifest = $manifest.Replace('</application>', '<activity android:name=".FernTrialActivity" android:exported="false" android:excludeFromRecents="true" android:configChanges="orientation|screenSize|keyboardHidden|uiMode"/></application>')
        $manifest = $manifest.Replace('</application>', '<activity android:name=".SharingReviewActivity" android:exported="false"/></application>')
        $manifest = $manifest.Replace('</application>', '<activity android:name=".AccountRecoveryActivity" android:exported="false" android:windowSoftInputMode="adjustResize|stateAlwaysHidden"/></application>')
    }
    if ($PdfQA) {
        $manifest = $manifest.Replace('</application>', '<activity android:name=".PdfPickerChecks" android:exported="false"/></application>')
    }
    # This private picker test belongs only to the synthetic replacement-phone app.
    if ($RecoveryQA) {
        $manifest = $manifest.Replace('</application>', '<activity android:name=".DriveCheckActivity" android:exported="false"/></application>')
    }
    $runner = if ($UpgradeQA) { 'UpgradeChecks' } else { 'LiveChecks' }
    $manifest = $manifest.Replace('</manifest>', ('<instrumentation android:name="au.equinoxsolstice.enchiridion.dev.' + $runner + '" android:targetPackage="' + $package + '"/></manifest>'))
}
if ($QA) {
    $manifest = $manifest.Replace('android:scheme="enchiridion-journal"', 'android:scheme="enchiridion-qa-journal"')
    $manifest = $manifest.Replace('</application>', '<activity android:name=".ChatGptConnectionCheck" android:label="ChatGPT connection check" android:launchMode="singleTask" android:exported="true"><intent-filter><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.DEFAULT"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="enchiridion-check" android:host="return"/></intent-filter></activity></application>')
    $manifest = $manifest.Replace('</manifest>', '<instrumentation android:name="au.equinoxsolstice.enchiridion.dev.LiveChecks" android:targetPackage="au.equinoxsolstice.enchiridion.qacheck"/></manifest>')
    $manifest = $manifest.Replace('</manifest>', '<instrumentation android:name="au.equinoxsolstice.enchiridion.dev.ConnectionProtocolChecks" android:targetPackage="au.equinoxsolstice.enchiridion.qacheck"/></manifest>')
    $manifest = $manifest.Replace('</manifest>', '<instrumentation android:name="au.equinoxsolstice.enchiridion.dev.CredentialStoreChecks" android:targetPackage="au.equinoxsolstice.enchiridion.qacheck"/></manifest>')
}
[IO.File]::WriteAllText("$out\AndroidManifest.xml", $manifest)
Invoke-Tool "$tools\aapt2.exe" @('compile','--dir',"$main\res",'-o',"$out\resources.zip")
$linkOptions = @('link','-I',$api,'--manifest',"$out\AndroidManifest.xml",'--rename-manifest-package',
    $package,'--version-code',$versionCode,'--version-name',$versionName,'--min-sdk-version','26','--target-sdk-version',$target)
if (!$PlayCandidate -and !$Tester -and !$OwnerPilot -and !$OfflinePilot) { $linkOptions += '--debug-mode' }
$compilePath = $api
$libraries = @()
if (!$Previous) {
    $pdfFolder = "$root\build\pdf-library"
    if ($PlayCandidate -or $PlayQA) {
        $pdfFolder = Join-Path $out ('pdf-' + [guid]::NewGuid().ToString('N'))
        $pdfJar = & "$PSScriptRoot\Get-PdfLibrary.ps1" -ExtractTo $pdfFolder
    } else { $pdfJar = & "$PSScriptRoot\Get-PdfLibrary.ps1" }
    $compilePath += ";$pdfJar"
    $libraries += $pdfJar
    $linkOptions += @('-A', "$pdfFolder\assets")
}
if ($CommercialPreview) {
    $linkOptions += '--proto-format'
} elseif ($PlayCandidate) {
    # Stage only the public certificate, never the directory containing it.
    $publicAssets = Join-Path $out 'fern-public'
    New-Item -ItemType Directory -Path $publicAssets | Out-Null
    $publicCert = [System.Security.Cryptography.X509Certificates.X509Certificate2]::new($certificate)
    try {
        if ($publicCert.HasPrivateKey -or $publicCert.Subject -ne 'CN=fern.test' -or
            $publicCert.NotBefore -gt [DateTime]::Now -or $publicCert.NotAfter -le [DateTime]::Now) {
            throw 'Expected a current, public-only Fern test certificate.'
        }
        [IO.File]::WriteAllBytes("$publicAssets\fern.cer", $publicCert.RawData)
    } finally { $publicCert.Dispose() }
    $linkOptions += @('-A', $publicAssets, '--proto-format')
} elseif ($OwnerPilot -or $BackendQA) {
    $publicAssets = Join-Path $out 'fern-public'
    New-Item -ItemType Directory -Force -Path $publicAssets | Out-Null
    & "$root\practitioner\Fern-Certificate.ps1" -PublicFile "$publicAssets\fern.cer"
    $linkOptions += @('-A', $publicAssets)
}
Invoke-Tool "$tools\aapt2.exe" ($linkOptions + @('--java',"$out\generated",'-o',"$out\resources.apk","$out\resources.zip"))
$sourceDirs = @("$main\java","$out\generated")
if ($OwnerPilot) { $sourceDirs += Join-Path $root 'qa\owner' }
if ($QA -or $JournalQA) { $sourceDirs += Join-Path $root 'qa\java' }
if ($UpgradeQA) { $sourceDirs += Join-Path $root 'qa\upgrade' }
$sources = @(Get-ChildItem $sourceDirs -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
# Compile the preview without the fictional activities or trial network clients.
if ($CommercialPreview) {
    $sources = @($sources | Where-Object { (Split-Path $_ -Leaf) -notmatch '^(Fern.*|PracticeTrials|SharingDemoActivity|ReportAccess|ReportInvitation)\.java$' })
    $sources += Join-Path $root 'android\commercial\PracticeTrials.java'
}
Invoke-Tool "$Jdk\bin\javac.exe" (@('--release','17','-encoding','UTF-8','-classpath',$compilePath,'-d',"$out\classes") + $sources)
Invoke-Tool "$Jdk\bin\jar.exe" @('cf',"$out\classes.jar",'-C',"$out\classes",'.')
Invoke-Tool "$Jdk\bin\java.exe" (@('-cp',"$tools\lib\d8.jar",'com.android.tools.r8.D8','--lib',$api,'--min-api','26',
    '--output',"$out\dex","$out\classes.jar") + $libraries)
if ($PlayCandidate) {
    & "$PSScriptRoot\Package-PlayCandidate.ps1" -Folder $out -Jdk $Jdk -VersionCode $versionCode -VersionName $versionName -CommercialPreview:$CommercialPreview
    return
}
Copy-Item -LiteralPath "$out\resources.apk" -Destination "$out\combined.apk" -Force
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open("$out\combined.apk", [IO.Compression.ZipArchiveMode]::Update)
try {
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, "$out\dex\classes.dex", 'classes.dex',
        [IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally { $archive.Dispose() }
Invoke-Tool "$tools\zipalign.exe" @('-f','4',"$out\combined.apk","$out\aligned.apk")
Invoke-Tool "$Jdk\bin\java.exe" @('-jar',"$tools\lib\apksigner.jar",'sign','--ks',$KeyStore,
    '--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--key-pass','pass:android','--out',$apk,"$out\aligned.apk")
Invoke-Tool "$Jdk\bin\java.exe" @('-jar',"$tools\lib\apksigner.jar",'verify','--verbose',$apk)
if ($OfflinePilot) {
    $tree = & "$tools\aapt2.exe" dump xmltree --file AndroidManifest.xml $apk
    if ($LASTEXITCODE -or ($tree -match 'INTERNET|instrumentation|BROWSABLE|android:debuggable') -or !($tree -match 'android.intent.category.LAUNCHER')) { throw 'Unsafe offline APK.' }
}
if ($Tester) {
    $badging = & "$tools\aapt2.exe" dump badging $apk
    if ($LASTEXITCODE -or ($badging -match 'application-debuggable') -or !($badging -match "name='au.equinoxsolstice.enchiridion.privatebeta'")) {
        throw 'Unexpected tester package or debug flag.'
    }
    $tree = & "$tools\aapt2.exe" dump xmltree --file AndroidManifest.xml $apk
    if ($LASTEXITCODE -or ($tree -match 'instrumentation|ConnectionCheck|android:debuggable')) { throw 'Unexpected QA content.' }
    Write-Output "Private tester APK signed with the local development key. SHA-256 $((Get-FileHash -LiteralPath $apk).Hash)"
}
Write-Output "Built $package $versionName ($versionCode): $apk"
