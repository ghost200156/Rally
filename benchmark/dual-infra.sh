#!/usr/bin/env bash
# Run from repository root, with .env prepared by infra.sh.
set -euo pipefail
export COMPOSE_PROJECT_NAME=rallydual KAFKA_PORT=19093
mkdir -p target
export COMPOSE_FILE=target/dual.yaml
sed -e 's|      - db:/var/lib/mysql|      - type: tmpfs\n        target: /var/lib/mysql|' -e 's/13316:/13318:/' -e 's/16389:/16390:/' -e 's|\./|../|g' compose.yaml > "$COMPOSE_FILE"
export COMPOSE_ENV_FILES="$PWD/.env"
set -a; source .env; set +a
if [[ ${1:-} == down ]]; then docker compose down -v; exit; fi
bash infra.sh
