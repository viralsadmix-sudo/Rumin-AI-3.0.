#!/bin/sh
# Rumin agent for a Linux/OpenNDS enforcement gateway used with Netis/Tenda/TP-Link APs.
# This runs on the gateway appliance, NOT on the consumer Wi-Fi AP.
set -eu
. /etc/rumin/router.env
: "${RUMIN_GATEWAY_URL:?Set RUMIN_GATEWAY_URL}"
: "${RUMIN_ROUTER_TOKEN:?Set RUMIN_ROUTER_TOKEN}"
api_post() {
  action="$1"; payload="$2"
  curl -fsS --connect-timeout 8 --max-time 20 \
    -H "Authorization: Bearer $RUMIN_ROUTER_TOKEN" \
    -H "Content-Type: application/json" \
    -X POST --data "$payload" "$RUMIN_GATEWAY_URL"
}
if [ "${RUMIN_PAIR_ON_START:-0}" = "1" ]; then
  api_post pair '{"action":"pair","agent":"rumin-universal-linux-opennds"}' >/dev/null
fi
while true; do
  api_post heartbeat '{"action":"heartbeat"}' >/dev/null 2>&1 || true
  response="$(api_post poll '{"action":"poll","limit":15}' 2>/dev/null || printf '{}')"
  printf '%s' "$response" | jq -c '.commands[]?' 2>/dev/null | while IFS= read -r command; do
    command_id="$(printf '%s' "$command" | jq -r '.id')"
    command_type="$(printf '%s' "$command" | jq -r '.command_type')"
    mac="$(printf '%s' "$command" | jq -r '.payload.client_mac // empty')"
    success=false
    error_text=""
    case "$command_type" in
      authorize)
        if printf '%s' "$mac" | grep -Eq '^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$'; then
          if ndsctl auth "$mac" >/dev/null 2>&1; then success=true; else error_text="openNDS authorization failed"; fi
        else error_text="invalid client MAC"; fi
        ;;
      revoke)
        if printf '%s' "$mac" | grep -Eq '^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$'; then
          if ndsctl deauth "$mac" >/dev/null 2>&1; then success=true; else error_text="openNDS revocation failed"; fi
        else error_text="invalid client MAC"; fi
        ;;
      test) if ndsctl status >/dev/null 2>&1; then success=true; else error_text="openNDS status unavailable"; fi ;;
      sync) success=true ;;
      *) error_text="unsupported command type" ;;
    esac
    ack="$(jq -nc --arg command_id "$command_id" --argjson success "$success" --arg error "$error_text" '{action:"ack",command_id:$command_id,success:$success,result:{error:$error}}')"
    api_post ack "$ack" >/dev/null 2>&1 || true
  done
  sleep "${RUMIN_POLL_SECONDS:-15}"
done
