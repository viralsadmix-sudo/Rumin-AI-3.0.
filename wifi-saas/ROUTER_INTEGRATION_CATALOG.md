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
