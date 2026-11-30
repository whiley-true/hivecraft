@echo off
rem Stops HiveCraft v2 (the app and the database). Nothing is deleted: start.cmd carries on where it left off.
cd /d "%~dp0"
docker compose down
