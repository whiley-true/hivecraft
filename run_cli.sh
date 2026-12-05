#!/usr/bin/env bash
# Opens the HiveCraft menu: the app, the dedicated server, the world, backups (see README.md). Needs Python 3.
# Words after it run one command and exit: bash run_cli.sh start, bash run_cli.sh backup before the nether trip
# The first run makes .venv beside this file and installs requirements.txt into it.
cd "$(dirname "$0")" || exit 1
python=python3
python3 -c "" >/dev/null 2>&1 || python=python

venv=.venv/bin/python
[ -f .venv/Scripts/python.exe ] && venv=.venv/Scripts/python.exe  # Git Bash on Windows
if [ ! -f "$venv" ]; then
  echo "Setting up HiveCraft's menu (first run only) ..."
  if ! "$python" -m venv .venv; then
    echo
    echo "Python 3 could not make .venv. On Debian and Ubuntu: sudo apt install python3-venv, then run this again."
    exit 1
  fi
  [ -f .venv/Scripts/python.exe ] && venv=.venv/Scripts/python.exe
fi
if ! "$venv" -c "import click, questionary" >/dev/null 2>&1; then
  if ! "$venv" -m pip install -q --disable-pip-version-check -r requirements.txt; then
    echo
    echo "The menu's packages could not be installed (requirements.txt). Check the internet connection and run this again."
    exit 1
  fi
fi
exec "$venv" cli.py "$@"
