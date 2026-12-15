# Rumin AI — Wi-Fi SaaS

Rumin Wi-Fi SaaS is a shared multi-tenant platform. It is not a separate APK per Business Owner.

## Authority model
- **Super Admin (Sabbir Ahmed Rubel):** approves/rejects Business Owner applications, issues/renews/revokes licenses, suspends businesses and manages platform security/audit.
- **Business Owner:** after approval and an active license, manages only their own router/site, SSID, Customer Portal, packages, payment instructions, customer requests and internet sessions.
- **Customer:** joins a Wi-Fi, receives the correct site portal, selects a package, submits payment details and waits for Owner approval.
- Business Owners cannot approve themselves, change their own business status, issue licenses or see another tenant's records.

## Implemented in source
- Super Admin password login + TOTP MFA; privileged database actions require AAL2.
- License issuer phone is read from the authenticated Super Admin profile; no personal phone number is hard-coded in source.
- Business Owner sign-up/login, pending business application RPC, license-gated Owner workspace.
- Owner package CRUD, per-day pricing, Customer Portal Builder and publish state.
- Multiple tenant-scoped manual payment methods.
- Router inventory and pairing registration with one-time random bearer credential; credential hash is never selectable by browser clients.
- QR/barcode camera scanner (when supported by the browser) and router-label OCR helper.
- Signed short-lived customer portal context: router agents request the context; customers never receive router credentials.
- Customer Portal resolves its tenant from the signed router context, displays the tenant's packages/payment methods and submits a pending request with server-calculated amount.
- Owner Accept/Reject workflow atomically records the decision and queues a router command.
- Router command leasing/ACK, session activation only after successful router ACK, and expiry/revocation commands during gateway polling.
- OpenWrt/openNDS agent + local secure FAS bridge and a MikroTik RouterOS 7 starter adapter.
- Web and Android WebView Owner/Customer/Super Admin pages are synchronized.

## Backend
- Supabase project ref: `jzhrngxneitdbzqtxbdn`.
- SQL source: `backend/migrations/`.
- Edge Function source: `backend/functions/`.
- Edge Functions use the injected service-role key server-side only; it is never in browser/APK code.
- A private database HMAC key signs/verifies short-lived portal contexts; only service_role can call the signing RPCs.
- Router credentials are stored as SHA-256 hashes and never returned to the Owner UI after initial display.
- Customer access is not activated by payment submission or browser code. The router agent must apply the command and ACK before the session becomes active.

## Initial router targets
1. MikroTik RouterOS 7 — initial starter script, requires exact model/firmware and Hotspot test.
2. OpenWrt + openNDS — first full outbound polling/FAS agent target; requires OpenWrt 22.03+ compatible build.
3. TP-Link Omada — planned controller adapter.
4. Tenda, Netis, D-Link, Huawei, ZTE, Mercusys, Xiaomi, ASUS, Totolink, Cudy, Linksys and Generic — model-specific direct adapter or supported Universal Gateway fallback.

Brand alone never means supported. Mark a model Connected only after authenticated pairing; mark it Supported only after captive portal, request, owner approval, authorize, expiry and revoke tests on the exact model/firmware.

## Verified deployment snapshot — 2026-12-15
- Production Supabase migration inventory includes the license/portal, owner/router, router lifecycle, foreign-key index and service-role grant migrations.
- `wifi-router-gateway` is ACTIVE at version 3; `wifi-customer-portal` is ACTIVE at version 2.
- Service-role CRUD grants were checked for the backend adapter tables. Authenticated Owner access to `business_routers` is column-limited; the credential hash is not selectable.
- Owner RPCs are SECURITY DEFINER with an empty search_path and authenticated-only grants; router signing/claim/ACK RPCs are service_role-only.
- Database HMAC sign/verify round-trip passed. RLS policy inventory was inspected.
- GitHub Pages deployment of the Owner/Customer website succeeded; the latest documentation-only deployment is running.
- No real router has been connected or hardware-tested. The first full portal/FAS path is OpenWrt + openNDS; MikroTik RouterOS 7 has a command poller starter, but its captive-login signed-context bridge is still incomplete.
- APK release workflow is manual-only until the website milestone is accepted.

## Deployment and acceptance boundaries
- SQL migrations and Edge Functions are committed as source. Live deployment must be confirmed by Supabase migration/function inventory; a Git commit alone is not deployment.
- The Owner/Customer UI can run only after the migrations and Edge Functions are deployed.
- Router firmware scripts are starter agents and must be checked against the exact device build. No real hardware test has been claimed.
- Before first production customer: verify Supabase auth email settings, domain redirects, RLS negative tests, payment reconciliation, gateway reconnect, IPv4/IPv6 walled garden and router expiry/revoke.
- Live bKash/Nagad API payment is not included; manual owner-configured payment methods are supported, with Owner verification.
