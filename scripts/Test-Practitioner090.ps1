# Automated fictional rehearsal only. No provider account, card or owner journal.
# Node drives the paired practitioner inbox. ADB drives only the test packages.
param([switch] $SkipExpiry)
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot '..\practitioner\check-wifi.mjs'
$node = (Get-Command node.exe -CommandType Application).Source

function Invoke-FernRound([string] $label, [string[]] $options) {
    Write-Output "Starting $label"
    & $node $runner @options
    if ($LASTEXITCODE -ne 0) { throw "Stopped after a failed check in $label" }
    Write-Output "Passed $label"
}

# One invitation for each fictional patient. Swap models between fresh trials
# so both devices exercise Riley's decisions without sharing a patient account.
foreach ($model in 'T450H','A069') {
    $extra = @()
    if ($model -eq 'A069') { $extra = @('-swap') }
    Invoke-FernRound "Riley statement only on $model" (@('-short','-pilot') + $extra)
    Invoke-FernRound "Riley agreement, review and local refund on $model" (@('-pilot') + $extra)
    Invoke-FernRound "Riley simulated ChatGPT permission on $model" (@('-chat','-pilot') + $extra)
}
Invoke-FernRound 'Separate earlier-week permission with Maya and Noah' @('-goals')
if (!$SkipExpiry) {
    Invoke-FernRound 'Full five-minute expiry with Riley and Maya' @('-expire')
} else {
    Write-Output 'Timed expiry omitted from this run.'
}
