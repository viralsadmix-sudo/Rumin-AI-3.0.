#!/bin/sh
# Rumin Wi-Fi gateway agent for OpenWrt + openNDS.
# Install curl and jq. Keep /etc/rumin/router.env root-readable only.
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
# First pairing is one-time and must be completed within 24 hours of Owner registration.
if [ "${RUMIN_PAIR_ON_START:-0}" = "1" ]; then
  api_post pair '{"action":"pair","agent":"openwrt-opennds"}' >/dev/null
fi

while true; do
  api_post heartbeat '{"action":"heartbeat"}' >/dev/null 2>&1 || true
  response="$(api_post poll '{"action":"poll","limit":15}' 2>/dev/null || printf '{}')"
  printf '%s' "$response" | jq -c '.commands[]?' 2>/dev/null | while IFS= read -r command; do
    command_id="$(printf '%s' "$command" | jq -r '.id')"
    command_type="$(printf '%s' "$command" | jq -r '.command_type')"
    mac="$(printf '%s' "$command" | jq -r '.payload.client_mac // empty')"
    session_id="$(printf '%s' "$command" | jq -r '.payload.session_id // empty')"
    success=false
    error_text=""
    case "$command_type" in
      authorize)
        if printf '%s' "$mac" | grep -Eq '^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$'; then
          if /usr/bin/ndsctl auth "$mac" >/dev/null 2>&1; then success=true; else error_text="ndsctl auth failed"; fi
        else error_text="invalid client MAC"; fi
        ;;
      revoke)
        if printf '%s' "$mac" | grep -Eq '^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$'; then
          if /usr/bin/ndsctl deauth "$mac" >/dev/null 2>&1; then success=true; else error_text="ndsctl deauth failed"; fi
        else error_text="invalid client MAC"; fi
        ;;
      test) if /usr/bin/ndsctl status >/dev/null 2>&1; then success=true; else error_text="openNDS status unavailable"; fi ;;\n      sync) success=true ;;
      *) error_text="unsupported command type" ;;
    esac
    ack="$(jq -nc --arg action ack --arg command_id "$command_id" --argjson success "$success" --arg error "$error_text" '{action:$action,command_id:$command_id,success:$success,result:{error:$error}}')"
    api_post ack "$ack" >/dev/null 2>&1 || true
  done
  sleep "${RUMIN_POLL_SECONDS:-15}"
done
