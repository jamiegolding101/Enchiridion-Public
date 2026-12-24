@echo off
setlocal
cd /d "%~dp0"
title Enchiridion - Fern Practice two-phone ChatGPT check
echo This test uses the two fictional Android QA profiles on A069 and T450H.
echo Connect both phones by USB and private Wi-Fi. Close any other Fern trial.
echo Open the local link shown below and check your ChatGPT plan before signing in.
echo Sign-in triggers two fictional requests. No API or billing fallback.
echo.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $selected=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\selected-framework'; if (Test-Path -LiteralPath $selected) { $runtime=(Get-Content -LiteralPath $selected -Raw).Trim(); if ($runtime -like 'C:\Program Files\WindowsApps\OpenAI.CodexPrimaryRuntime.*') { $node=Join-Path $runtime 'dependencies\node\bin\node.exe' } }; if (!$node) { $node=(Get-Command node.exe -CommandType Application).Source }; & $node practitioner/check-wifi.mjs -live; exit $LASTEXITCODE"
if errorlevel 1 (echo Test incomplete. Check the last status above.) else (echo Both fictional ChatGPT checks passed.)
pause
