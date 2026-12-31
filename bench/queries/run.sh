#!/bin/sh
# Times the dashboard's own queries on 2 million events, in containers that it deletes at the end, and saves their plans.
# Usage: bench/queries/run.sh <folder for the results>      (needs the image: docker compose ... build api)
# With KEEP=1 the database stays, and the next run uses the same data. IMAGE chooses another build of the API.
set -e
here="$(cd "$(dirname "$0")" && pwd)"
out="$here/${1:?Usage: run.sh <folder>}"
mkdir -p "$out"
sql() { docker exec -i bench-postgres psql -q -U accountpulse -d accountpulse "$@"; }
[ -n "$KEEP" ] || trap 'docker rm -fv bench-api bench-postgres > /dev/null 2>&1; docker network rm bench > /dev/null 2>&1' EXIT
docker rm -fv bench-api > /dev/null 2>&1 || true
if ! docker container inspect bench-postgres > /dev/null 2>&1; then
  docker network create bench > /dev/null
  # The same memory settings as the demo. auto_explain writes the plan of each query to the log.
  docker run -d --name bench-postgres --network bench --shm-size 256m -e POSTGRES_USER=accountpulse \
    -e POSTGRES_PASSWORD=accountpulse -e POSTGRES_DB=accountpulse postgres:18.7-alpine3.24 \
    -c shared_preload_libraries=auto_explain -c auto_explain.log_analyze=on \
    -c auto_explain.log_buffers=on -c auto_explain.log_timing=off > /dev/null
  until docker exec bench-postgres pg_isready -h 127.0.0.1 -U accountpulse > /dev/null 2>&1; do sleep 1; done
  for migration in $(ls "$here"/../../backend/src/main/resources/db/migration/V*.sql | sort -V); do sql -v ON_ERROR_STOP=1 < "$migration"; done
  sql < "$here/data.sql" > /dev/null
fi
sql -At -c "SELECT 'events: ' || count(*) FROM events" -c "SELECT 'rollup rows: ' || count(*) FROM daily_activity" \
  -c "SELECT 'size of events: ' || pg_size_pretty(sum(pg_total_relation_size(inhrelid))) FROM pg_inherits WHERE inhparent = 'events'::regclass" \
  -c "SELECT 'size of rollups: ' || pg_size_pretty(pg_total_relation_size('daily_activity'))" > "$out/summary.txt"
docker run -d --name bench-api --network bench -p 127.0.0.1:18080:8080 -e SPRING_PROFILES_ACTIVE=api \
  -e DATABASE_URL=jdbc:postgresql://bench-postgres:5432/accountpulse -e SPRING_FLYWAY_ENABLED=false \
  -e QUERY_CACHE_TTL=0s -e KAFKA_BOOTSTRAP_SERVERS=localhost:1 "${IMAGE:-account-pulse}" > /dev/null
for i in $(seq 90); do curl -sf localhost:18080/actuator/health/liveness > /dev/null && break; sleep 1; done
sql -c "ALTER SYSTEM SET auto_explain.log_min_duration = 5" -c "SELECT pg_reload_conf()" > /dev/null

to=$(date -u -v-1d +%F 2> /dev/null || date -u -d yesterday +%F)
from=$(date -u -v-90d +%F 2> /dev/null || date -u -d '90 days ago' +%F)
steps="step=session.started&step=note.created&step=report.exported&from=$from&to=$to&window=7"
measure() {
  # The first ones warm up the JVM and the cache of PostgreSQL. The median of the next 9 counts.
  for i in 1 2 3; do curl -sf -o /dev/null "localhost:18080/api/$2"; done
  mark=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  median=$(for i in $(seq 9); do curl -sf -o /dev/null -w '%{time_total}\n' "localhost:18080/api/$2"; done | sort -n | sed -n 5p)
  printf '%-20s %5.0f ms\n' "$1" "$(echo "$median * 1000" | bc)" | tee -a "$out/summary.txt"
  sleep 1
  # Only the plans of the last request.
  docker logs --since "$mark" bench-postgres 2>&1 | awk '/LOG:  duration:/ {n++} {print n "\t" $0}' | awk -F'\t' -v q="$1" '
    {last[$1] = last[$1] substr($0, index($0, "\t") + 1) "\n"; if ($1 > max) max = $1} END {for (i = max - (q == "accounts" || q == "account" ? 2 : 0); i <= max; i++) printf "%s", last[i]}' \
    | sed 's/^.*LOG:  duration/duration/' > "$out/$1.txt"
}
measure overview overview
measure accounts accounts
measure account 'account?id=account-1'
measure trends "trends?from=$from&to=$to"
measure trends-one-account "trends?from=$from&to=$to&account=account-1"
measure funnel-by-account "funnel?$steps"
measure funnel-by-user "funnel?$steps&by=user"
measure retention retention
