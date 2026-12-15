# Rumin AI — Wi-Fi SaaS

This is a shared SaaS module inside Rumin AI, not a separate APK per business.

## Product surfaces
- **Super Admin:** private platform-owner console at `super-admin/index.html`.
- **Business Portal:** shared owner workspace (registration UI remains a prototype).
- **Customer Captive Portal:** gateway UI (router enforcement remains unimplemented).

## Implemented in the current backend-connected admin branch
- Supabase password authentication; no public Super Admin registration.
- TOTP authenticator enrollment/challenge/verification.
- Database RLS helper requires the JWT assurance level `aal2` and the `platform_admin` profile role.
- Live reads for businesses, licenses, customer requests, payment records and audit history.
- Atomic business approval + license issuance, business reject/suspend + active-license revocation, license renewal and license revocation.
- Database audit triggers for business and license insert/update/delete actions.
- Publishable Supabase key only in the browser; no service-role or secret key is included.

## Product/security invariants
1. Public registration must never create or promote a Super Admin.
2. Business registration does not grant access. A business needs platform-owner approval and an active license.
3. Tenant isolation must be enforced server-side, not only in the browser.
4. Unauthenticated hotspot customers must receive gateway-only access plus explicit walled-garden endpoints.
5. Payment submission is not internet activation. A Business Owner must verify payment before router access is granted.
6. A device/session must be limited to the purchased duration; expiry must revoke access.
7. Router compatibility must be verified for each exact model, hardware revision and firmware.

## Current limitations — not production-ready yet
- Business Owner registration/login and tenant dashboard are not connected.
- Customer captive portal is not connected to payment submission or router gateway enforcement.
- bKash/payment provider integration is not connected.
- Router adapters, walled-garden enforcement, session grant/revoke and automatic expiry are not implemented.
- Tenant-isolation negative tests, login/session hardening tests and full end-to-end tests remain required.
- Super Admin UI has not yet passed a real browser/WebView acceptance test or a signed Android release build.

## Database and migrations
- Supabase project ref: `jzhrngxneitdbzqtxbdn`.
- SQL migration source files are under `backend/migrations/`.
- Super Admin database operations require a verified TOTP session (AAL2); do not add a service-role key to browser or Android assets.
- The publishable key is intentionally public. RLS and MFA are the authorization boundary.

## Website + Android app relationship
- Website entry point: `wifi-saas/index.html`.
- Android app uses the bundled copy under `app/src/main/assets/wifi-saas/`.
- Both point to the same Supabase project and use the same server-side authorization.
- Before production, configure the official HTTPS domain, allowed Auth redirect URLs, tenant-safe Business Portal APIs, router integration and automated security tests.


## New owner-portal and license work (source committed; not yet deployed)
- Owner-controlled Customer Portal Builder preview: SSID label, portal title/welcome text, logo/banner URLs, brand colors, language, contact, terms and multiple payment-method instructions.
- Customer Portal preview reads the same-origin owner branding configuration; the Android WebView copies are kept in sync.
- New migration source adds tenant-scoped portal settings and multiple payment-method records with owner RLS policies.
- Every license is attributed to **Sabbir Ahmed Rubel — Super Admin**. New license RPCs write the issuer identity server-side, and the Super Admin license table displays it under each license.
- SSID is used for display/association only. A securely paired router/site binding must determine the tenant; SSID text alone is never trusted as authentication.
- See PORTAL_AND_LICENSE_ARCHITECTURE.md for the system boundary and data model.

## Newly introduced work is still preview/schema only
- The Portal Builder currently saves to browser localStorage for same-browser preview; it is not yet persisted to Supabase or published to customer devices.
- The new migration is committed as source only and has not been applied to the live Supabase project.
- Router/site pairing, walled-garden rules, live customer portal tenant resolution, payment verification, provider API adapters and access expiry/revocation remain unimplemented.

- Every license also displays direct Super Admin contact: **01784904304** (tap-to-call) and WhatsApp contact; the issuer phone is stored server-side by the license RPCs.
