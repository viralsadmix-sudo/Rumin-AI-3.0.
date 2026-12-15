# Rumin AI — Wi-Fi SaaS

This is a separate SaaS module inside the Rumin AI project. It is not a separate APK per customer.

## Product surfaces
- **Rumin AI Super Admin:** private platform-owner control surface.
- **Business Portal (Web/PWA):** one shared web application; each approved business sees only its own tenant workspace.
- **Customer Captive Portal:** router-bound gateway page; customers initially receive gateway-only access.

## Non-negotiable rules
1. The platform-owner Super Admin identity is provisioned out-of-band. Public registration must never create a Super Admin.
2. Business registration does not grant access. A business needs an owner-issued/approved license and an active account.
3. All business data is tenant-scoped and enforced server-side, not only in the browser.
4. On Wi-Fi association, unauthenticated customers get access only to the captive portal and explicitly allow-listed payment endpoints.
5. Payment submission is not internet activation. A Business Owner must verify and approve before the router grants internet access.
6. The approved device/session is granted access only for the purchased duration. Expiry revokes access automatically.
7. Router compatibility and enforcement must be verified per exact model, hardware revision, and firmware.

## Phase 1 scope
Build the Super Admin dashboard UI and establish its backend/security contract. Do not expose a static preview as a live admin console. Until server-side authentication and authorization exist, the dashboard is a non-production UI prototype only.

## Planned module layout
- `super-admin/`: platform-owner dashboard.
- `business-portal/`: shared web/PWA workspace for licensed businesses.
- `customer-portal/`: captive gateway UI.
- `backend/`: authentication, licensing, tenant isolation, audit, feature flags and APIs.
- `router-adapters/`: model-specific integrations, implemented after the platform foundation.

## Phase 1 security gate
No production deployment until owner-only Super Admin authentication, MFA, server-side role checks, tenant isolation, audit logs, secret handling, and automated authorization tests pass.


## Website + Android app relationship
- The website entry point is `wifi-saas/index.html`.
- The Rumin AI Android app opens the bundled copy of that same website entry point from its dedicated Wi-Fi section.
- Both are intended to use one future HTTPS API and one tenant-aware database; do not create separate per-business APKs or independent business databases.
- The current website and app pages are static UI previews. They are not yet deployed to a public domain and are not connected to a shared backend.
- Before production, configure one official domain and API base URL, enforce the same server-side identity/tenant/license rules for web and app, and use secure sessions/MFA for the platform owner.
