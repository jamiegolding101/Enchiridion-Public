# Build the current Java sources and run the synthetic suites without ADB or signing keys.
param(
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }),
    [string] $Studio = 'C:\Program Files\Android\Android Studio'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$main = Join-Path $root 'android\app\src\main'
$android = Join-Path $Sdk 'platforms\android-35\android.jar'
$aapt = Join-Path $Sdk 'build-tools\35.0.0\aapt2.exe'
$layout = Join-Path $Studio 'plugins\design-tools\lib\layoutlib.jar'
$javac = Join-Path $Studio 'jbr\bin\javac.exe'
$java = Join-Path $Studio 'jbr\bin\java.exe'
foreach ($file in @($android, $aapt, $layout, $java, $javac)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing Android test input $file" }
}

# Generate R from this checkout. An earlier APK can have different resource IDs.
$out = Join-Path $root 'build\android-host'
New-Item -ItemType Directory -Path $out -Force | Out-Null
$manifest = [IO.File]::ReadAllText("$main\AndroidManifest.xml")
$manifest = $manifest.Replace('<manifest xmlns:', '<manifest package="au.equinoxsolstice.enchiridion.dev" xmlns:')
$manifest = $manifest.Replace('${applicationId}.patientpdf', 'au.equinoxsolstice.enchiridion.host.patientpdf')
$manifest = $manifest.Replace('@string/launcher_label', 'Enchiridion (Host checks)')
[IO.File]::WriteAllText("$out\AndroidManifest.xml", $manifest)
& $aapt compile --dir "$main\res" -o "$out\resources.zip"
if ($LASTEXITCODE) { throw 'Resource compilation failed' }
& $aapt link -I $android --manifest "$out\AndroidManifest.xml" --java $out -o "$out\resources.apk" "$out\resources.zip"
if ($LASTEXITCODE) { throw 'Resource linking failed' }

# Keep layoutlib off the app compiler classpath. It includes hidden Android APIs.
$app = @(Get-ChildItem -LiteralPath "$main\java" -Recurse -Filter '*.java' -File | Select-Object -ExpandProperty FullName)
$pdfJar = & "$PSScriptRoot\Get-PdfLibrary.ps1"
& $javac --release 17 -encoding UTF-8 -classpath "$android;$pdfJar" -d $out "$out\au\equinoxsolstice\enchiridion\dev\R.java" @app
if ($LASTEXITCODE) { throw 'Android source compilation failed' }

# layoutlib supplies working JSON and preference types for the host JVM.
$classpath = "$out;$layout;$android;$pdfJar"
$suites = @(Get-ChildItem -LiteralPath "$root\tests" -Filter '*.java' -File | Sort-Object Name)
if (!$suites.Count) { throw 'No Java tests found' }
$files = $suites.FullName
& $javac --release 17 -encoding UTF-8 -classpath $classpath -d $out @files
if ($LASTEXITCODE) { throw 'Java test compilation failed' }
foreach ($suite in $suites) {
    & $java -cp $classpath "au.equinoxsolstice.enchiridion.dev.$($suite.BaseName)"
    if ($LASTEXITCODE) { throw "Failed $($suite.BaseName)" }
}
Write-Output "Passed $($suites.Count) Android host suites."
