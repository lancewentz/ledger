#!/bin/bash
# Nightly demo reset (ledger-reset.timer): throws away the database so the dev seed rebuilds every business and login
# on the next start. Removes only the Postgres volume, never Caddy's (certificates; see docker-compose.prod.yml).
set -euo pipefail
cd /opt/ledger

docker compose down
docker volume rm ledger_postgres-data 2>/dev/null || true
docker compose up -d --wait --wait-timeout 300
echo "ledger demo reset done"
