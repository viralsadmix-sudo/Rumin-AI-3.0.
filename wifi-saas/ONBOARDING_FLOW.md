# Business Owner Onboarding — Single Owner Link

## Owner-facing URL
- Registration and Owner Portal: `https://viralsadmix-sudo.github.io/Rumin-AI-3.0./business-portal/`
- This is the only link to share with a prospective Business Owner. Registration and the Owner Dashboard preview live on the same page.
- Do not share the Customer Portal or any private platform-owner/admin route with Business Owners.

## Customer-facing URL
- Customer captive portal preview: `https://viralsadmix-sudo.github.io/Rumin-AI-3.0./customer-portal/`
- This link is for customers only as a preview. In production, the router's captive-portal mechanism must redirect connected devices to a tenant-specific customer portal.

## User journey
1. Business owner opens the Owner link and submits business name, owner identity/contact and location.
2. The server creates a PENDING_APPLICATION only; it does not create an active tenant session or grant dashboard access.
3. Platform Owner reviews the application in the private Super Admin system. Business Owners are not shown or given that route.
4. Platform Owner approves or rejects the application and issues a tenant-bound license.
5. Only after approval AND an active license, the owner can sign in to the shared Business Owner application.
6. Owner creates packages (duration, speed/data allowance and price), for example 24 hours, 1, 2, 3, 7, 15, 20 or 30 days.
7. Owner configures a per-day price and maximum allowed duration. Customer joins the Wi-Fi and the router redirects them to the Customer Captive Portal. Customer can choose a quick duration or type any whole-number duration within the Owner's limit (e.g. 4, 5, 11 or 12 days). The portal calculates total = requested days × Owner-configured daily price; the customer cannot edit the calculated price. Customer submits request/payment details.
8. The correct Business Owner receives the request and verifies payment, then accepts or rejects it.
9. Only an accepted, valid request should cause the backend to authorize that customer's router session. Package expiry must revoke access.

## Current UI preview
- Owner registration and dashboard are separate tabs on the same Owner link.
- Owner can configure per-day price and maximum allowed duration in the Owner Dashboard preview. Customer portal reads that setting in the same browser origin and calculates the total for a customer-entered integer number of days. This localStorage bridge is preview-only, not authoritative pricing.
- Dashboard preview includes package creation with duration choices, a customer request list, and Accept/Reject preview actions.
- Preview actions update only the page UI; they do not save data, notify an owner, charge a customer, or change router access.
- Registration submission is disabled until backend identity, persistence, validation and anti-abuse controls exist.
- The Customer Portal is a separate customer-facing page and must not expose the Owner Dashboard or Super Admin.

## Required API and security behavior (future backend)
- `POST /api/v1/business-applications` — public, rate-limited application submission; returns application reference only.
- `GET /api/v1/business-applications/me` — applicant's own status after verified identity.
- `GET /api/v1/business/workspace` — authenticated owner, ACTIVE tenant and valid license only.
- `POST /api/v1/business/packages` — create/update packages within the authenticated tenant.
- `PUT /api/v1/business/pricing/duration` — owner sets server-validated daily price and allowed maximum duration for their own tenant.
- Customer price quote must be calculated or revalidated server-side from the tenant's stored rate; never trust a browser-submitted total. Store currency in integer minor units (poisha) to avoid floating-point rounding.
- `GET /api/v1/customer/packages` — resolve packages for the router's tenant, not a client-supplied tenant ID.
- `POST /api/v1/customer/access-requests` — create a pending package/access request.
- `POST /api/v1/business/access-requests/{id}/approve` and `/reject` — only the owner authorized for that request's tenant.
- `POST /api/v1/router/sessions/authorize` and `/revoke` — private router adapter service; never trust browser requests to directly authorize access.
- `GET /api/v1/admin/business-applications`, approval and license endpoints — Super Admin only.

## Security constraints
- Public registration cannot choose a role, tenant ID, license state or approval state.
- Never accept `is_admin`, `super_admin`, `approved`, `active`, `tenant_id` or license grants from client-controlled fields.
- Super Admin identity is provisioned only by a controlled server-side bootstrap, protected by MFA and server-side RBAC.
- Every business API resolves tenant membership from the authenticated server session; enforce tenant scope for every read and write.
- Business Owners cannot create platform admins, approve themselves, issue licenses or see another tenant's customers.
- Audit approval, rejection, package changes, payment decisions, license actions and router authorization/revocation.
- Router credentials, payment secrets and admin tokens must never be stored in browser code or APK assets.

## Not implemented yet
- Database persistence, real login/identity verification and account approvals.
- Real notifications, payment verification and owner-specific tenant routing.
- Router integration, automatic captive-portal redirect, internet authorization and expiry revocation.
- Production-grade Super Admin authorization, MFA and audit-backed API enforcement.
- Production custom domain and final hosting hardening.

The current GitHub Pages site is a static UI preview, not an operational Wi-Fi service.


## Owner-managed portal design
- After approval and license activation, the Business Owner will manage the full customer-facing home page from the Owner Dashboard Portal Builder.
- Owner-controlled fields include SSID display name, separate portal title, welcome text, logo/banner, colors, language, packages, payment methods/account instructions, contact information and terms.
- If the router adapter reports the active SSID, the backend synchronizes it to the tenant portal's SSID display field. The Owner may still choose a separate welcome title.
- The current Portal Builder is a local browser preview only. Production must persist settings in business_portal_settings and resolve them through a trusted router/site binding.
- Payment methods are tenant-scoped records; manual methods can be configured independently and future payment gateways use provider adapters. API secrets must remain server-side.
- Every license must show issuer attribution: **Sabbir Ahmed Rubel — Super Admin**. The database and privileged license RPCs, not client form fields, enforce that attribution.

- Mandatory license footer identity includes **Sabbir Ahmed Rubel — Super Admin — 01784904304** with tap-to-call (`tel:`) and WhatsApp direct-contact link. The phone is fixed in the privileged database issuance RPC, not supplied by a client.
