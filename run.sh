#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
jar=target/rally-1.0.0.jar
[[ -f "$jar" ]] || { echo "Run mvn package first"; exit 1; }
if [[ ! -f .env ]] || ! docker container inspect rally-kafka-1 >/dev/null 2>&1; then
  bash infra.sh
else
  docker compose start
fi
set -a
source .env
set +a
for attempt in {1..180}; do
  if docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -urally rally -e "SELECT 1 FROM lesson LIMIT 1"' >/dev/null 2>&1 &&
     docker compose exec -T redis redis-cli ping | grep -q PONG &&
     docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9094 --list 2>/dev/null; then
    exec java -Xmx512m -XX:ActiveProcessorCount=6 -jar "$jar" --spring.profiles.active=cluster --server.port=18763
  fi
  sleep 5
done
docker compose ps
exit 1
