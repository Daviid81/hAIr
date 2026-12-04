
@echo off

title hAIr - Backend

echo ==========================================
echo          INICIANDO BACKEND HAIR
echo ==========================================
echo.

:: Ejecutar el script PowerShell.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\iniciar-backend.ps1"
if errorlevel 1 (
    echo.
    echo ERROR: No se pudo iniciar el backend. Revisa el mensaje anterior.
    pause
    exit /b 1
)

echo.
echo ==========================================
echo          BACKEND FINALIZADO
echo ==========================================

pause
