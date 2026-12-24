@echo off
setlocal
cd /d "%~dp0"
title Enchiridion - Fern Practice Wi-Fi trial
echo.
echo Keep this window open. Use the same Wi-Fi on the phone and computer.
echo No cable needed. Use fictional examples only.
echo.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $selected=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\selected-framework'; if (Test-Path -LiteralPath $selected) { $runtime=(Get-Content -LiteralPath $selected -Raw).Trim(); if ($runtime -like 'C:\Program Files\WindowsApps\OpenAI.CodexPrimaryRuntime.*') { $node=Join-Path $runtime 'dependencies\node\bin\node.exe' } }; if (!$node) { $node=(Get-Command node.exe -CommandType Application).Source }; & $node practitioner/wifi.mjs; exit $LASTEXITCODE"
echo.
pause
