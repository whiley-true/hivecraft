#!/usr/bin/env bash
# Stops HiveCraft v2 (the app and the database). Nothing is deleted: start.sh carries on where it left off.
set -euo pipefail
cd "$(dirname "$0")"
docker compose down
