#!/usr/bin/env bash
# Creates a backup of the HiveCraft v2 world (see README.md, Backups). Quit the world to the title screen first.
# Words after the command name the backup: bash create_backup.sh before the nether trip
cd "$(dirname "$0")"
python=python3
python3 -c "" >/dev/null 2>&1 || python=python
exec "$python" tools/backup.py create "$@"
