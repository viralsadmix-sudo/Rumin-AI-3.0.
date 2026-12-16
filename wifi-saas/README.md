# Rumin AI — Wi-Fi SaaS

Rumin Wi-Fi SaaS is a shared multi-tenant platform inside Rumin AI 3.0. It is not a separate APK per Business Owner.

## Authority model
- **Super Admin:** the platform owner alone approves/rejects Business Owner applications, issues/renews/revokes licenses, suspends businesses, reviews router models and manages platform security/audit.
- **Business Owner:** after approval and an active license, manages only their own router/site, SSID, Customer Portal, packages, payment instructions, customer requests and internet sessions.
- **Customer:** joins a Wi-Fi, receives the tenant portal, selects a package, submits payment details and waits for Owner approval.
- Business Owners cannot approve themselves, change their business status, issue licenses or read another tenant's records.

## Implemented and deployed
- Super Admin password login + TOTP MFA; privileged database actions require AAL2.
- License issuer phone is read from the authenticated Super Admin profile; no phone number is hard-coded in source.
- Business Owner sign-up/login, pending business application RPC and license-gated Owner workspace.
- Super Admin-only Business Owner invitation flow: verified AAL2 session, server-side Auth invite, profile role assignment and pending business creation; invite link returns to the Owner Portal.
- Owner package CRUD, per-day pricing, Customer Portal Builder and publish state.
- Tenant-scoped manual payment methods and Owner payment verification.
- Router inventory, one-time random bearer credential, SHA-256 credential storage and pairing rotation.
- Shared router model catalog: Owners submit model details/photos; Super Admin reviews and publishes approved entries.
- Three-gateway pilot cap (Super Admin controlled) and one pending/active session per client MAC per gateway.
- Signed 10-minute portal contexts with a server-side one-time nonce bound to the gateway-observed client MAC. Replayed/expired contexts are rejected.
- Customer Portal resolves its tenant from the signed gateway context, displays that tenant's packages/payment methods and submits server-priced requests.
- Owner Accept/Reject workflow atomically records the decision and queues a router command.
- Router command leasing/ACK, session activation only after successful router ACK, and expiry/revocation commands during gateway polling.
- OpenWrt/openNDS FAS bridge and polling agent, Linux Universal Gateway agent and systemd service.
- MikroTik RouterOS 7 starter pairing/polling scripts; the captive-login signed-context bridge is not yet complete.
- Web and Android WebView Wi-Fi SaaS pages are synchronized and parity-checked.

## Bangladesh router deployment model
Prioritize **Netis, Tenda and TP-Link** as customer Wi-Fi Access Points behind a separate Rumin Universal Enforcement Gateway. Stock firmware differs by exact model and generally does not provide one consistent safe captive-portal API.

`ISP modem → Rumin Universal Gateway (openNDS) → Netis/Tenda/TP-Link in AP mode → customers`

Do not claim direct router API support or mark a model certified based on brand alone. The gateway must enforce the walled garden, authorize/revoke individual client MACs and acknowledge commands. Exact model/firmware, IPv4/IPv6 behavior, captive portal redirect, payment approval, expiry and revoke still require physical acceptance tests.

## Backend deployment
- Supabase project ref: `jzhrngxneitdbzqtxbdn`.
- SQL source: `wifi-saas/backend/migrations/`.
- Edge Function source: `wifi-saas/backend/functions/`.
- All 17 Wi-Fi SaaS migrations through the router catalog, one-time QR binding, dynamic license issuer phone and RLS policy hardening are applied to the connected Supabase project.
- `wifi-router-gateway` is ACTIVE at version 4; `wifi-customer-portal` is ACTIVE at version 3. Both use `verify_jwt=false` intentionally because the gateway uses a router bearer credential and the customer portal uses signed one-time context; each handler validates its own credential.
- Edge Functions use the injected service-role key server-side only; it is never shipped to browser/APK code.
- Router credentials are stored as SHA-256 hashes and never returned to the Owner UI after initial display.
- Customer access is not activated by payment submission or browser code. The gateway must apply the command and ACK before the session becomes active.

## Security review status
- Public application cannot create or promote a Super Admin; the Super Admin is also blocked from self-registering as a Business Owner at both the application RPC and RLS policy. Admin database actions require the Platform Owner profile and AAL2.
- Tenant RLS policies restrict Owners to their own business; catalog reads are shared, catalog writes are Super Admin-only.
- Router context nonce storage is in the private schema with no direct API grants; only service-role database functions can register or consume it.
- Owner SECURITY DEFINER RPCs are intentional: they perform atomic writes that are not granted directly to browser roles and enforce authentication, tenant ownership and active-license checks inside the function. Supabase Advisor reports these as intentional SECURITY DEFINER warnings.
- Supabase Auth leaked-password protection is still disabled in the connected project and must be enabled in Authentication → Settings before public onboarding.

## Deployment and acceptance boundaries
- GitHub Pages deployment and Wi-Fi SaaS CI both succeeded on the latest branch head; Pages reported success for commit `07a33823f8d8f07c31df08e2a93b3e09696293d3`.
- PR #132 and PR #133 remain open/draft and are not merged into `main`.
- No physical Netis/Tenda/TP-Link router has been connected or certified. The real gateway/router test is reserved for the user after code-side completion.
- No live bKash/Nagad payment-provider API is included; manual account instructions and Owner verification are supported.
- Android WebView MFA, real Owner account isolation, and physical router acceptance still need real-device/account tests.
- APK release is not being claimed or delivered as part of this Wi-Fi backend task.
## Owner portal simplification
- The Customer Portal takes its displayed Wi-Fi/SSID name from the router record bound to the signed, one-time gateway context. Owners do not type a second, potentially mismatched SSID into portal branding.
- The Owner portal can configure one mobile number for both bKash and Nagad when that same number is registered for both services; the Customer sees the two payment methods separately. This is manual payment instruction + Owner verification, not a live provider API integration.
- The Customer greeting falls back to a welcome line containing the actual connected router SSID; an Owner-customized welcome message remains supported.
