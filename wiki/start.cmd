@echo off
rem Starts HiveCraft v2 in Docker (the database and the app) and opens it in the browser.
rem Needs Docker Desktop running. stop.cmd stops it; the data is kept.
setlocal
cd /d "%~dp0"

docker info >nul 2>&1
if errorlevel 1 (
  echo Docker is not running. Start Docker Desktop, wait until it says it is running, then run this again.
  pause
  exit /b 1
)
if not exist .env copy .env.example .env >nul

set "APP_PORT=8200"
for /f "usebackq tokens=1,* delims==" %%a in (".env") do if /i "%%a"=="APP_PORT" if not "%%b"=="" set "APP_PORT=%%b"

docker compose up -d --build --wait
if errorlevel 1 (
  echo.
  echo HiveCraft did not start. The lines above say why; "docker compose logs" has more.
  pause
  exit /b 1
)
echo.
echo HiveCraft is running at http://localhost:%APP_PORT%
start "" http://localhost:%APP_PORT%
endlocal
