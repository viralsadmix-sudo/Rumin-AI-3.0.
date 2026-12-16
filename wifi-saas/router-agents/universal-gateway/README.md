# Rumin Universal Gateway for Netis, Tenda and TP-Link

This agent runs on the separate enforcement gateway, not on the Netis/Tenda/TP-Link Wi-Fi AP. The gateway must route all client traffic and run openNDS. It uses the existing authenticated router API and applies per-client authorization with `ndsctl auth` / `ndsctl deauth`.

## Requirements
- Linux gateway with two network interfaces and correct WAN/LAN routing.
- openNDS installed and configured on the client-facing LAN.
- curl, jq, PHP CLI with cURL extension, and ndsctl available.
- The AP connected behind the gateway in AP/bridge mode.
- A valid HTTPS certificate for the local FAS web endpoint; use openNDS FAS secure level 4 and a unique pre-shared FAS key.
- Do not deploy until DHCP, DNS, firewall, walled-garden and IPv6 rules are configured and reviewed.

## Install
```sh
install -m 0750 rumin-universal-gateway-agent.sh /usr/local/sbin/rumin-universal-gateway-agent
install -m 0644 rumin-universal-gateway-agent.service /etc/systemd/system/rumin-universal-gateway-agent.service
install -d -m 0700 /etc/rumin
install -m 0600 router.env /etc/rumin/router.env
install -m 0644 rumin-opennds-fas.php /var/www/html/rumin-fas.php
systemctl daemon-reload
systemctl enable --now rumin-universal-gateway-agent
```

Create `/etc/rumin/router.env` as root (mode 0600):
```
RUMIN_GATEWAY_URL=https://YOUR_PROJECT.supabase.co/functions/v1/wifi-router-gateway
RUMIN_ROUTER_TOKEN=ONE_TIME_OWNER_PAIRING_SECRET
RUMIN_CUSTOMER_PORTAL_URL=https://YOUR_HOST/customer-portal/
RUMIN_PAIR_ON_START=1
RUMIN_POLL_SECONDS=15
```
After pairing succeeds, set `RUMIN_PAIR_ON_START=0`. The token is a router/gateway secret; never place it in the AP browser UI, customer portal, APK or source control.

## Captive portal redirect
Configure openNDS to use `/rumin-fas.php` as its FAS endpoint with `fas_secure_enabled=4`, a unique pre-shared `faskey`, and a valid HTTPS FAS URL/certificate. The FAS bridge reads the client MAC/IP supplied by openNDS, asks the authenticated gateway API for a short-lived single-use context, then redirects the device to the tenant-resolved Customer Portal. Keep the FAS host and portal/API endpoints in the unauthenticated walled garden. Never use FAS security level 0.

Android/iOS may show the OS captive-network sign-in window after the redirect. If the OS suppresses the pop-up, users can still open a browser while connected to the Wi-Fi. DHCP option 114 / RFC 8910 API discovery is not implemented by this agent.

## Scope
This agent implements pairing, heartbeat, command polling, openNDS client grant/revoke, and ACK. The FAS bridge implements the redirect into the hosted portal. It does not configure Linux routing, DHCP, DNS, openNDS itself, payment allow-lists, or AP model settings. Those must be configured for the actual gateway and site. A successful heartbeat is not a captive-portal acceptance test.
