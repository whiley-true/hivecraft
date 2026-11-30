@echo off
rem restores a backup of the HiveCraft v2 world (see README.md, Backups). Quit the world to the title screen first.
setlocal
python "%~dp0tools\backup.py" restore %*
set "RC=%ERRORLEVEL%"
echo.
pause
exit /b %RC%
