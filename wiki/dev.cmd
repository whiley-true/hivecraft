@echo off
rem For working on HiveCraft v2: the database in Docker, the API (port 8200) and the frontend (port 5200)
rem outside it, each in its own window and each reloading when its code changes. Close a window to stop
rem that half. Needs Docker Desktop running, Python 3.13 and Node 22. The first run installs the rest.
setlocal
cd /d "%~dp0"

docker info >nul 2>&1
if errorlevel 1 (
  echo Docker is not running. Start Docker Desktop, wait until it says it is running, then run this again.
  exit /b 1
)
if not exist .env copy .env.example .env >nul

rem the app's container would hold port 8200: stop it, keep the database
docker compose stop api >nul 2>&1
docker compose up -d --wait db
if errorlevel 1 exit /b 1

if not exist backend\.venv\Scripts\python.exe (
  echo Setting up backend\.venv ...
  python -m venv backend\.venv || exit /b 1
  backend\.venv\Scripts\python -m pip install -q -r backend\requirements-dev.txt || exit /b 1
)
if not exist frontend\node_modules (
  echo Installing the frontend's packages ...
  pushd frontend
  call npm install || exit /b 1
  popd
)

start "HiveCraft v2 API (8200)" /D "%~dp0backend" cmd /k ".venv\Scripts\python -m alembic upgrade head && .venv\Scripts\python -m uvicorn app.main:app --reload --port 8200"
start "HiveCraft v2 web (5200)" /D "%~dp0frontend" cmd /k "npm run dev"

timeout /t 5 /nobreak >nul
start "" http://localhost:5200
endlocal
