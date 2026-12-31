#!/bin/bash
# Raises the number of events per second until something cannot keep up. Needs the "app" and "monitoring" profiles up.
# Usage: bench/capacity/run.sh [events per second ...]
set -e
. "$(dirname "$0")/../lib.sh"
SECONDS_EACH=30
trap 'delete_workspace capacity' EXIT
admin create-workspace capacity "Capacity test" > /dev/null
keys=$(for i in 1 2 3 4 5; do new_key capacity; done | paste -sd, -)

load() {
  docker run --rm --network account-pulse_default -v "$root/bench/capacity:/test:ro" -e API=http://api:8080 \
    -e KEYS="$keys" -e RATE="$1" -e DURATION="$2" grafana/k6:2.4.0 run --quiet /test/load.js 2> /dev/null
}
load 1000 15s > /dev/null # Warms up the JVM
printf '| Target/s | Sent/s | Median | p95 | Not accepted | Most waiting | Time to catch up | CPU api | worker | postgres | kafka |\n|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n'
work=$(mktemp -d)
stored() { sql -c "SELECT count(*) FROM events WHERE workspace_id = (SELECT id FROM workspaces WHERE slug = 'capacity')"; }
for rate in ${@:-5000 10000 15000 20000 25000 30000}; do
  before=$(stored)
  load "$rate" "${SECONDS_EACH}s" > "$work/k6" &
  sleep 8
  for i in 1 2 3 4; do docker stats --no-stream --format '{{.Name}} {{.CPUPerc}}'; sleep 1; done > "$work/cpu"
  wait %1
  ended=$(date +%s)
  # Both numbers come from Prometheus, which reads the lag every 5 seconds. Rounded to that.
  while [ "$(prometheus 'sum(kafka_consumergroup_lag{consumergroup="account-pulse-worker"})')" != 0 ]; do sleep 1; done
  caught_up=$(($(date +%s) - ended))
  most=$(prometheus "max_over_time(sum(kafka_consumergroup_lag{consumergroup=\"account-pulse-worker\"})[$((SECONDS_EACH + caught_up))s:5s])")
  read -r sent median p95 failed dropped accepted < "$work/k6"
  # 100% is one of the CPUs
  use() { awk -v name="account-pulse-$1-1" '$1 == name {sum += $2; n++} END {printf "%.0f%%", sum / n}' "$work/cpu"; }
  echo "| $rate | $((sent / SECONDS_EACH)) | $median ms | $p95 ms | $((failed + dropped)) requests | $most | $caught_up s | $(use api) | $(use worker) | $(use postgres) | $(use kafka) |"
  # A request that timed out may have been stored too, so there can be more than k6 saw accepted.
  missing=$((accepted - $(stored) + before))
  [ "$missing" -le 0 ] || echo "LOST: $missing accepted events are not in the database"
  sleep 5
done
