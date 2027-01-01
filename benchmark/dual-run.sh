#!/usr/bin/env bash
set -euo pipefail
set -a; source .env; set +a
export RALLY_DB='jdbc:mysql://127.0.0.1:13318/rally?connectionTimeZone=Asia/Shanghai&allowPublicKeyRetrieval=true&sslMode=DISABLED'
export REDIS_PORT=16390 KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:19093
until docker exec rallydual-mysql-1 sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -urally rally -e "SELECT 1 FROM lesson LIMIT 1"' >/dev/null 2>&1; do sleep 3; done
for port in 18765 18766; do
  java -Xmx320m -XX:ActiveProcessorCount=3 -jar "${1:-target/rally-1.0.0.jar}" --spring.profiles.active=cluster --server.port="$port" --rally.audit-ms=2000 >"target/$port.log" 2>&1 &
  echo $! >"target/$port.pid"
done
wait
