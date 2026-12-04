
@echo off

title hAIr - Frontend

echo ==========================================
echo          INICIANDO FRONTEND HAIR
echo ==========================================
echo.

:: Acceder a la carpeta frontend.
cd /d "%~dp0frontend"
if errorlevel 1 (
    echo ERROR: No se encuentra la carpeta frontend.
    pause
    exit /b 1
)

:: Comprobar que Node.js esta instalado.
where node >nul 2>&1

if errorlevel 1 (
    echo ERROR: Node.js no esta instalado o no esta disponible.
    pause
    exit /b 1
)

:: Comprobar que npm esta disponible.
where npm.cmd >nul 2>&1

if errorlevel 1 (
    echo ERROR: npm no esta disponible.
    pause
    exit /b 1
)

:: Instalar dependencias si no existen.
if not exist "node_modules" (
    echo Instalando dependencias...
    call npm.cmd install

    if errorlevel 1 (
        echo ERROR: No se pudieron instalar las dependencias.
        pause
        exit /b 1
    )
)

:: Arrancar Vite.
echo Vite cargara automaticamente frontend\.env y frontend\.env.local.
echo Iniciando frontend...
if /i "%~1"=="--strict-port" (
    call npm.cmd run dev -- --port 5173 --strictPort
) else (
    call npm.cmd run dev
)
if errorlevel 1 (
    echo.
    echo ERROR: No se pudo iniciar el frontend.
    pause
    exit /b 1
)

pause
