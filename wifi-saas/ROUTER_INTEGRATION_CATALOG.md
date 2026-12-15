# Rumin Wi-Fi SaaS — Bangladesh-first Router Compatibility

## Product priority
The first supported customer-router families are the brands commonly found in Bangladesh's small-town and rural markets:
1. **Netis**
2. **Tenda**
3. **TP-Link**

These are the Wi-Fi access-point/router brands the Business Owner should see first in onboarding. MikroTik, Omada and direct controller integrations are advanced/later targets, not the default deployment path.

## Important compatibility fact
A brand name is not a router API. Stock firmware and captive-portal features vary by exact model and firmware. Do not claim that all Netis, Tenda or TP-Link models can be remotely controlled directly. The initial reliable design is a **Rumin Universal Gateway** placed between the upstream Internet modem and the customer Wi-Fi router:
- The Universal Gateway performs DHCP/routing/firewall enforcement and runs openNDS captive portal.
- Netis/Tenda/TP-Link is configured as an Access Point (AP mode / DHCP disabled / LAN-to-LAN as supported by that model), not as the enforcement gateway.
- Unauthenticated clients are blocked at the gateway except DNS, portal and explicitly allow-listed payment hosts.
- After Business Owner payment approval, the gateway authorizes the client MAC; expiry/revocation deauthenticates it.
- Pairing secret belongs to the Universal Gateway, never the customer-facing AP router.

A gateway can be a supported Linux/OpenNDS appliance with two Ethernet interfaces or a compatible OpenWrt gateway device. The AP brand remains Netis/Tenda/TP-Link.

## Current adapter mapping
| Customer router brand | Default adapter | Intended role | Status |
|---|---|---|---|
| Netis | `universal_gateway` | Wi-Fi AP behind Rumin Gateway | Code path + setup guide; exact model not hardware-tested |
| Tenda | `universal_gateway` | Wi-Fi AP behind Rumin Gateway | Code path + setup guide; exact model not hardware-tested |
| TP-Link (non-Omada) | `universal_gateway` | Wi-Fi AP behind Rumin Gateway | Code path + setup guide; exact model not hardware-tested |
| TP-Link Omada | `tp_link_omada` | Controller-managed direct integration | Later target; not implemented |
| MikroTik RouterOS 7 | `mikrotik_routeros7` | Advanced direct access-control adapter | Partial; not first priority |
| OpenWrt + openNDS | `openwrt_opennds` | Gateway enforcement appliance | Agent source exists; hardware acceptance pending |

## Onboarding rules
- Put Netis, Tenda and TP-Link first in the Brand selector.
- Selecting any of these brands automatically selects `universal_gateway`.
- Explain clearly that the pairing secret must be installed on the separate gateway, not typed into the stock AP router.
- Ask for exact model, firmware, SSID and AP-mode capability. Label photos/OCR only prefill data; they do not prove compatibility.
- Never mark Connected/Supported based on form submission or successful pairing alone. Require gateway heartbeat plus captive-portal, authorize, expiry and revoke acceptance.

## Deployment topology
```
Internet modem / ISP
        |
Rumin Universal Gateway
(two Ethernet interfaces; firewall + DHCP + openNDS + Rumin agent)
        |
Netis / Tenda / TP-Link Wi-Fi router in AP mode
        |
Customer phones / laptops
```

Do not connect the consumer AP's WAN port unless that exact model's AP mode requires it. Follow the model's AP-mode instructions. Avoid double NAT and disable the AP's DHCP server when the gateway provides DHCP.

## Security and tenant boundaries
- One gateway pairing identity belongs to exactly one Business Owner site.
- SSID text is descriptive only; never use it to authenticate or identify a tenant.
- Gateway connects outbound over HTTPS; do not expose router admin ports to the public Internet.
- Keep router credentials out of browser forms, Android assets and Git.
- Customer requests remain pending until the Business Owner verifies payment.
- A session becomes active only after the gateway ACKs the authorize command.
- Expiry queues a revoke command; failed revoke remains visible and must not be reported as disconnected until ACKed.

## Verification checklist
1. Confirm exact Netis/Tenda/TP-Link model can operate as an AP/bridge.
2. Confirm gateway is physically upstream of the AP and receives all customer traffic.
3. Pair the gateway and verify heartbeat.
4. Connect a fresh client; confirm only portal and allow-listed endpoints work.
5. Submit a payment reference; confirm no internet before owner approval.
6. Approve payment; confirm gateway ACK and internet access.
7. Confirm expiry/revoke removes internet access.
8. Test reconnect, router restart, gateway restart, IPv4 and IPv6.
9. Repeat with the exact model/firmware before advertising it as certified.

**No Netis, Tenda or TP-Link hardware has been physically tested by this code change.** This branch provides the Bangladesh-first onboarding and gateway architecture; real-device acceptance is intentionally left for the owner.

## Dynamic model catalog and owner-submitted photos
- Business Owners can submit a previously unlisted router model with brand, exact model, firmware, notes and a front/label photo.
- Photos are stored in the `router-model-photos` Storage bucket (JPG/PNG/WEBP, maximum 5 MB) under the submitting Business folder.
- New submissions remain `pending`; Super Admin reviews the photo/model and approves or rejects them in the Router Model Catalog panel.
- An approved catalog entry is a known model record, **not** proof that its stock firmware can enforce captive portal or access expiry. Compatibility still requires model/firmware acceptance tests.
- Netis, Tenda and TP-Link remain the first three brands in the Owner onboarding selector. New local models can be added without shipping a website code change once the catalog migration is deployed.

## Initial pilot capacity
- Pilot mode starts with a platform-wide maximum of **3 gateways** (pending pairing, connected or offline count against the cap).
- A disabled gateway releases a pilot slot.
- Super Admin can later adjust `wifi_platform_settings.pilot_gateway_limit` or turn off `pilot_mode` after the first 2–3 live tests.

## One-device and tethering limitation
- Captive-portal context is signed with the gateway-observed client MAC, expires after 10 minutes, and has a server-side one-time nonce. The first valid customer access request consumes that nonce; a replayed/copied portal URL is rejected.
- The gateway authorize command is created for the MAC captured by the gateway when it issued the context. Scanning or copying the QR on another phone does not change the authorized MAC, so the other phone is not granted a session by that QR.
- A database uniqueness guard prevents more than one pending/active session for the same client MAC on one gateway.
- This protection assumes the gateway agent correctly reports the connected client's MAC and that customer traffic is forced through the Rumin gateway. It is not a substitute for hardware acceptance testing.
- **This does not reliably stop a customer phone from using its own Wi-Fi hotspot/tethering after that phone has been authorized.** Downstream tethered devices can be NATed behind the authorized phone, so the gateway may still see only the authorized phone's MAC. A stock Netis/Tenda/TP-Link AP cannot universally identify or block every phone's tethering mode.
- Do not advertise tethering prevention as guaranteed. Stronger enforcement needs a gateway-level policy plus tests on the exact phone OS and AP/gateway topology; MAC binding alone is not sufficient.
