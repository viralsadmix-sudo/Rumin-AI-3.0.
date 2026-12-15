# Phase 1 — Super Admin Dashboard Acceptance Gates

## Scope
Phase 1 delivers the Wi-Fi SaaS dashboard structure and its secure backend contract. It does not connect physical routers or activate customer internet.

## Owner-only Super Admin
- Super Admin identity is provisioned only by a controlled server-side bootstrap process.
- No public registration endpoint can create or promote a Super Admin.
- Require MFA for Super Admin sessions.
- Enforce owner role and permissions on every privileged API request.
- Use secure, revocable sessions and login rate limiting.
- Log sign-in, approval, license, feature-flag, and security actions with actor, timestamp, target, and outcome.
- Do not store owner credentials or signing secrets in the Android APK, browser JavaScript, or Git repository.

## Business onboarding and licensing
- Registration creates a pending application only.
- Dashboard access is denied until both owner approval and an active license are present.
- License is bound to one tenant and has explicit status, validity window, plan, and limits.
- Suspension or revocation is enforced server-side on subsequent requests and active sessions.
- Business owners cannot create platform admins or issue licenses to other businesses.

## Tenant isolation
- Resolve tenant membership from the authenticated server session.
- Never trust a client-supplied tenant ID as authorization.
- Apply tenant scope to every business-owned query and mutation.
- Add negative tests proving Tenant A cannot read, update, enumerate, or export Tenant B records.

## Dashboard behavior
- Empty/loading/error states must be explicit; never fabricate live counts.
- Prototype metrics remain placeholders until API-backed data exists.
- Privileged controls stay disabled until server-side authorization is implemented.
- Do not publish the current static prototype as a live admin console.

## Security test gates
- Unauthenticated request to any admin endpoint is denied.
- Business Owner request to admin endpoint is denied.
- Non-owner platform staff cannot perform owner-only actions unless a future explicit permission is granted.
- Cross-tenant read/write attempts are denied.
- Expired, revoked, or suspended licenses deny protected business operations.
- Duplicate approval/license/payment events are idempotent.
- Audit events are generated for every privileged mutation.

## Out of scope for Phase 1
- Physical router configuration or firmware flashing.
- Live captive portal enforcement.
- bKash live merchant integration.
- Customer internet activation or expiry execution.

These remain future phases and must not be represented as operational until implemented and tested.
