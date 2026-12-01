@echo off
rem Opens the HiveCraft v2 menu: start, stop, dev, backups, set world (see README.md). Needs Python 3.
rem Words after it run one command and exit: run_cli start, run_cli backup before the nether trip
setlocal
python "%~dp0cli.py" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (
  echo.
  pause
)
exit /b %RC%
