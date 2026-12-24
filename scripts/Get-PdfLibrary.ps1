param([string] $ExtractTo)

# The direct SDK build needs the same Android library as Gradle.
# Verify the archive before extracting code or font resources.
$ErrorActionPreference = 'Stop'
$folder = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\pdf-library'
New-Item -ItemType Directory -Force $folder | Out-Null
$archive = Join-Path $folder 'pdf.aar'
if (!(Test-Path -LiteralPath $archive)) {
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar' -OutFile $archive
}
if ((Get-FileHash $archive).Hash -ne '30277F879CFD571DB2A137582C95516A0D4EA6778E945519BC58CA93D57D88C7') {
    throw 'Unexpected PDFBox archive. Check the download before building.'
}
# Use a fresh folder for Play so unrelated cached assets cannot be bundled.
if (!$ExtractTo) { $ExtractTo = $folder }
else { New-Item -ItemType Directory -Path $ExtractTo | Out-Null }
tar.exe -xf $archive -C $ExtractTo classes.jar assets
if ($LASTEXITCODE) { throw 'Could not unpack PDFBox.' }
Join-Path $ExtractTo 'classes.jar'
