# Phase 1 — Super Admin Dashboard Acceptance Gates

## Implemented in this branch
- Supabase password sign-in for the pre-provisioned Platform Owner; no public Super Admin signup.
- TOTP enrollment and challenge/verification flow in the dashboard.
- `private.is_platform_admin()` requires both `profiles.role = 'platform_admin'` and JWT `aal2`.
- Existing RLS policies use the private helper for privileged platform-owner access.
- Business applications, licenses, requests, payments and audit rows are read from Supabase; empty states are not fabricated.
- Atomic RPCs approve a business and issue a license, issue/renew a license, or reject/suspend a business and revoke active licenses.
- Business and license row changes write audit events through private database triggers.
- No service-role key is shipped in browser or Android code.

## Still required before production
- Verify MFA enrollment and sign-in from the actual production URL and Android WebView.
- Add automated tests for unauthenticated denial, Business Owner denial, AAL1 denial, AAL2 owner success, cross-tenant read/write denial, license expiry and idempotency.
- Add rate limiting and review Supabase Auth password/leaked-password settings.
- Complete Business Owner authentication, onboarding and tenant-scoped workspace.
- Complete customer payment submission, Business Owner payment verification, router access grants and automatic expiry/revocation.
- Verify audit coverage for sign-in, security events, all privileged mutations and outcomes.
- Configure official HTTPS domain and Auth redirect allow-list.

## Owner-only security rules
- Super Admin identity is provisioned out-of-band.
- Every privileged database policy checks the platform-admin role and MFA assurance level.
- Business Owners cannot create platform admins or issue licenses to other businesses.
- Do not put service-role keys, owner credentials or signing secrets in the APK, browser JavaScript or Git.

## Out of scope until router adapters are implemented
- Physical router configuration or firmware flashing.
- Live captive-portal enforcement and walled-garden rules.
- Live bKash merchant integration.
- Customer internet activation and expiry execution.

These features must not be represented as operational until implemented and tested.


## Additional portal ownership and license attribution gates
- [x] Source schema drafted for tenant-scoped owner portal settings and multiple payment methods with owner RLS policies.
- [x] License issuer columns and privileged RPC source enforce the fixed issuer label: Sabbir Ahmed Rubel — Super Admin.
- [x] Super Admin license list displays issuer name and role on every license row.
- [x] Owner Portal Builder and Customer Portal branding preview added to website and Android WebView assets.
- [ ] Apply and review the new migration in Supabase; verify grants and RLS with owner/admin/anonymous test accounts.
- [ ] Replace localStorage preview with authenticated tenant-scoped Supabase persistence and publish flow.
- [ ] Implement secure router/site pairing; synchronize router-reported SSID without using SSID as tenant authentication.
- [ ] Add tenant-isolation negative tests and customer portal resolution tests.
- [ ] Implement payment method management and provider adapters; verify payments server-side.
- [ ] Implement router walled garden, access grants, expiry and revocation.

- [x] Super Admin phone `01784904304` is shown under every license with tap-to-call and WhatsApp links; migration/RPC source stores the fixed issuer phone.
- [ ] Apply migration and verify phone/name/role constraints and issued license records in Supabase.
