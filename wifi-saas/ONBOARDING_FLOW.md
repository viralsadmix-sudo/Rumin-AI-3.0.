# Business Onboarding — Single Link / Shared Web App

## Public entry point
A single canonical business registration URL will be published from the Rumin AI Wi-Fi SaaS section, for example:
- `https://wifi.example.com/business/register`

The final production domain is not selected yet. Do not publish an example domain as a real working URL.

## User journey
1. Business owner opens the registration link.
2. Owner submits business name, owner identity/contact, location and requested plan.
3. The server creates a **PENDING_APPLICATION** only; it does not create an active tenant session or grant dashboard access.
4. The platform owner reviews the application inside the private Rumin AI Super Admin section.
5. Owner approves or rejects. Approval alone is not sufficient if a commercial license has not been issued.
6. Platform owner issues/assigns a tenant-bound license and activates the business.
7. The same shared Business Web/PWA application provisions a tenant workspace; no per-business APK or separately built dashboard is required.
8. Business owner signs in and can access only their own tenant records.
9. Suspension, expiry or license revocation blocks protected dashboard APIs server-side.

## Required application states
- DRAFT (client-side only)
- PENDING_APPLICATION
- NEEDS_INFORMATION
- REJECTED
- APPROVED_AWAITING_LICENSE
- ACTIVE
- SUSPENDED
- EXPIRED
- REVOKED

## Phase 1 UI scope
- Public registration screen
- Pending/review status concept
- Owner approval and license status concept in Super Admin
- Business dashboard shell and locked state
- One shared responsive web/PWA codebase

The current HTML is a visual prototype. It intentionally does not submit or persist real data and the submit button is disabled until a backend exists.

## Future API contract (design only)
- `POST /api/v1/business-applications` — public, rate-limited application submission; returns application reference only.
- `GET /api/v1/business-applications/me` — applicant's own status after verified identity.
- `GET /api/v1/admin/business-applications` — Super Admin only.
- `POST /api/v1/admin/business-applications/{id}/approve` — Super Admin only.
- `POST /api/v1/admin/business-applications/{id}/reject` — Super Admin only.
- `POST /api/v1/admin/licenses` — Super Admin only; issues tenant-bound license.
- `GET /api/v1/business/workspace` — requires authenticated owner, ACTIVE tenant and valid license.

## Security constraints
- Public registration can never select a role, tenant ID, license state or approval state.
- Never accept `is_admin`, `super_admin`, `approved`, `active`, `tenant_id` or license grants from client-controlled request fields.
- Super Admin creation is a controlled server bootstrap, not a public UI operation.
- Every business API resolves tenant membership from server-verified identity.
- Rate-limit registration and login; verify phone/email before sensitive status disclosure.
- Audit every approval, rejection, license issuance, suspension and revocation.
- Do not expose router credentials, payment secrets or admin tokens to browser code.
- Do not store real personal data in the current prototype.

## Not implemented in this phase
- Database persistence and real identity verification.
- Actual email/SMS notifications.
- Payment collection or merchant onboarding.
- Router configuration, captive portal enforcement or internet access control.
- Production deployment/domain and PWA service-worker release pipeline.

These features must be implemented and security-tested before the platform is marketed as operational.
