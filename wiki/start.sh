#!/usr/bin/env bash
# Starts HiveCraft v2 in Docker (the database and the app) and opens it in the browser.
# Linux and macOS; start.cmd is the same thing for Windows. Needs Docker running. stop.sh stops it.
set -euo pipefail
cd "$(dirname "$0")"

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running (or this user may not use it). Start it, then run this again."
  exit 1
fi
[ -f .env ] || cp .env.example .env

port=$(sed -n 's/^APP_PORT=//p' .env | tr -d '[:space:]')
port=${port:-8200}

docker compose up -d --build --wait
echo
echo "HiveCraft is running at http://localhost:$port"
if command -v xdg-open >/dev/null 2>&1; then
  xdg-open "http://localhost:$port" >/dev/null 2>&1 || true
elif command -v open >/dev/null 2>&1; then
  open "http://localhost:$port" || true
fi
