# Rumin Wi-Fi SaaS — Legacy Router Mode

## Goal
Support older consumer Wi-Fi routers without requiring a firmware replacement, router-admin scraping, or collection of customer identity data. Legacy mode treats the old router as a Wi-Fi Access Point and moves captive-portal enforcement to one small site gateway.

## Router onboarding modes
The router onboarding flow must select a mode from verified capabilities, not from brand/model name alone:

1. **Direct hotspot integration** — use only when the exact model + firmware exposes a supported captive-portal or authenticated client authorization API. Store the adapter ID and capability-test result.
2. **Legacy AP + Rumin Gateway** — for stock firmware without a supported captive portal/API. The router only provides Wi-Fi; the gateway is the default IP gateway, DHCP/DNS authority, firewall and openNDS enforcement point.
3. **Unsupported / detection only** — if traffic cannot be routed through an enforcement gateway and there is no supported router API, show the limitation. Never label it connected or portal-ready.

A router being online, paired by MAC, or visible on the LAN is not proof that Rumin can intercept traffic or grant/revoke Internet access.

## Legacy topology
```
ISP / ONT
   |
Rumin Site Gateway (WAN: PPPoE or DHCP; LAN: DHCP + DNS + firewall + openNDS)
   |
Old router in AP/bridge mode (DHCP off; Wi-Fi radios bridge to gateway LAN)
   |
Customer phones/laptops
```

The gateway can be a compact supported OpenWrt appliance or a supported Linux appliance. It is shared by all APs at one site; it is not one PC per router. A dual-band AP is supported when both bands bridge to the same client LAN. Existing PPPoE credentials stay on the WAN device that actually dials PPPoE; do not request credentials in Rumin chat or store them in portal analytics.

**Important limitation:** if the old router is currently the PPPoE router and has no supported captive-portal/API capability, software in the cloud cannot independently block individual clients behind it. For Legacy AP + Gateway mode, PPPoE must be terminated on the site gateway (or an upstream modem/ONT must provide routed Internet), and the old router must bridge client traffic behind that gateway. No remote-only setting can bypass this network requirement.

## Privacy by default
- No customer name, phone number, email, contacts, location, or device advertising ID is required for basic Wi-Fi access.
- Use the client MAC only transiently for the local network authorization operation. For SaaS diagnostics/audit, use a rotating keyed pseudonymous identifier; do not expose raw MAC in the business dashboard by default.
- Keep only the minimum session record: site/router ID, pseudonymous client/session ID, package, start/end, authorization state, and payment transaction reference entered by the customer.
- Do not collect payment PIN, OTP, wallet password, card number, or bank login. Payment is verified by the business owner using the transaction reference and supported payment provider evidence.
- Define a short retention period and delete/aggregate expired client-level records. Publish a clear privacy notice and provide business-owner deletion/export controls where legally required.
- Gateway pairing secrets are device credentials, stored root-only on the gateway and hashed/rotated server-side; never put them in the customer portal or frontend.

## Automated capability detection
During onboarding, the gateway reports only technical facts: gateway agent version, openNDS availability/version, WAN mode (PPPoE/DHCP/static; never the password), LAN interface status, DHCP authority, IPv4/IPv6 enforcement readiness, AP reachability, and supported adapter capabilities. The backend returns one of:
- `direct_ready`
- `legacy_gateway_ready`
- `needs_gateway`
- `unsupported`

Do not infer `legacy_gateway_ready` from router MAC, SSID, ping, or WAN-connected status alone.

## Customer flow
1. Device joins the business SSID.
2. openNDS detects captive state and redirects to the tenant-resolved Rumin Customer Portal (OS captive sign-in window where supported; browser fallback always shown).
3. Customer selects a package and submits only the payment transaction reference / required provider proof.
4. Business owner verifies payment.
5. Backend queues a single-client authorize command; gateway applies it and ACKs.
6. Session timer starts only after successful ACK. Expiry/revoke blocks that client again.

## Fail-closed rules
- No gateway heartbeat or no enforcement test: portal status is **not ready**.
- No successful authorize ACK: do not tell the customer Internet is enabled.
- Expiry/revoke failure: raise an owner alert and retry; do not silently mark the session closed.
- IPv6 must be blocked/controlled consistently or explicitly disabled on the captive LAN to prevent bypass.
- Walled garden allows only portal, required API and explicitly approved payment endpoints before authorization.

## Acceptance tests
- Legacy stock AP remains on its vendor firmware and provides 2.4 GHz and/or 5 GHz SSID.
- Gateway becomes the only default gateway/DHCP authority for customer devices.
- Fresh Android/iOS/Windows client is redirected; browser fallback works if OS popup is suppressed.
- Unauthenticated device cannot reach arbitrary Internet destinations.
- Portal and payment submission work in walled garden.
- Owner approval enables only the matching client; expiry/revoke blocks it.
- Reboot, reconnect, duplicate MAC randomization, IPv4 and IPv6 cases are tested.
- No unnecessary customer identity fields are requested or persisted.

## Current Netis WF2409E assessment
The reported firmware V3.3.42541 exposes PPPoE WAN, LAN DHCP, AP wireless mode, and IP/MAC/domain filtering. Those filtering controls are not a captive portal and do not provide proof of per-client Internet authorization after payment. Treat this exact stock firmware as **Legacy AP + Rumin Gateway candidate**, not direct-ready, pending the gateway hardware/network test. Preserve its current settings until the gateway topology is prepared.
## Product decision update — legacy mode without a portal
For older routers that already run PPPoE (including the reported Netis WF2409E), the first legacy product mode is **Rumin App Device Control**: leave PPPoE, DHCP, SSID and current routing unchanged; no customer portal and no mandatory separate gateway for local management. The Android app may control only through a verified model/firmware-specific local adapter while the Owner's phone is connected to the same LAN. See [`LEGACY_ROUTER_ACCESS_CONTROL.md`](./LEGACY_ROUTER_ACCESS_CONTROL.md).

Remote control while the Owner is away still requires a supported vendor cloud API or an always-on site gateway/agent. Never expose router admin to the public Internet. MAC allow/deny is a basic access-control layer, not strong identity; spoofing/randomized MACs and wired clients need explicit caveats. The separate AP + Gateway design remains an optional path for models that cannot be controlled locally or when captive portal is required.
