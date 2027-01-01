#!/usr/bin/env bash
# Run from the repository root in Ubuntu WSL.
set -eu
if [[ ! -f .env ]]; then
  (umask 077; printf 'RALLY_PASSWORD=%s\n' "$(tr -d '-' </proc/sys/kernel/random/uuid)" > .env)
fi
dist=rocketmq-all-5.3.2-bin-release
if [[ ! -f target/broker/$dist/lib/rocketmq-proxy-5.3.2.jar ]]; then
  mkdir -p target/broker
  curl -fL --retry 3 "https://archive.apache.org/dist/rocketmq/5.3.2/$dist.zip" -o target/rocket.zip
  python3 -m zipfile -e target/rocket.zip target/broker
fi
docker compose up -d
admin() {
  docker compose exec -T broker java -Xmx192m -cp 'conf:lib/*' org.apache.rocketmq.tools.command.MQAdminStartup "$@" </dev/null
}
for i in {1..120}; do
  if docker compose logs broker 2>&1 | grep -q 'proxy startup successfully'; then break; fi
  sleep 3
done
# Proxy startup may precede broker registration. mqadmin can report this with exit code 0.
create_topic() {
  for attempt in {1..6}; do
    local output
    output=$(admin updateTopic -n namesrv:9876 -c DefaultCluster -t "$@") || continue
    printf '%s\n' "$output"
    if [[ $output == *"create topic to "*" success"* ]]; then
      return 0
    fi
    sleep 3
  done
  return 1
}
# Also upgrade existing MySQL volumes without recreating the database.
for attempt in {1..60}; do
  if docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -urally rally' < src/main/resources/reservation-result.sql; then
    break
  fi
  if [[ $attempt == 60 ]]; then exit 1; fi
  sleep 2
done
create_topic rally-reserve -w 4 -r 4
create_topic rally-note -w 4 -r 4
create_topic rally-expire -w 4 -r 4 -a +message.type=DELAY
admin updateSubGroup -n namesrv:9876 -c DefaultCluster -g rally-workers
docker compose ps
