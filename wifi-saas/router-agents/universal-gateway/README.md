# Rumin Universal Gateway for Netis, Tenda and TP-Link

This agent runs on the separate enforcement gateway, not on the Netis/Tenda/TP-Link Wi-Fi AP. The gateway must route all client traffic and run openNDS. It uses the existing authenticated router API and applies per-client authorization with `ndsctl auth` / `ndsctl deauth`.

## Requirements
- Linux gateway with two network interfaces and correct WAN/LAN routing.
- openNDS installed and configured on the client-facing LAN.
- curl, jq and ndsctl available to root.
- The AP connected behind the gateway in AP/bridge mode.
- Do not deploy until DHCP, DNS, firewall, walled-garden and IPv6 rules are configured and reviewed.

## Install
```sh
install -m 0750 rumin-universal-gateway-agent.sh /usr/local/sbin/rumin-universal-gateway-agent
install -m 0644 rumin-universal-gateway-agent.service /etc/systemd/system/rumin-universal-gateway-agent.service
install -d -m 0700 /etc/rumin
install -m 0600 router.env /etc/rumin/router.env
systemctl daemon-reload
systemctl enable --now rumin-universal-gateway-agent
```

Create `/etc/rumin/router.env` as root (mode 0600):
```
RUMIN_GATEWAY_URL=https://YOUR_PROJECT.supabase.co/functions/v1/wifi-router-gateway
RUMIN_ROUTER_TOKEN=ONE_TIME_OWNER_PAIRING_SECRET
RUMIN_PAIR_ON_START=1
RUMIN_POLL_SECONDS=15
```
After pairing succeeds, set `RUMIN_PAIR_ON_START=0`. The token is a router/gateway secret; never place it in the AP browser UI, customer portal, APK or source control.

## Scope
This agent implements pairing, heartbeat, command polling, openNDS client grant/revoke, and ACK. It does not configure Linux routing, DHCP, DNS, openNDS FAS, payment allow-lists, or AP model settings. Those must be configured for the actual gateway and site. A successful heartbeat is not a captive-portal acceptance test.
