# Rumin Wi-Fi SaaS — Onboarding and Access Flow

## Authority
1. Super Admin manages Business Owner applications, approval, licenses, suspension and platform-level audit.
2. Business Owner manages only their own tenant: router/site, SSID, portal design, packages, payment methods and customer requests.
3. Customer can request a package but cannot enable internet. Only Owner approval plus a successful router command ACK grants access.

## Business Owner
- Open `business-portal/index.html`, register/login using Supabase Auth.
- Submit business name, contact phone and address through `owner_submit_business_application`. The RPC creates a PENDING business and a business_owner profile; client input cannot set status or role to platform_admin.
- Super Admin approves the business and issues a license. Owner workspace remains locked until an active, unexpired license exists.
- Owner manages packages and server-side daily pricing, publishes the portal, adds payment methods, and registers a router.
- Router registration creates a random pairing secret. It is displayed once; only its SHA-256 hash is stored in the database.
- Router must pair within 24 hours using its outbound HTTPS agent. A browser form never marks a router Connected.

## Customer
- Router captive portal redirects the device to the hosted Customer Portal with a short-lived HMAC-signed context.
- Customer Portal validates the context server-side and resolves tenant from the authenticated router ID, not from SSID text or a customer-supplied business ID.
- Customer selects a fixed package or an allowed custom duration, selects one of the tenant's enabled payment methods, and submits phone/transaction reference.
- The server calculates the quote in integer poisha and stores a pending customer request + payment record. Rate limit: at most five recent requests per phone/router within ten minutes.
- Internet remains blocked while request/payment is pending.

## Owner decision and router access
- Owner clicks Accept + Verify or Reject.
- Reject marks request/payment rejected; no access command is created.
- Accept atomically marks payment verified, request accepted, creates a pending Wi-Fi session and queues a router authorize command.
- Router agent leases the command, applies the MAC-specific access rule and ACKs. Only successful ACK starts the session duration timer.
- During gateway polling, expired or tenant-disabled sessions are marked expired and a revoke command is queued. Router agent deauthenticates/removes the device rule and ACKs.
- Failed authorization remains pending with an error; Owner can request retry. No success is reported until router ACK.

## Router agents
- See `ROUTER_AGENT_SETUP.md`.
- Initial target: OpenWrt + openNDS outbound agent and secure FAS bridge.
- MikroTik RouterOS 7 starter script is included; exact RouterOS build/Hotspot profile must be tested.
- TP-Link Omada and other brand adapters are incremental work items. Consumer Wi-Fi routers may operate as APs behind a supported gateway.
- Router API/admin ports must not be exposed to the public Internet. Gateway initiates outbound TLS polling.

## Not included yet
- Live payment-provider API/webhook reconciliation (manual payment verification is implemented as the first workflow).
- Hardware-certified model compatibility and field-tested scripts.
- Automated background expiry independent of a connected gateway agent; expiry/revoke is processed during router polling.
- Production DNS/custom-domain, SMS notifications and provider-specific integrations.
