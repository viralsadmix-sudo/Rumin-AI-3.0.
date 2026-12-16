# Rumin AI Wi-Fi SaaS — App Integration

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
