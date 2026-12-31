#!/bin/bash
# Kills one component at a time while events arrive, and checks that each accepted event is stored exactly once.
# Needs the "app" and "monitoring" profiles up, and Node. Usage: bench/failures/run.sh [component:seconds down ...]
set -e
. "$(dirname "$0")/../lib.sh"
cleanup() {
  docker start account-pulse-{postgres,kafka,redis,api,worker}-1 > /dev/null
  for i in $(seq 60); do sql -c "SELECT 1" > /dev/null 2>&1 && break; sleep 1; done
  delete_workspace failures
}
trap cleanup EXIT
admin create-workspace failures "Failure test" > /dev/null
export KEY=$(new_key failures)
ws="(SELECT id FROM workspaces WHERE slug = 'failures')"
total=0
printf '| Killed | Down for | Other answers of the API | Slowest batch accepted after | All stored after | Lost | Counted twice |\n|---|---:|---|---:|---:|---:|---:|\n'
result=$(mktemp)
for failure in ${@:-worker:15 redis:15 kafka:15 postgres:15 postgres:45 api:10}; do
  name=${failure%:*} down=${failure#*:}
  node "$root/bench/failures/client.mjs" $((down + 15)) > "$result" &
  sleep 5
  docker kill "account-pulse-$name-1" > /dev/null # SIGKILL: no time to finish anything
  sleep "$down"
  docker start "account-pulse-$name-1" > /dev/null
  back=$(date +%s)
  wait %1
  IFS='|' read -r accepted slowest others < "$result"
  total=$((total + accepted))
  # Stops when everything is stored, or when nothing new has arrived for 60 seconds.
  stored=0 changed=$(date +%s)
  while [ "$stored" -lt "$total" ] && [ $(($(date +%s) - changed)) -lt 60 ]; do
    now=$(sql -c "SELECT count(*) FROM events WHERE workspace_id = $ws" 2> /dev/null || echo "$stored")
    [ "$now" = "$stored" ] || changed=$(date +%s)
    stored=$now
    sleep 1
  done
  took=$(($(date +%s) - back))
  sleep 5 # For repeated messages that are still on their way
  read -r unique counted <<< "$(sql -F ' ' -c "SELECT (SELECT count(DISTINCT event_id) FROM events WHERE workspace_id = $ws), (SELECT sum(events) FROM daily_activity WHERE workspace_id = $ws)")"
  echo "| $name | $down s | $others | $slowest s | $took s | $((total - unique)) | $((counted - unique)) |"
done
