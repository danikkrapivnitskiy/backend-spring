#!/usr/bin/env bash
# Manual check (not part of CI): SIGTERM must let an in-flight request finish and refuse new ones.
# Needs Docker, curl, openssl, JDK. Usage: scripts/graceful-shutdown-check.sh
#
# The slow request needs no production hook: an open psql transaction holds an Idempotency-Key row,
# so POST /tasks with the same key blocks in the idempotency claim until that transaction ends.
# The hold (4 s) is shorter than spring.jdbc.template.query-timeout (5 s), otherwise the waiter would get 409.
set -euo pipefail
cd "$(dirname "$0")/.."

PORT=18080
MGMT_PORT=18081
HOLD_SECONDS=4
KEY=$(uuidgen | tr 'A-Z' 'a-z')
WORK=$(mktemp -d)
APP_PID=""

cleanup() {
  [[ -n "$APP_PID" ]] && kill -9 "$APP_PID" 2>/dev/null || true
  rm -rf "$WORK"
}
trap cleanup EXIT

psql_exec() { docker compose exec -T postgres psql -U tasks -d tasks -qAt "$@"; }

echo "== build jar and start Postgres"
./mvnw -B -q -DskipTests package
JAR=$(ls target/*.jar | grep -v '\.original$' | head -n1)
docker compose up -d --wait postgres

echo "== start $JAR (profile dev, port $PORT)"
SPRING_PROFILES_ACTIVE=dev SERVER_PORT=$PORT MANAGEMENT_SERVER_PORT=$MGMT_PORT \
  java -jar "$JAR" >"$WORK/app.log" 2>&1 &
APP_PID=$!
for _ in $(seq 1 60); do
  curl -sf "localhost:$PORT/actuator/health/readiness" >/dev/null && break
  sleep 1
done
curl -sf "localhost:$PORT/actuator/health/readiness" >/dev/null || { echo "FAIL: app did not start"; exit 1; }

TOKEN=$(scripts/mint-token.sh shutdown-check)

echo "== hold key $KEY in an open transaction for ${HOLD_SECONDS}s, then roll back"
psql_exec -c "BEGIN; INSERT INTO idempotency_key (user_id, key, request_hash, response_status, created_at, expires_at)
  VALUES ('shutdown-check', '$KEY', 'held', 0, now(), now() + interval '1 hour');
  SELECT pg_sleep($HOLD_SECONDS); ROLLBACK;" >/dev/null &
HOLDER=$!
# Wait until the holder is really inside pg_sleep
for _ in $(seq 1 20); do
  [[ "$(psql_exec -c "SELECT count(*) FROM pg_stat_activity WHERE state='active' AND query LIKE '%pg_sleep%' AND pid <> pg_backend_pid()")" -ge 1 ]] && break
  sleep 0.25
done

echo "== send the slow request (it blocks on the held key)"
curl -s -o "$WORK/slow.body" -w '%{http_code} in %{time_total}s\n' "localhost:$PORT/api/v1/tasks" \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' \
  -d '{"title":"in-flight during shutdown"}' >"$WORK/slow.result" &
CURL=$!
sleep 1

echo "== SIGTERM to the app"
kill -TERM "$APP_PID"
sleep 1
if curl -s --max-time 2 -o /dev/null "localhost:$PORT/api/v1/categories" -H "Authorization: Bearer $TOKEN"; then
  NEW_REFUSED=no
else
  NEW_REFUSED=yes
fi
echo "new request refused during shutdown: $NEW_REFUSED"

wait "$CURL" || true
wait "$HOLDER" || true
SLOW=$(cat "$WORK/slow.result")
echo "in-flight request: $SLOW"

for _ in $(seq 1 30); do kill -0 "$APP_PID" 2>/dev/null || break; sleep 1; done
if kill -0 "$APP_PID" 2>/dev/null; then EXITED=no; else EXITED=yes; fi
echo "process exited after in-flight request finished: $EXITED"
grep -E "Commencing graceful shutdown|Graceful shutdown complete" "$WORK/app.log" || true

if [[ "$SLOW" == 201* && "$NEW_REFUSED" == yes && "$EXITED" == yes ]] \
   && grep -q "Graceful shutdown complete" "$WORK/app.log"; then
  echo "PASS"
else
  echo "FAIL"
  exit 1
fi
