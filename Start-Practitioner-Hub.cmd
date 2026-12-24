@echo off
setlocal
cd /d "%~dp0"
title Enchiridion - Private practitioner hub
echo This window is the owner console. Use fictional details only.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $selected=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\selected-framework'; if (Test-Path -LiteralPath $selected) { $runtime=(Get-Content -LiteralPath $selected -Raw).Trim(); if ($runtime -like 'C:\Program Files\WindowsApps\OpenAI.CodexPrimaryRuntime.*') { $node=Join-Path $runtime 'dependencies\node\bin\node.exe' } }; if (!$node) { $node=(Get-Command node.exe -CommandType Application).Source }; & $node practitioner/hub.mjs; exit $LASTEXITCODE"
if errorlevel 1 pause
