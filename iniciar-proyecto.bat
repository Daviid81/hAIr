@echo off
setlocal

set "PROJECT_ROOT=%~dp0"
set "BACKEND_URL=http://localhost:8080/api/prueba"
set "WAIT_SECONDS=0"
set "MAX_WAIT_SECONDS=300"

title hAIr - Inicio del proyecto
echo ==========================================
echo          INICIANDO PROYECTO HAIR
echo ==========================================
echo.

if not exist "%PROJECT_ROOT%scripts\iniciar-backend.ps1" (
    echo ERROR: No se encuentra el script de inicio del backend.
    pause
    exit /b 1
)

if not exist "%PROJECT_ROOT%iniciar-frontend.bat" (
    echo ERROR: No se encuentra el script de inicio del frontend.
    pause
    exit /b 1
)

where curl.exe >nul 2>&1
if errorlevel 1 (
    echo ERROR: No se encuentra curl.exe, necesario para comprobar el backend.
    pause
    exit /b 1
)

echo Iniciando backend en una ventana independiente...
start "hAIr - Backend" "%ComSpec%" /k ""%PROJECT_ROOT%iniciar-backed.bat""

echo Esperando a que el backend responda correctamente...

:wait_for_backend
curl.exe --fail --silent --max-time 2 "%BACKEND_URL%" 2>nul | findstr /c:"funciona correctamente." >nul
if not errorlevel 1 goto backend_ready

if %WAIT_SECONDS% GEQ %MAX_WAIT_SECONDS% goto backend_timeout
timeout /t 1 /nobreak >nul
set /a WAIT_SECONDS+=3
goto wait_for_backend

:backend_ready
echo El backend esta listo.
echo.
echo Iniciando frontend en una ventana independiente...
start "hAIr - Frontend" "%ComSpec%" /k ""%PROJECT_ROOT%iniciar-frontend.bat""
exit /b 0

:backend_timeout
echo.
echo ERROR: El backend no respondio correctamente en %MAX_WAIT_SECONDS% segundos.
echo El frontend no se ha iniciado. Revisa la ventana del backend para ver el error.
pause
exit /b 1