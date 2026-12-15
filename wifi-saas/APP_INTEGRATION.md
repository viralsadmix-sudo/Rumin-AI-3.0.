# Rumin AI Wi-Fi SaaS — App Integration

## Delivered in this branch
- Shared Wi-Fi SaaS landing page in website and Android asset copies.
- Dedicated Wi-Fi navigation entry in the Android app shell.
- Bundled Business Portal and Customer Portal previews.
- Connected Super Admin page in both website and Android assets.
- Super Admin password login, TOTP MFA enrollment/challenge and database-backed AAL2 authorization.
- Live Super Admin views for business applications, licenses, customer requests, payment records and audit events.
- Business approve/reject/suspend and license issue/renew/revoke actions backed by Supabase policies and RPCs.

## Security
- The browser contains only the Supabase publishable key; no service-role key or admin password is embedded.
- RLS requires a Platform Owner profile and a verified AAL2 session for privileged admin access.
- Public registration cannot create or promote a Super Admin.
- Business and license mutations are audited by database triggers.
- Customer payment submission still does not activate internet. Router enforcement is not implemented.

## Verification still required
- CI must pass for the latest branch head.
- Verify TOTP enrollment and login from browser and Android WebView.
- Verify AAL1, non-admin and unauthenticated requests are denied.
- Verify approve/reject/suspend/license operations and corresponding audit events with a test business.
- Build and install the Android app; verify Wi-Fi navigation and embedded Admin page.
- Signed release APK and real device testing are separate from this code-side work.

## Shared backend
The website and Android app use the same Supabase project and database policies. The Business Portal, Customer Portal, payment provider and router gateway remain preview-only until their server-side workflows are implemented.
