@echo off
rem Opens the HiveCraft menu: the app, the dedicated server, the world, backups (see README.md). Needs Python 3.
rem Words after it run one command and exit: run_cli start, run_cli backup before the nether trip
rem The first run makes .venv beside this file and installs requirements.txt into it.
setlocal
set "ROOT=%~dp0"
set "PY=%ROOT%.venv\Scripts\python.exe"

if exist "%PY%" goto :packages
echo Setting up HiveCraft's menu (first run only) ...
python -m venv "%ROOT%.venv"
if errorlevel 1 goto :nopython

:packages
"%PY%" -c "import click, questionary" >nul 2>&1
if not errorlevel 1 goto :run
"%PY%" -m pip install -q --disable-pip-version-check -r "%ROOT%requirements.txt"
if errorlevel 1 goto :nopackages

:run
"%PY%" "%ROOT%cli.py" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (
  echo.
  pause
)
exit /b %RC%

:nopython
echo.
echo Python 3 was not found, or could not make .venv. Install it from https://www.python.org/downloads/
echo and tick "Add python.exe to PATH" in the installer, then run this again.
echo.
pause
exit /b 1

:nopackages
echo.
echo The menu's packages could not be installed (requirements.txt). Check the internet connection and run this again.
echo.
pause
exit /b 1
