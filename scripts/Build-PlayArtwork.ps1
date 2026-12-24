# Render the book and star from the Android launcher mark at store sizes.
# Optional phone captures come exclusively from the fictional Play test package.
param([string]$Fixtures)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$directory=Join-Path (Split-Path $PSScriptRoot -Parent) 'build/play-artwork-092'
New-Item -ItemType Directory -Force $directory | Out-Null
$green=[Drawing.ColorTranslator]::FromHtml('#173E33')
$paper=[Drawing.ColorTranslator]::FromHtml('#F6F6EE')
$cream=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#EAF1DF'))
$gold=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#E8BB74'))
$ink=[Drawing.SolidBrush]::new($green)
function New-Canvas([int]$w,[int]$h,$background) {
    $script:canvas=[Drawing.Bitmap]::new($w,$h)
    $script:g=[Drawing.Graphics]::FromImage($canvas)
    $g.SmoothingMode='AntiAlias'
    $g.TextRenderingHint='AntiAliasGridFit'
    $g.InterpolationMode='HighQualityBicubic'
    $g.Clear($background)
}
function Save-Canvas([string]$name) {
    $canvas.Save((Join-Path $directory "$name.png"),[Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose()
    $canvas.Dispose()
}
function Write-ArtworkText($text,$fontName,$size,$brush,$x,$y,[switch]$Center) {
    $font=[Drawing.Font]::new($fontName,[float]$size,[Drawing.FontStyle]::Regular,[Drawing.GraphicsUnit]::Pixel)
    if($Center) { $x-=($g.MeasureString($text,$font).Width/2) }
    $g.DrawString($text,$font,$brush,[float]$x,[float]$y)
    $font.Dispose()
}
function Draw-BookMark([float]$x,[float]$y,[float]$scale) {
    $state=$g.Save()
    $g.TranslateTransform($x,$y)
    $g.ScaleTransform($scale,$scale)
    $book=[Drawing.Drawing2D.GraphicsPath]::new()
    $book.AddBezier(26,39,37,37,46,40,54,47)
    $book.AddBezier(54,47,62,40,71,37,82,39)
    $book.AddLine(82,39,82,70)
    $book.AddBezier(82,70,72,69,63,72,54,80)
    $book.AddBezier(54,80,45,72,36,69,26,70)
    $book.CloseFigure()
    $g.FillPath($cream,$book)
    $book.Dispose()
    $pen=[Drawing.Pen]::new($green,3.25)
    $pen.StartCap='Round'
    $pen.EndCap='Round'
    $g.DrawLine($pen,54,49,54,77)
    foreach($n in 54,61){
        $g.DrawBezier($pen,33,$n,39,$n,43,($n+1),47,($n+4))
        $g.DrawBezier($pen,61,($n+4),65,($n+1),69,$n,75,$n)
    }
    $pen.Dispose()
    $star=[Drawing.Point[]]@('54,18','57,26','65,29','57,32','54,40','51,32','43,29','51,26' | ForEach-Object { $a=$_.Split(',');[Drawing.Point]::new([int]$a[0],[int]$a[1]) })
    $g.FillPolygon($gold,$star)
    $g.Restore($state)
}
New-Canvas 512 512 $green
Draw-BookMark -68 -38 6
Save-Canvas 'Enchiridion-icon'
New-Canvas 1024 500 $green
Draw-BookMark 6 22 4.5
Write-ArtworkText 'Enchiridion' Georgia 79 $cream 429 163
Write-ArtworkText 'Your journal. Your choice.' 'Segoe UI' 32 $gold 438 281
Save-Canvas 'Enchiridion-feature'
if($Fixtures){
    $pages=[ordered]@{goals='Your day at a glance';seven='See your week';discoveries='Explore patterns';visit='Prepare for a visit'}
    foreach($key in $pages.Keys){
        $image=[Drawing.Image]::FromFile((Resolve-Path (Join-Path $Fixtures "$key.png")).Path)
        New-Canvas 1080 1920 $paper
        Write-ArtworkText 'ENCHIRIDION' 'Segoe UI' 31 $ink 540 37 -Center
        Write-ArtworkText $pages[$key] Georgia 67 $ink 540 97 -Center
        $h=1640
        $w=[int]($image.Width*$h/$image.Height)
        if($w -gt 1010){ throw 'Inspect the source aspect ratio before rendering.' }
        $g.DrawImage($image,[Drawing.Rectangle]::new([int]((1080-$w)/2),204,$w,$h))
        $image.Dispose()
        Write-ArtworkText 'Fictional example' 'Segoe UI' 27 $ink 540 1862 -Center
        Save-Canvas $key
    }
}
$ink.Dispose()
$cream.Dispose()
$gold.Dispose()
Write-Output $directory
