# Rumin Wi-Fi SaaS — Tenant Portal & License Architecture

## Product ownership
- **Platform owner / Super Admin:** Sabbir Ahmed Rubel. Every issued license must visibly and durably identify the issuer as **Sabbir Ahmed Rubel — Super Admin**. The database stores issuer name and role; privileged license RPCs set these values server-side. A browser must never be able to choose or override them.
- **Business Owner:** owns and customizes the customer-facing portal home page for their own tenant. The Super Admin manages platform governance and security, not the daily visual design of each customer portal.
- **Customer:** sees only the published portal for the Wi-Fi site they actually joined.

## Authority and tenant hierarchy
- **Super Admin (platform owner):** controls the platform and Business Owner lifecycle: review applications, approve/reject owners, issue/renew/revoke licenses, suspend/reactivate businesses, and inspect platform-level audit/security status.
- **Business Owner:** after Super Admin approval and an active license, controls only their own tenant workspace: router/site inventory and pairing, SSID-to-site association, Customer Portal design/publication, packages, payment methods, customer requests, and accept/reject decisions.
- **Customer:** can view the portal resolved for the connected site, submit a package/payment request, and see request status. A customer cannot activate internet directly.
- **Enforcement:** Business Owner approval is necessary but not sufficient on its own; a trusted backend router adapter must successfully grant the specific device/session. No browser-side button can issue router credentials or bypass the walled garden.
- **Tenant isolation:** every owner query and mutation is scoped to the authenticated owner’s business ID. Super Admin privileges do not grant Business Owners cross-tenant visibility.

## Owner-controlled Customer Portal Builder
The Owner workspace will manage:
- Business logo, banner/background, brand colors, portal title, welcome text and language.
- SSID display name, with a read-only detected/registered SSID value where the router integration can supply it.
- Package cards, duration, speed/data allowance, price and display order.
- Payment methods: multiple manual methods (e.g. bKash, Nagad, Rocket, bank transfer, cash/other) and future gateway adapters. Each method can be enabled/disabled and can have its own customer-facing account number, label and instructions.
- Contact details, terms, instructions, section order and publish/unpublish state.
- A live preview before publishing.

## SSID and tenant identity
SSID is a display/association attribute, not an authentication secret. The server must map a securely paired router/site identity to exactly one tenant. A router-reported SSID can synchronize the portal's displayed Wi-Fi name; an Owner may separately choose a welcome title. The customer browser must not select a tenant by submitting an arbitrary tenant ID or by trusting SSID text alone.

## Customer access lifecycle
1. Router places an unauthenticated station in a walled garden: captive portal, DNS needed for portal, and explicitly allowed payment/verification endpoints only.
2. Portal resolves tenant from the router/site binding and displays that tenant's published branding, packages and enabled payment methods.
3. Server calculates/revalidates package price in integer poisha. Customer submits payment reference/details; request remains pending.
4. Business Owner verifies payment and approves/rejects the request.
5. Only a private backend router adapter can authorize the specific station/session. Browser code cannot grant internet access.
6. Backend records expiry and revokes router access automatically when the purchased duration ends.
7. All decisions, payment verification, portal publication and router grants/revocations are auditable.

## Optional Owner phone
Phone pairing is optional and must use explicit owner consent, authenticated device pairing, scoped permissions and revocation. It is not assumed to provide silent control of SMS, payment apps or the device. Prefer supported provider APIs/webhooks; use phone-side workflows only where Android and the payment provider permit them.

## Data model added by migration
- business_portal_settings: one owner-editable portal configuration per business tenant.
- business_payment_methods: multiple tenant-scoped payment methods, including manual methods and future gateway adapter identifiers.
- business_licenses.issued_by_name and .issued_by_role: mandatory attribution for each license, written by privileged RPCs.

## Security boundaries
- Tenant isolation is enforced by database RLS and server-side router/site resolution.
- Owner writes are limited to businesses where businesses.owner_user_id = auth.uid() and the business is approved.
- No anonymous table policy exposes tenant portal data. A future public portal endpoint must resolve tenant from trusted router context and return only published, safe-to-display fields.
- Provider secrets, router credentials, admin keys and payment API secrets must remain server-side; do not place them in browser JavaScript or APK assets.
- Customization is limited to validated fields and structured layout data; never execute arbitrary owner-supplied HTML or JavaScript.

## Delivery status
This commit introduces the schema/RLS source and the implementation contract. It does **not** apply the migration to Supabase, complete Owner authentication, connect router hardware, verify payments or activate customer internet. Those remain separate implementation and acceptance gates.
