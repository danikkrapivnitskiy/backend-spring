#!/usr/bin/env bash
# Printed commands show a literal $TOKEN on purpose; TOKEN=$(scripts/mint-token.sh alice Alice) makes them paste-able.
# Walkthrough of the API against a running service (docker compose up -d --build --wait).
# Prints every curl command before running it and exits non-zero on the first unexpected status.
# Usage: scripts/demo.sh   (BASE_URL defaults to http://localhost:8080)
set -euo pipefail

BASE_URL=${BASE_URL:-http://localhost:8080}
API=$BASE_URL/api/v1/tasks
TOKEN=$("$(dirname "$0")/mint-token.sh" demo-user "Demo User")
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

PLACEHOLDER='$TOKEN'  # printed instead of the real token
HEADERS=$WORK/headers
BODY=$WORK/body

# call <expected-status> <curl args...>: show the command, run it, show status line, key headers and body.
call() {
  local expected=$1; shift
  local shown="curl -si" arg
  for arg in "$@"; do
    # Quote only what a shell would split or expand, so the printed line can be pasted as is
    [[ "$arg" =~ [^A-Za-z0-9_./:?=@%+-] ]] && arg="'$arg'"
    shown+=" $arg"
  done
  printf '\n$ %s\n' "${shown//"$TOKEN"/$PLACEHOLDER}"
  rm -f "$BODY"   # curl leaves the file untouched when the response has no body (304, 204)
  local status
  status=$(curl -sS -D "$HEADERS" -o "$BODY" -w '%{http_code}' "$@")
  tr -d '\r' <"$HEADERS" | grep -iE '^(HTTP/|location:|etag:|idempotent-replayed:)' || true
  [[ -s "$BODY" ]] && { cat "$BODY"; echo; }
  if [[ "$status" != "$expected" ]]; then
    echo "FAIL: expected HTTP $expected, got $status" >&2
    exit 1
  fi
}

header() { tr -d '\r' <"$HEADERS" | awk -F': ' -v h="$1" 'tolower($1) == tolower(h) { print $2; exit }'; }

AUTH=(-H "Authorization: Bearer $TOKEN")
JSON=(-H 'Content-Type: application/json')
KEY=$(uuidgen)
NEW_TASK='{"title":"Write README"}'

echo "== 1. No token: 401"
call 401 "$API"

echo "== 2. Create a task with a fresh Idempotency-Key: 201"
call 201 -X POST "$API" "${AUTH[@]}" "${JSON[@]}" -H "Idempotency-Key: $KEY" -d "$NEW_TASK"
LOCATION=$(header Location)
[[ -n "$LOCATION" ]] || { echo "FAIL: no Location header" >&2; exit 1; }

echo "== 3. Same key, same body: the stored response is replayed (Idempotent-Replayed: true)"
call 201 -X POST "$API" "${AUTH[@]}" "${JSON[@]}" -H "Idempotency-Key: $KEY" -d "$NEW_TASK"
[[ "$(header Idempotent-Replayed)" == true ]] || { echo "FAIL: response was not replayed" >&2; exit 1; }

echo "== 4. Same key, different body: 422"
call 422 -X POST "$API" "${AUTH[@]}" "${JSON[@]}" -H "Idempotency-Key: $KEY" -d '{"title":"Another title"}'

# Location is relative to the host (/api/v1/tasks/<id>)
TASK_URL=$BASE_URL$LOCATION

echo "== 5. Read the task: 200 with ETag"
call 200 "$TASK_URL" "${AUTH[@]}"
ETAG=$(header ETag)

echo "== 6. Conditional read with If-None-Match: 304"
call 304 "$TASK_URL" "${AUTH[@]}" -H "If-None-Match: $ETAG"

echo "== 7. List tasks: 200"
call 200 "$API?status=TODO" "${AUTH[@]}"

echo "== 8. Change status with If-Match: 200"
call 200 -X PATCH "$TASK_URL/status" "${AUTH[@]}" "${JSON[@]}" -H "If-Match: $ETAG" -d '{"status":"IN_PROGRESS"}'

echo "== 9. Delete: 204"
call 204 -X DELETE "$TASK_URL" "${AUTH[@]}"

printf '\nOK\n'
