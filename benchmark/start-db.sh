#!/usr/bin/env bash
# Creates an isolated temporary MySQL container. Never point this at the demo volume.
set -e
set -a; . ./.env; set +a
docker run --name rally-bench-db -d --tmpfs /var/lib/mysql:rw,size=1024m -p 127.0.0.1:13317:3306 -e MYSQL_INITDB_SKIP_TZINFO=1 -e MYSQL_DATABASE=rally -e MYSQL_USER=rally -e MYSQL_PASSWORD="$RALLY_PASSWORD" -e MYSQL_RANDOM_ROOT_PASSWORD=yes -v "$PWD/src/main/resources/schema.sql:/docker-entrypoint-initdb.d/01.sql:ro" -v "$PWD/src/main/resources/data.sql:/docker-entrypoint-initdb.d/02.sql:ro" -v "$PWD/benchmark/seed.sql:/docker-entrypoint-initdb.d/03.sql:ro" mysql:8.0 --skip-log-bin --default-time-zone=+08:00
