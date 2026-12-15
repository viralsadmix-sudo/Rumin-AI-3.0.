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
- [x] Router inventory and secure pairing RPC source; raw pairing secret is not selectable.
- [x] QR/barcode scanning and label OCR UI helpers (browser camera/OCR availability varies).
- [x] Request Accept/Reject RPC queues router commands; successful router ACK is required before session activation.
- [x] Session expiry is converted into router revoke commands during gateway polling.
- [x] Apply the base license/portal and owner/router schema migrations to the production Supabase project; table inventory confirms the tenant/router tables and columns exist.\n- [ ] Apply the follow-up router lifecycle controls and foreign-key index migrations; verify RLS with admin/owner/other-owner/anonymous identities.
- [ ] Browser/Android WebView acceptance for Owner auth, package/portal/payment CRUD and cross-tenant denial.

## Customer Portal
- [x] Signed short-lived HMAC context binds portal session to a router ID and client MAC.
- [x] Public portal endpoint resolves the tenant from a connected router and active license.
- [x] Server-side package/duration pricing and request creation with payment record.
- [x] Rate limit on request submissions.
- [x] Deploy initial `wifi-router-gateway` and `wifi-customer-portal` Edge Function versions; both are ACTIVE with JWT verification disabled because they implement router bearer/HMAC context authentication.\n- [ ] Redeploy the latest source revisions after router-disable lifecycle and TypeScript hardening changes; verify live signed-context issue/verify flow.
- [ ] Verify captive portal detection, redirect and walled garden on real phones.

## Router gateway
- [x] Router registry, SHA-256 credential hash, 24-hour pairing window and authenticated outbound gateway API source.
- [x] Command queue, lease/ACK protocol, authorization/revocation and expiry processing.
- [x] OpenWrt/openNDS polling agent + local FAS bridge source.
- [x] MikroTik RouterOS 7 starter script source.
- [ ] Exact model/firmware pairing, captive portal, authorize, expiry and revoke hardware acceptance.
- [ ] TP-Link Omada controller adapter and other model-specific adapters.
- [ ] Mark any model Supported only after the exact hardware test.

## Deployment truth
- Source code being committed does not mean production deployment. The first two schema migrations and initial Edge Function versions are deployed; the follow-up migration and latest function revisions still require deployment confirmation.
- The real router/device testing is reserved for the user after code-side deployment and checks are complete.
