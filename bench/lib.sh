# Shared by the tests that run against Docker Compose. They use a workspace of their own and delete it at the end.
root="$(cd "$(dirname "$0")/../.." && pwd)"
compose() { docker compose -f "$root/infra/compose.yaml" --profile app --profile monitoring "$@"; }
admin() { compose run --rm --no-deps -T -e SPRING_PROFILES_ACTIVE=admin api "$@" 2> /dev/null; }
new_key() { admin create-key "$1" import | sed -n 's/^Key: //p' | tr -d '\r'; }
sql() { docker exec -i account-pulse-postgres-1 psql -qAt -U accountpulse -d accountpulse "$@"; }
lag() { # Messages that the worker has not stored yet, asked to Kafka
  docker exec -e KAFKA_HEAP_OPTS=-Xmx128m account-pulse-kafka-1 /opt/kafka/bin/kafka-consumer-groups.sh \
    --bootstrap-server localhost:19092 --describe --group account-pulse-worker 2> /dev/null \
    | awk '$2 == "events.raw" && $6 ~ /^[0-9]+$/ {sum += $6} END {print sum + 0}'
}
prometheus() { curl -s 127.0.0.1:9090/api/v1/query --data-urlencode "query=$1" | sed -n 's/.*"value":\[[^,]*,"\([^"]*\)".*/\1/p'; }
wait_for_api() { for i in $(seq 90); do curl -sf 127.0.0.1:8080/actuator/health/readiness > /dev/null && return; sleep 1; done; return 1; }
delete_workspace() {
  for table in daily_activity events feature_first_uses accounts end_users api_keys workspace_members; do
    echo "DELETE FROM $table WHERE workspace_id = (SELECT id FROM workspaces WHERE slug = '$1');"
  done | sql -1
  sql -c "DELETE FROM workspaces WHERE slug = '$1'"
}
