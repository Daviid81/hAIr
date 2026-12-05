@echo off
setlocal
title hAIr - Backend
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\iniciar-backend.ps1"
if errorlevel 1 (
    echo ERROR: No se pudo iniciar el backend.
    pause
    exit /b 1
)
exit /b 0
