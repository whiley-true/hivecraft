#!/usr/bin/env bash
# Opens the HiveCraft v2 menu: start, stop, dev, backups, set world (see README.md). Needs Python 3.
# Words after it run one command and exit: bash run_cli.sh start, bash run_cli.sh backup before the nether trip
cd "$(dirname "$0")"
python=python3
python3 -c "" >/dev/null 2>&1 || python=python
exec "$python" cli.py "$@"
