@echo off
setlocal
cd /d "%~dp0"
title Enchiridion - Fictional account backup
echo Creates a new local copy and checks it without replacing your hub.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $selected=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\selected-framework'; if (Test-Path -LiteralPath $selected) { $runtime=(Get-Content -LiteralPath $selected -Raw).Trim(); if ($runtime -like 'C:\Program Files\WindowsApps\OpenAI.CodexPrimaryRuntime.*') { $node=Join-Path $runtime 'dependencies\node\bin\node.exe' } }; if (!$node) { $node=(Get-Command node.exe -CommandType Application).Source }; & $node practitioner/hub-backup.mjs; exit $LASTEXITCODE"
set "result=%errorlevel%"
pause
exit /b %result%
