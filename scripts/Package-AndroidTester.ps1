# Package only the verified APK and instructions. No credentials, source, or journal files.
param(
    [switch] $OfflinePilot,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{64}$')][string] $ExpectedSha256,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\AppData\Local\Android\Sdk" }),
    [string] $Jdk = 'C:\Program Files\Android\Android Studio\jbr'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$apk = Join-Path $root 'build\android-tester\enchiridion-tester.apk'
$guide = Join-Path $root 'docs\TESTER-GUIDE.md'
$expectedPackage = 'au.equinoxsolstice.enchiridion.privatebeta'
if ($OfflinePilot) {
    $apk = Join-Path $root 'build\android-offlinepilot\enchiridion-offlinepilot.apk'
    $guide = Join-Path $root 'docs\OFFLINE-PILOT.md'
    $expectedPackage = 'au.equinoxsolstice.enchiridion.offlinepilot'
}
$hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash
if ($hash -ne $ExpectedSha256) { throw 'This is not the tested APK.' }
& "$Jdk\bin\java.exe" -jar "$tools\lib\apksigner.jar" verify $apk
if ($LASTEXITCODE) { throw 'APK signature verification failed.' }
$description = & "$tools\aapt2.exe" dump badging $apk
if ($LASTEXITCODE -or ($description -match 'application-debuggable') -or
        !($description -match "^package: name='$([regex]::Escape($expectedPackage))' ")) {
    throw 'Expected a non-debuggable private tester APK.'
}
$tree = & "$tools\aapt2.exe" dump xmltree --file AndroidManifest.xml $apk
if ($LASTEXITCODE -or ($tree -match 'instrumentation|android:debuggable') -or ($OfflinePilot -and ($tree -match 'INTERNET|BROWSABLE'))) {
    throw 'Unexpected manifest capability.'
}
$version = [regex]::Match(($description -join ' '), "versionName='([0-9.]+)'").Groups[1].Value
if (!$version -or !(Get-Content -LiteralPath $guide -First 1).Contains("Enchiridion $version |")) {
    throw 'Update the tester guide to match the APK.'
}
$name = if ($OfflinePilot) { "Enchiridion-Offline-$version" } else { "Enchiridion-$version" }
$dir = Join-Path $root "build\private-tester\$version-$($hash.Substring(0,8))"
New-Item -ItemType Directory -Path $dir -Force | Out-Null
$copy = Join-Path $dir "$name.apk"
$info = Join-Path $dir 'TESTER-GUIDE.txt'
$sums = Join-Path $dir 'SHA256.txt'
Copy-Item -LiteralPath $apk -Destination $copy -Force
Copy-Item -LiteralPath $guide -Destination $info -Force
[IO.File]::WriteAllText($sums, "$hash  $name.apk" + [Environment]::NewLine)
$zip = Join-Path $dir "$name-Android.zip"
Compress-Archive -LiteralPath @($copy,$info,$sums) -DestinationPath $zip -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($zip)
try {
    if ($archive.Entries.Count -ne 3) { throw 'Unexpected package contents.' }
    foreach ($file in @($copy,$info,$sums)) {
        $entry = $archive.GetEntry((Split-Path $file -Leaf))
        $stream = $entry.Open()
        try { $entryHash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
        finally { $stream.Dispose() }
        if ($entryHash -ne (Get-FileHash -LiteralPath $file).Hash) { throw 'Package verification failed.' }
        if ($file -eq $copy -and $entryHash -ne $ExpectedSha256) { throw 'APK changed during packaging.' }
    }
} finally { $archive.Dispose() }
Write-Output "Verified private Android tester kit $zip"
