@echo off
setlocal
title hAIr - Inicio del proyecto
cd /d "%~dp0"

powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\iniciar-proyecto.ps1"
set "EXIT_CODE=%ERRORLEVEL%"

if not "%EXIT_CODE%"=="0" (
    echo.
    echo ERROR: No se pudo iniciar hAIr. Revisa los mensajes anteriores.
    pause
)

exit /b %EXIT_CODE%
