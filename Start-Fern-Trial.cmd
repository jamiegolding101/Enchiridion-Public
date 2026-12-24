@echo off
setlocal
cd /d "%~dp0"
title Enchiridion - Fern Practice USB trial
echo.
echo Keep this window open. Use A069 for Maya, T450H for Noah or both.
echo Connect and unlock the test phone(s) before starting.
echo.
choice /c BMT /m "B = both, M = Maya only, T = Noah only"
if errorlevel 255 exit /b 1
if not errorlevel 1 exit /b 1
if errorlevel 3 (set "FERN_MODEL=T450H") else if errorlevel 2 (set "FERN_MODEL=A069") else (set "FERN_MODEL=")
echo.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $node=(Get-Command node.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source; if (!$node) { $runtime=(Get-Content -LiteralPath (Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\selected-framework') -Raw).Trim(); if ($runtime -notlike 'C:\Program Files\WindowsApps\OpenAI.CodexPrimaryRuntime.*') {throw 'Install Node 24 for this trial.'}; $node=Join-Path $runtime 'dependencies\node\bin\node.exe' }; if (!(Test-Path -LiteralPath 'build\android-backendqa\enchiridion-backendqa.apk')) {throw 'Build BackendQA before starting.'}; if ($env:FERN_MODEL) { & $node practitioner/trial.mjs $env:FERN_MODEL } else { & $node practitioner/trial.mjs }; exit $LASTEXITCODE"
echo.
pause
