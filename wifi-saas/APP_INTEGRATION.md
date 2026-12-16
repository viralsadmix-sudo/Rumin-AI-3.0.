# Rumin AI Wi-Fi SaaS — App Integration

## Two independent router operating modes (both are required)

Rumin must offer both modes side by side. They solve different hardware situations; neither replaces the other.

### Mode A — Legacy Router / Local App Control
- For existing or older routers whose stock firmware does not provide the required captive-portal/gateway integration.
- Keep the router's current PPPoE, WAN, LAN, DHCP, SSID, security and routing configuration intact.
- No customer captive portal, package purchase or payment workflow in this mode.
- The Rumin Android app manages connected-device access locally on the same LAN, but only after an exact model + firmware adapter is verified.
- When the phone is away from that LAN, show local-only / unreachable; never imply cloud control.
- A router may be registered before its local control adapter is supported. Registration is not proof of control.

### Mode B — Smart Gateway / Captive Portal
- For newer/compatible router deployments where an enforcement gateway can sit in the traffic path, or where a supported router/controller integration exists.
- Customer selects a package, submits payment evidence, and waits for Business Owner approval.
- Internet stays blocked until the enforcement gateway acknowledges the MAC-bound authorize command; expiry/revoke must also be acknowledged.
- The Wi-Fi router may operate as an AP behind the enforcement gateway. The gateway—not a QR code or the AP's SSID alone—enforces the walled garden and internet access.
- Keep this mode independent from Legacy Local App Control; do not force old PPPoE owners into a gateway migration.

### Mode selection and compatibility
- Business Owner explicitly selects the operating mode during router registration.
- Netis, Tenda and TP-Link brand names alone do not certify a model. Validate exact hardware revision, firmware, topology and enforcement capability.
- Unsupported devices remain visible as registered / pending, never as connected or controllable.
- Keep tenant ownership and access controls common to both modes, while keeping their device-control execution paths separate.

### Offline acceptance test boundary
- Legacy local discovery and a verified local block/unblock adapter must work with WAN/Internet disconnected while the phone remains on the router's LAN.
- Smart Gateway local enforcement must continue to enforce already-installed policy when WAN is unavailable, but cloud login, payment verification, new approvals and cloud command polling require connectivity unless a separately designed local fallback exists.
- Gemini Live, cloud AI planning, remote administration and cloud sync are online features; do not promise they work offline.
- Record each offline test separately: local reachability, client enumeration, block command, router read-back, internet isolation, and recovery after WAN returns.


## Delivered in source
- Dedicated Wi-Fi SaaS navigation entry in the Android app shell.
- Bundled landing page, Business Owner, Customer and Super Admin pages.
- Website and Android WebView copies of the Wi-Fi SaaS pages are kept in sync and parity-checked.
- Super Admin password login, TOTP MFA enrollment/challenge and database-backed AAL2 authorization.
- Live Super Admin views for business applications, licenses, customer requests, payment records, audit events and router model review.
- Business approve/reject/suspend and license issue/renew/revoke actions backed by Supabase policies and RPCs.
- Owner package, pricing, portal settings, manual payment methods, router registration and customer request workflows.
- Customer portal signed context, one-time nonce/MAC binding and server-calculated request pricing.
- Gateway command queue and ACK-gated session activation.

## Shared backend deployment
The website and Android app use the same Supabase project and database policies. The connected project has the Wi-Fi SaaS migrations applied, and the Edge Functions are active:
- `wifi-router-gateway`: version 4.
- `wifi-customer-portal`: version 3.

The browser contains only the Supabase publishable key; no service-role key or admin password is embedded. RLS requires a Platform Owner profile and a verified AAL2 session for privileged admin access. Public registration cannot create or promote a Super Admin.

## Router and payment boundary
- Netis, Tenda and TP-Link are prioritized as Access Points behind a separate Rumin Universal Enforcement Gateway running openNDS.
- OpenWrt/openNDS FAS and polling agent sources are included. MikroTik RouterOS 7 has starter pairing/polling scripts; captive-login signed-context bridging is incomplete.
- Customer internet remains blocked until the Owner approves the payment and the gateway acknowledges the authorize command.
- Manual payment instructions are supported. Live payment-provider API integration is not included.
- No physical router model has been tested or certified yet.

## Verification still required
- Verify TOTP enrollment/login in browser and Android WebView.
- Verify AAL1, non-admin and unauthenticated requests are denied.
- Run cross-tenant negative tests with separate Owner accounts.
- Build/install Android app and verify Wi-Fi navigation and embedded pages on a real device.
- Test exact router model/firmware, captive portal redirect, walled garden, payment approval, authorization ACK, expiry and revoke on physical hardware.

The code-side database and Edge Function deployment is complete for this phase. Real-device and router testing remain with the user.
## Legacy PPPoE router access control
The legacy product path is now app-managed device access control without customer portal. The existing PPPoE router remains unchanged. Android local adapter work is model/firmware-specific and only operates on the same LAN unless a supported cloud API or site gateway exists. WF2409E V3.3.42541 has not yet been proven to expose a safe API; do not claim its controls work until the adapter is implemented and physically tested. See `LEGACY_ROUTER_ACCESS_CONTROL.md`.


## Legacy PPPoE router — current code boundary (2026-12-16)

- `legacy_local_app` registration records the router under the authenticated active Business Owner without requiring a Gateway pairing secret. A random server-side credential hash is retained only because the existing inventory schema requires a non-null credential hash; no pairing token is displayed or used for this mode.
- The Business Owner portal explicitly labels this as registration only. It does not count the legacy router as Gateway-connected, does not expose Gateway pairing/disable controls for it, and does not claim local device control is ready.
- The Android embedded Business Owner portal is kept byte-for-byte in sync with the website portal.
- The Android bridge now exposes a **read-only** current Wi-Fi route check (Wi-Fi transport, default gateway IP and local interface addresses). The Owner portal can display this information from inside the Android app; it does not authenticate to, identify, or modify the router.
- Secure local router credential entry, verified router identity, connected-client inventory, the Netis WF2409E V3.3.42541 MAC-filter adapter, Block/Unblock writes, and router read-back verification are still **not implemented**.
- The WF2409E's MAC Filtering menu is not evidence of a documented API. Until exact firmware requests and authentication/CSRF behaviour are inspected, this model remains **registered only / not controllable yet**.
- No APK build, physical router test, or new live deployment is claimed by these source changes.
