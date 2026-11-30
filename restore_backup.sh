#!/usr/bin/env bash
# Restores a backup of the HiveCraft v2 world (see README.md, Backups). Quit the world and stop the app first.
cd "$(dirname "$0")"
python=python3
python3 -c "" >/dev/null 2>&1 || python=python
exec "$python" tools/backup.py restore "$@"
