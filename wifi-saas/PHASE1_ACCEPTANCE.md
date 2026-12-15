# Wi-Fi SaaS — Acceptance Gates

## Super Admin
- [x] Password sign-in, TOTP enrollment/challenge and AAL2 enforcement in database helper.
- [x] Business application review, approval + license issue, reject/suspend, license renew/revoke.
- [x] License issuer metadata uses the authenticated Super Admin profile; no phone number is hard-coded in source.
- [x] Router model submission review and publish workflow.
- [ ] Production URL + Android WebView MFA acceptance and RLS negative tests.

## Business Owner / tenant
- [x] Owner Auth sign-up/login UI and pending application RPC source.
- [x] Business Owner is license-gated; owner cannot change own business status or issue licenses; Super Admin cannot self-register as a Business Owner through either RPC or direct RLS-protected insert.
- [x] Tenant-scoped package and duration-pricing UI.
- [x] Portal Builder persistence through tenant-scoped Supabase tables and publish flag.
- [x] Multiple manual payment methods with tenant isolation.
- [x] Router inventory and secure pairing RPC; raw pairing secret is not selectable, and rotation/disable controls are available.
- [x] Router Test Connection command, pairing rotation and disable/revoke lifecycle.
- [x] QR/barcode scanning and label OCR UI helpers (browser camera/OCR availability varies).
- [x] Request Accept/Reject RPC queues router commands; successful router ACK is required before session activation.
- [x] Session expiry is converted into router revoke commands during gateway polling.
- [x] Production Supabase migrations applied through one-time QR/MAC binding, model catalog, pilot cap, dynamic license issuer phone and router policy hardening.
- [x] Owner and Super Admin RLS policies inventoried; shared catalog is read-only to Owners and writable only by AAL2 Super Admin.
- [ ] Run authenticated cross-tenant negative tests with separate real Owner accounts.
- [ ] Browser/Android WebView acceptance for Owner auth, package/portal/payment CRUD and cross-tenant denial.

## Customer Portal
- [x] Signed 10-minute portal context with a server-side one-time nonce bound to the gateway-observed client MAC.
- [x] Public portal endpoint resolves the tenant from a connected router and active license.
- [x] Server-side package/duration pricing and request creation with payment record.
- [x] Per-router/per-phone request rate limit.
- [x] Deploy latest `wifi-router-gateway` v4 and `wifi-customer-portal` v3; both are ACTIVE with JWT verification disabled because they implement router bearer/HMAC context authentication.
- [x] Database schema and Edge Function deployment inventory verified.
- [ ] Verify live router pair → FAS redirect → customer request → owner approval → router ACK on physical hardware.
- [ ] Verify captive portal detection, redirect and walled garden on real phones.

## Router gateway
- [x] Router registry, SHA-256 credential hash, 24-hour pairing window and authenticated outbound gateway API source.
- [x] Command queue, lease/ACK protocol, authorization/revocation and expiry processing.
- [x] OpenWrt/openNDS polling agent + local secure FAS bridge source.
- [x] Linux Universal Gateway agent + systemd service.
- [x] Bangladesh-first Netis/Tenda/TP-Link AP deployment guide and router model catalog review.
- [x] MikroTik RouterOS 7 one-time pair script + scheduled command poller starter; captive-login signed-context bridge remains incomplete.
- [ ] Exact model/firmware pairing, captive portal, authorize, expiry and revoke hardware acceptance.
- [ ] TP-Link Omada controller adapter and other model-specific direct adapters.
- [ ] Mark any model Supported only after the exact hardware test.

## Security review notes
- [x] Catalog RLS SELECT/INSERT/UPDATE/DELETE policies separated; overlapping permissive SELECT policy removed.
- [x] Owner RPCs explicitly reject unauthenticated callers and verify tenant ownership + active license; gateway RPCs are service_role-only.
- [x] Backend-only table CRUD grants and router HMAC signing functions verified.
- [ ] Supabase Auth leaked-password protection remains disabled (pre-existing project setting); enable it in Authentication → Settings before public customer onboarding.
- [ ] Re-check unused-index INFO findings after live customer/router traffic exists.

## Deployment truth
- GitHub Pages deployment succeeded for the Business Owner/Customer portal website.
- Supabase migrations and Edge Functions are deployed and inventoried; latest Wi-Fi SaaS CI validation passed.
- PR #132 and PR #133 remain open/draft and are not merged into `main`.
- No physical router/device test is claimed. The real router testing is reserved for the user after code-side deployment and checks are complete.
- APK is not being delivered as part of this Wi-Fi SaaS task.
