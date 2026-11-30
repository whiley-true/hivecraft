#!/usr/bin/env bash
# For working on HiveCraft v2 on Linux or macOS (dev.cmd is the same thing for Windows): the database in
# Docker, the API (port 8200) and the frontend (port 5200) outside it, both in this terminal and both
# reloading when their code changes. Ctrl+C stops both. Needs Docker running, Python 3.13 and Node 22.
set -euo pipefail
cd "$(dirname "$0")"

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running (or this user may not use it). Start it, then run this again."
  exit 1
fi
[ -f .env ] || cp .env.example .env

# the app's container would hold port 8200: stop it, keep the database
docker compose stop api >/dev/null 2>&1 || true
docker compose up -d --wait db

python=python3
python3 -c "" >/dev/null 2>&1 || python=python
if [ ! -d backend/.venv ]; then
  echo "Setting up backend/.venv ..."
  "$python" -m venv backend/.venv
fi
venv_python="$PWD/backend/.venv/bin/python"
[ -x "$venv_python" ] || venv_python="$PWD/backend/.venv/Scripts/python" # Git Bash on Windows
if ! "$venv_python" -c "import fastapi, alembic, pytest" >/dev/null 2>&1; then
  "$venv_python" -m pip install -q -r backend/requirements-dev.txt
fi
if [ ! -d frontend/node_modules ]; then
  echo "Installing the frontend's packages ..."
  (cd frontend && npm install)
fi

(cd backend && "$venv_python" -m alembic upgrade head)

trap 'kill 0' EXIT
(cd backend && exec "$venv_python" -m uvicorn app.main:app --reload --port 8200) &
(cd frontend && exec npm run dev) &
echo
echo "HiveCraft (dev) is at http://localhost:5200 - Ctrl+C stops it"
wait
