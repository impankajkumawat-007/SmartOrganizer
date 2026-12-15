#!/usr/bin/env bash
# Call Smart Organizer's HTTP bridge from a Mac.
# USB: adb forward tcp:8787 tcp:8787
# Then: SMART_ORGANIZER_TOKEN=... ./scripts/smart-organizer-bridge.sh status
set -euo pipefail

BASE_URL="${SMART_ORGANIZER_URL:-http://127.0.0.1:8787}"
TOKEN="${SMART_ORGANIZER_TOKEN:-}"
COMMAND="${1:-status}"

auth_header() {
  if [[ -z "$TOKEN" ]]; then
    echo "Set SMART_ORGANIZER_TOKEN to the bearer token from Smart Organizer." >&2
    exit 1
  fi
}

curl_auth() {
  auth_header
  curl -sS --max-time 1800 -H "Authorization: Bearer $TOKEN" "$@"
}

case "$COMMAND" in
  health)
    curl -sS --max-time 5 "$BASE_URL/v1/health"
    echo
    ;;
  status)
    curl_auth "$BASE_URL/v1/inbox/status"
    echo
    ;;
  scan)
    curl_auth "$BASE_URL/v1/inbox/scan"
    echo
    ;;
  organize)
    curl_auth -X POST -H "Content-Type: application/json" \
      -d "{\"maxFiles\":${2:-0}}" \
      "$BASE_URL/v1/inbox/organize"
    echo
    ;;
  watch-start)
    curl_auth -X POST "$BASE_URL/v1/watch/start"
    echo
    ;;
  watch-stop)
    curl_auth -X POST "$BASE_URL/v1/watch/stop"
    echo
    ;;
  *)
    echo "Usage: $0 {health|status|scan|organize [maxFiles]|watch-start|watch-stop}" >&2
    exit 1
    ;;
esac
