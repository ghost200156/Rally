#!/usr/bin/env bash
# Run from the repository root in Ubuntu WSL.
set -eu
if [[ ! -f .env ]]; then
  (umask 077; printf 'RALLY_PASSWORD=%s\n' "$(tr -d '-' </proc/sys/kernel/random/uuid)" > .env)
fi
docker compose up -d --wait
# Also upgrade existing MySQL volumes without recreating the database.
for attempt in {1..60}; do
  if docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -urally rally' < src/main/resources/reservation-result.sql; then
    break
  fi
  if [[ $attempt == 60 ]]; then exit 1; fi
  sleep 2
done
docker compose ps
