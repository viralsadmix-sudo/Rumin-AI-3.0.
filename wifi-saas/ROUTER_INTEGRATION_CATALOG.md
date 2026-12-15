# Rumin Wi-Fi SaaS — Initial Router Integration Targets

## Role ownership
- Super Admin manages Business Owner accounts, approval, licenses, suspension and platform-wide governance.
- Each Business Owner manages only their own router/site connections, SSID association, Customer Portal, packages, payment instructions and customer access requests.
- A Business Owner must never read or control another tenant's routers, customers, payment requests or portal settings.
- A Customer can request access; only that tenant's Business Owner can approve or reject it. Router access is granted only by a trusted backend adapter after approval.

## Initial engineering targets (not yet production-supported)
These are the first integration families to implement and test. A brand name alone does not mean every model or firmware is compatible.

| Priority | Family | Intended integration | Current status |
|---|---|---|---|
| 1 | OpenWrt-compatible router with openNDS | Outbound gateway agent + secure FAS + signed Customer Portal context | Source implemented — not hardware-verified |
| 2 | MikroTik RouterOS 7 | Hotspot MAC access command poller; direct captive-login signed-context bridge still pending | Partial adapter — not end-to-end |
| 3 | TP-Link Omada ecosystem | Omada Controller integration, only for supported controller/device versions | Later target — not verified |
| 4 | Other TP-Link, Tenda, Netis, D-Link, Huawei, ZTE, Mercusys, Xiaomi, ASUS, Totolink, Cudy, Linksys and Generic | Model-specific API/controller or Universal Gateway fallback | Compatibility unknown until exact model/firmware is supplied and tested |

## Required onboarding fields
Business Owner can add a router under their own account using brand, exact model, firmware version, SSID, optional MAC/serial, location and preferred connection family. QR/barcode/OCR may prefill label details, but scanning does not pair or authorize the router.

## Secure connection contract
1. Pair each router/gateway to one tenant/site using a one-time, expiring pairing challenge.
2. Router/gateway initiates an outbound authenticated TLS connection; do not expose router administration ports publicly.
3. Store credentials only in a protected backend secret store. Never collect router passwords in the browser form or ship them in Android assets.
4. Bind the portal tenant to the authenticated router/site identity, not the SSID string.
5. Keep unauthenticated clients in a walled garden. Allow only portal and explicitly approved payment endpoints.
6. Owner approval triggers a server-side, device/session-specific grant with expiry. Expiry/rejection triggers revocation.
7. Audit pairing, test connection, approval, grant, expiry and revocation.

## Compatibility policy
- OpenWrt + openNDS is the first full captive-portal integration target. MikroTik RouterOS 7 currently has an access-command poller only; use OpenWrt as the captive portal gateway when MikroTik is the Wi-Fi access point.
- Never show a router as Connected or Supported until a real Test Connection and captive-portal/access-control acceptance test passes for the exact model and firmware.
- For consumer routers without a usable API/captive portal, use a compatible MikroTik/OpenWrt gateway as the enforcement device; the consumer router may operate as an access point only if its configuration permits it.
- Add new models incrementally when the owner supplies exact model/firmware and available API/controller documentation.

## Current UI boundary
The Owner Dashboard router form currently records a local preview inventory only. It does not pair hardware, store credentials, change router configuration, open a captive portal, or activate customer internet. Backend router registry, pairing service, adapters and hardware tests remain required.
