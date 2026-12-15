# Wi-Fi SaaS — Acceptance Gates

## Super Admin
- [x] Password sign-in, TOTP enrollment/challenge and AAL2 enforcement in database helper.
- [x] Business application review, approval + license issue, reject/suspend, license renew/revoke.
- [x] License issuer name, role and direct phone attribution in source.
- [ ] Production URL + Android WebView MFA acceptance and RLS negative tests.

## Business Owner / tenant
- [x] Owner Auth sign-up/login UI and pending application RPC source.
- [x] Business Owner is license-gated; owner cannot change own business status or issue licenses.
- [x] Tenant-scoped package and duration-pricing UI.
- [x] Portal Builder persistence through tenant-scoped Supabase tables and publish flag.
- [x] Multiple manual payment methods with tenant isolation.
- [x] Router inventory and secure pairing RPC; raw pairing secret is not selectable, and rotation/disable controls are available.
- [x] Router Test Connection command, pairing rotation and disable/revoke lifecycle.
- [x] QR/barcode scanning and label OCR UI helpers (browser camera/OCR availability varies).
- [x] Request Accept/Reject RPC queues router commands; successful router ACK is required before session activation.
- [x] Session expiry is converted into router revoke commands during gateway polling.
- [x] Apply license/portal, owner/router schema, router lifecycle controls and foreign-key index migrations to production Supabase; table inventory confirms the schema.
- [x] Apply least-privilege service_role CRUD grants for the Edge Function adapter tables; verified grants through information_schema.
- [x] Verify Owner and Super Admin RLS policies; customer request/payment direct writes are revoked and routed through guarded RPCs.
- [ ] Run authenticated cross-tenant negative tests with separate real Owner accounts.
- [ ] Browser/Android WebView acceptance for Owner auth, package/portal/payment CRUD and cross-tenant denial.

## Customer Portal
- [x] Signed short-lived HMAC context binds portal session to a router ID and client MAC.
- [x] Public portal endpoint resolves the tenant from a connected router and active license.
- [x] Server-side package/duration pricing and request creation with payment record.
- [x] Rate limit on request submissions.
- [x] Deploy latest `wifi-router-gateway` v3 and `wifi-customer-portal` v2; both are ACTIVE with JWT verification disabled because they implement router bearer/HMAC context authentication.
- [x] HMAC portal context sign/verify round-trip passed in a database smoke test.
- [ ] Verify live router pair → FAS redirect → customer request → owner approval → router ACK on physical hardware.
- [ ] Verify captive portal detection, redirect and walled garden on real phones.

## Router gateway
- [x] Router registry, SHA-256 credential hash, 24-hour pairing window and authenticated outbound gateway API source.
- [x] Command queue, lease/ACK protocol, authorization/revocation and expiry processing.
- [x] OpenWrt/openNDS polling agent + local secure FAS bridge source.
- [x] MikroTik RouterOS 7 one-time pair script + scheduled command poller source; captive-login signed-context bridge remains incomplete.
- [ ] Exact model/firmware pairing, captive portal, authorize, expiry and revoke hardware acceptance.
- [ ] TP-Link Omada controller adapter and other model-specific adapters.
- [ ] Mark any model Supported only after the exact hardware test.

## Security review notes
- [x] RLS catalog policies consolidated; overlapping permissive policies removed and auth.uid() initialization-plan warnings cleared.
- [x] Backend-only table CRUD grants and router HMAC signing functions verified. Owner RPCs use SECURITY DEFINER with empty search_path, authenticated-only execute grants and explicit tenant ownership checks; router RPCs are service_role-only. Supabase Advisor still labels these intentional Owner RPCs as SECURITY DEFINER warnings.
- [ ] Supabase Auth leaked-password protection remains disabled (pre-existing project setting); enable it in Authentication → Settings before public customer onboarding.
- [i] Unused-index INFO findings are expected before live customer/router traffic; re-check after usage data exists.

## Deployment truth
- GitHub Pages Owner/Customer portal source is deployed. Supabase schema migrations and latest Edge Function versions are deployed and inventoried. The Wi-Fi SaaS CI validation passed on the latest validation commit. The APK release workflow is manual-only until the website milestone is accepted.
- The real router/device testing is reserved for the user after code-side deployment and checks are complete.
