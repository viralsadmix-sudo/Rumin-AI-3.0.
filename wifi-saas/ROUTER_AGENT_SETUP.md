# Rumin Wi-Fi SaaS — Bangladesh-first Universal Gateway Setup

## Supported first deployment
The first customer Wi-Fi brands to prioritize are **Netis, Tenda and TP-Link**. Stock firmware is not a uniform captive-portal/control API. Rumin therefore uses these routers as Access Points behind a separate enforcement gateway.

```
ISP modem → Rumin Universal Gateway → Netis / Tenda / TP-Link (AP mode) → customers
```

The gateway is the device that runs captive portal and enforces internet access. It may be a compatible OpenWrt/openNDS gateway or a supported Linux appliance with two Ethernet interfaces and openNDS. The customer Wi-Fi router remains the AP. A dual-band AP can still be used; 2.4/5 GHz is not itself a blocker, provided both radios bridge client traffic through the same enforcement gateway.

## Configure the customer Wi-Fi router
For the exact model, use the vendor's AP/bridge mode if available:
1. Connect to the router's local admin page.
2. Set AP mode / Access Point mode where provided.
3. If there is no AP-mode wizard, use the model's documented LAN-to-LAN AP setup only after confirming its manual; disable its DHCP server when the Rumin Gateway supplies DHCP.
4. Configure the desired SSID and Wi-Fi password.
5. Connect the gateway's LAN side to the AP as required by the AP mode.
6. Do not expose the AP administration page to the public Internet.

**Do not assume menu names or WAN/LAN wiring are identical across Netis, Tenda and TP-Link models.** Record exact model and firmware and follow that model's manual.

## Pair the Rumin Gateway, not the AP
1. In Business Owner → Router Management, select Netis, Tenda or TP-Link and enter exact model, firmware and SSID.
2. Keep Connection Adapter set to **Rumin Universal Gateway**.
3. Register the site/router. The one-time pairing secret belongs in the gateway's root-only configuration file, not the Wi-Fi AP.
4. Configure the gateway agent with the Supabase Edge Function URL and pairing secret.
5. The gateway calls `action=pair`, then sends heartbeat and polls commands over outbound HTTPS.
6. Do not publish the customer portal until the gateway reports connected and captive-portal tests pass.

## Gateway agent (OpenWrt + openNDS)
For an OpenWrt enforcement gateway, use the OpenWrt agent and FAS bridge under `router-agents/openwrt/`. The AP can be Netis, Tenda or TP-Link; it does not need to run OpenWrt.

## Gateway agent (Linux appliance + automatic portal redirect)
A Linux appliance must have two Ethernet interfaces, route all AP client traffic, run DHCP/DNS as configured for the site, and run openNDS. Install `curl`, `jq`, `php-cli`, PHP cURL and openNDS; configure openNDS to manage the client-facing LAN interface.

Install:
- `router-agents/universal-gateway/rumin-universal-gateway-agent.sh` as `/usr/local/sbin/rumin-universal-gateway-agent`
- `router-agents/universal-gateway/rumin-universal-gateway-agent.service` as `/etc/systemd/system/rumin-universal-gateway-agent.service`
- `router-agents/universal-gateway/rumin-opennds-fas.php` into the PHP web root as `/rumin-fas.php`
- Create `/etc/rumin/router.env` owned by root with mode 600:
  ```
  RUMIN_GATEWAY_URL=https://jzhrngxneitdbzqtxbdn.supabase.co/functions/v1/wifi-router-gateway
  RUMIN_ROUTER_TOKEN=PASTE_OWNER_PAIRING_SECRET
  RUMIN_CUSTOMER_PORTAL_URL=https://viralsadmix-sudo.github.io/Rumin-AI-3.0./customer-portal/
  RUMIN_PAIR_ON_START=1
  RUMIN_POLL_SECONDS=15
  ```
- Configure the FAS web endpoint with a valid HTTPS certificate and configure openNDS to use the FAS URL with `fas_secure_enabled=4` and a unique pre-shared `faskey`. Never use FAS security level 0. The FAS service must be reachable by unauthenticated clients through the gateway's walled garden.
- Configure openNDS to redirect new unauthenticated clients to `/rumin-fas.php`. The FAS bridge obtains a short-lived, single-use, MAC-bound context from the Rumin gateway API and redirects the device to the hosted Customer Portal.
- Run `systemctl daemon-reload && systemctl enable --now rumin-universal-gateway-agent`.
- After successful first pairing, set `RUMIN_PAIR_ON_START=0` and restart the service.

The Linux agent uses `ndsctl auth MAC` and `ndsctl deauth MAC`; the FAS bridge only redirects to the customer portal. It does not modify AP firmware or administer the AP itself. Configure DHCP, DNS, openNDS, HTTPS, firewall and walled-garden rules for the actual site before testing.

## Customer auto-open behaviour
When a phone joins the SSID, openNDS intercepts the phone's captive-portal detection request and redirects it through FAS to the Customer Portal. Android/iOS normally show their captive-network sign-in window when their OS detects the redirect. Some phones, private-DNS/VPN settings, or captive-detection settings may suppress the pop-up; the same portal must remain reachable by opening a browser while connected to the Wi-Fi. Do not promise a pop-up on every device until tested on that device/firmware.

For Android 11+ networks, DHCP option 114 (Captive Portal API URL) can improve portal discovery, but it requires a correctly implemented HTTPS captive-portal API and per-client portal URL. It is not enabled by this agent yet; do not advertise RFC 8910/8908 support until that API is deployed and tested.

## Existing API and lifecycle
- `wifi-router-gateway`: authenticated gateway pairing, heartbeat, command polling, signed portal context and command ACK.
- `wifi-customer-portal`: public signed-context package/payment request API.
- Owner verifies payment; SQL queues authorize; the gateway applies it and ACKs; only successful ACK starts the session timer.
- Expiry queues revoke; successful revoke ACK closes the session.
- Keep `ROUTER_CONTEXT_SECRET` in Supabase Edge Function secrets only.

## Walled garden and security
Allow DNS and only the exact hosted portal, Supabase Edge Function and explicitly required payment endpoints. Do not allow broad wildcard Internet access to unauthenticated clients. Test IPv4 and IPv6; an IPv6 bypass can defeat IPv4-only blocking.

## Hardware acceptance required
Pairing/heartbeat is not proof of captive portal or Internet enforcement. For each exact Netis/Tenda/TP-Link model and firmware, verify:
- AP mode and correct physical topology;
- customer portal appears on a fresh device;
- Internet is blocked before approval;
- owner approval enables the correct client only;
- expiry/revocation blocks it again;
- reboot/reconnect and IPv4/IPv6 behavior remain correct.

No physical router test is claimed by this guide.
## Legacy Router Mode (privacy-first)
For older stock routers without a supported captive-portal/API, use the shared site-gateway design in [`LEGACY_ROUTER_MODE.md`](./LEGACY_ROUTER_MODE.md). One site gateway can serve multiple APs; do not deploy one PC per router. The old router remains on vendor firmware in AP/bridge mode. The gateway must become the default gateway and DHCP/firewall/openNDS enforcement point. If the old router currently terminates PPPoE, PPPoE must move to the site gateway or an upstream routed modem/ONT before client isolation can work. A cloud pairing record, SSID, MAC address, WAN-connected status, or IP-filtering menu alone cannot enforce a captive portal.

For privacy, basic access must not require customer name, phone, email, contacts or location. Use only a short-lived local client identifier for authorization and a rotating pseudonymous ID for SaaS session records. Never collect wallet PINs, OTPs or passwords.
## Legacy PPPoE mode (no customer portal)
For an older router already terminating PPPoE, do not force AP mode or move PPPoE in the first phase. Use the Rumin Android app's verified local model/firmware adapter for device allow/deny management while the Owner is on the same Wi-Fi/LAN. Remote management is unavailable without a vendor cloud API or separate always-on site gateway. WF2409E V3.3.42541 adapter is not implemented or hardware-verified yet. Do not send router admin credentials to the cloud or expose the admin page publicly. See `LEGACY_ROUTER_ACCESS_CONTROL.md`.
