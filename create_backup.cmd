@echo off
rem creates a backup of the HiveCraft v2 world (see README.md, Backups). Quit the world to the title screen first.
setlocal
python "%~dp0tools\backup.py" create %*
set "RC=%ERRORLEVEL%"
echo.
pause
exit /b %RC%
