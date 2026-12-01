#!/usr/bin/env bash
# DEMO ONLY: mints an RS256 JWT signed with the published demo key dev/dev-private.pem.
# Usage: scripts/mint-token.sh <sub> [name] [ttl-seconds]   (ttl default 3600)
# Prints the token to stdout. Needs only bash and openssl; works with macOS (LibreSSL) and Linux.
set -euo pipefail

if [[ $# -lt 1 || -z "$1" ]]; then
  echo "usage: $0 <sub> [name] [ttl-seconds]" >&2
  exit 1
fi
SUB=$1
NAME=${2:-}
TTL=${3:-3600}
[[ "$TTL" =~ ^[0-9]+$ ]] || { echo "ttl-seconds must be a non-negative integer" >&2; exit 1; }

KEY="$(cd "$(dirname "$0")/.." && pwd)/dev/dev-private.pem"

# Portability gotcha: base64 wraps lines (GNU at 76 cols, macOS may too) and emits '+', '/', '='.
# JWT needs base64url without padding, so strip newlines and translate the alphabet.
b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# Minimal JSON string escaping for values from the command line
json_escape() { local s=${1//\\/\\\\}; s=${s//\"/\\\"}; printf '%s' "$s"; }

NOW=$(date +%s)
PAYLOAD="{\"sub\":\"$(json_escape "$SUB")\""
[[ -n "$NAME" ]] && PAYLOAD+=",\"name\":\"$(json_escape "$NAME")\""
PAYLOAD+=",\"iat\":$NOW,\"exp\":$((NOW + TTL))}"

HEADER=$(printf '%s' '{"alg":"RS256","typ":"JWT"}' | b64url)
BODY=$(printf '%s' "$PAYLOAD" | b64url)
SIGNATURE=$(printf '%s' "$HEADER.$BODY" | openssl dgst -sha256 -sign "$KEY" -binary | b64url)

printf '%s.%s.%s\n' "$HEADER" "$BODY" "$SIGNATURE"
