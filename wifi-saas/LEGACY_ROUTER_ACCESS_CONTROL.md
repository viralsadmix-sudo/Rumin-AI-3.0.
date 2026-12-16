# Legacy Router Access Control — App-managed, no customer portal

## Product decision
Legacy consumer routers that already terminate PPPoE stay in router mode for the first legacy phase. Do not force AP mode, do not move PPPoE, and do not require a captive portal. Rumin provides owner-facing device access management instead. Newer supported hotspot routers keep the separate Captive Portal flow.

## Legacy mode user experience
The Owner selects **Legacy Router — Device Control** and adds the exact brand, model and firmware. The app then uses a model-specific local adapter when the Owner's phone is connected to that router's Wi-Fi/LAN:
- discover/read router LAN address and firmware where possible;
- authenticate to the router's local admin interface;
- read connected wireless clients when the firmware exposes them;
- show an allowlist/blocked list;
- add/remove a client MAC from the router's supported MAC filter;
- enable/disable the filter only after showing the current rule and getting Owner confirmation;
- display last local sync time and clearly show **Local only / Not reachable remotely** when the phone is away from that LAN.

No customer captive portal, payment workflow, customer name, phone number, email, location or contacts are required in this mode. The owner can label devices locally (e.g. "shop tablet"); labels are optional and stay tenant-private.

## WF2409E V3.3.42541 initial adapter
Reported capabilities: PPPoE WAN connected; LAN 192.168.1.1; DHCP enabled; SSID Atowar Tea Store; Access Control has IP Filtering and the main menu also lists MAC Filtering. This is enough to design an owner-managed allow/deny workflow, but it is **not proof** that the firmware exposes a stable local API or connected-client inventory endpoint.

Implementation must inspect the exact firmware's browser network requests and document the authentication/session/CSRF mechanism before sending any changes. Never guess undocumented endpoints, replay admin credentials to a cloud server, or scrape through a public WAN port. Store any owner-approved router credential only in Android Keystore-backed encrypted storage; do not upload it to Supabase. The app must ask for credentials locally and must not print them to logs or analytics.

## Important security behaviour
- Prefer an allowlist for a shop that wants only approved devices, but warn that this can disconnect the Owner's phone/PC if they are not first added.
- Before enabling allowlist mode, show the current connected clients and require explicit confirmation; preserve a recovery path to the router's physical reset/admin interface.
- MAC filtering is access control, not strong identity: clients may use randomized or spoofed MAC addresses. It does not block wired LAN devices unless the router firmware applies the rule to them too.
- Never claim that a device was blocked/unblocked until the router confirms the applied rule and a fresh read-back verifies it.
- If the app is not on the same LAN, direct local control is unavailable. Remote control requires a supported router cloud API or a separate always-on site gateway/agent. Do not expose the router admin page to the public Internet as a shortcut.
- If exact firmware cannot be safely controlled, offer read-only detection and mark it **Not controllable yet**; do not show fake controls.

## New-router mode remains separate
Newer models with a verified captive portal or supported controller API use Smart Captive Portal: customer joins Wi-Fi, submits package/payment reference, owner approves, router/gateway ACKs the client authorization, and expiry revokes access. Do not route legacy mode through customer portal code.

## Acceptance tests for WF2409E
1. Owner's phone joins Atowar Tea Store and reaches local router admin.
2. App reads exact model/firmware and discovers connected wireless clients without uploading credentials.
3. App can add one test device to allowlist only after preserving the Owner's own device.
4. Router confirms rule change and app reads it back.
5. A blocked test device loses Wi-Fi/internet; an allowed test device remains online.
6. Owner can restore previous state from the app or router admin UI.
7. When phone leaves the LAN, app reports local control unavailable and does not claim remote management.
8. No portal, payment collection or customer personal data is involved.

**Current status:** architecture decision documented. A working WF2409E adapter, Android UI implementation and physical validation are not yet complete.