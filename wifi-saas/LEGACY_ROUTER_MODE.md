# Rumin Wi-Fi SaaS — Legacy Router Mode

## Primary legacy path: Rumin App Device Control

## Netis WF2409E adapter gate

The current reported router firmware is `V3.3.42541`. Do not infer the hardware revision from the model name or firmware string. Netis publishes separate WF2409E firmware families for H/W V6, V4 (FW 4.0.0.xxxx and later), and MTK H/W V8/V8.1; the vendor explicitly warns that MTK and RTL firmware are not interchangeable. The published V6 notes mention MAC filtering and a device blacklist, but that does not establish that the reported router exposes the same API.

Until the owner confirms the bottom-label `H/W Ver.` and the exact admin interface is verified:

- Rumin may show the phone's current Wi-Fi gateway and local IP addresses.
- Router identity, authentication/session handling, connected-client enumeration, and MAC-filter mutations remain unsupported.
- Do not send guessed login/API requests, enable broad cleartext traffic, alter filter defaults, upgrade firmware, or reset the router.
- The UI must explicitly say that router control is not verified; never display fabricated clients or claim a device was blocked.

Hardware revision reference: Netis WF2409E official download page and Netis FAQ on reading the H/W version from the bottom label.


For an existing consumer router that already terminates PPPoE (including the reported Netis WF2409E), the first legacy mode is **owner-managed local device access control**.

- Keep the router's current PPPoE, WAN, LAN, DHCP, SSID, Wi-Fi security and routing settings unchanged.
- Do not force AP/bridge mode, move PPPoE to another device, or require a Universal Gateway for local management.
- Do not show a customer captive portal or payment flow in this mode.
- The Business Owner registers the router inventory record under their own approved business account.
- The Rumin Android app may discover and manage clients only while the Owner's phone is connected to the same LAN, and only through a verified adapter for the exact router model and firmware.
- The UI must distinguish **Registered** from **Locally reachable**, **Control supported**, and **Block/Unblock verified**. These are separate states.
- If no verified adapter exists, show the router as registered with **Local control not configured / Not controllable yet**. Do not create fake client rows or optimistic Block/Unblock states.

Basic legacy device control must not require customer name, phone number, email, contacts, location, advertising ID, or customer account. Optional device labels belong to the Business Owner and stay tenant-private.

## Local adapter safety requirements

A brand, model, SSID, LAN IP, MAC address or visible web page does not prove that an app-safe management API exists.

Before implementing writes for a model/firmware:
1. Identify the exact firmware and the local admin authentication/session mechanism.
2. Inspect the browser's actual requests for connected-client inventory and MAC filter read/write operations.
3. Document CSRF/session handling, accepted payload format, and error responses.
4. Implement read-before-write, owner confirmation, write, then fresh read-back verification.
5. Preserve the prior filter state and provide a recovery path. Never enable an allowlist without warning that the Owner's own phone/PC could be disconnected.
6. Store any locally entered router credential only in Android Keystore-backed encrypted storage. Never send it to Supabase, analytics, or logs.
7. If the phone is away from the LAN, report **Local only / Not reachable remotely**.

MAC filtering is not strong identity: clients may randomize or spoof MAC addresses, and wired clients may not be affected. The app must explain these limits. Never report a device as blocked/unblocked until the router's applied rule is read back and verified.

## Netis WF2409E V3.3.42541 status

Reported configuration: PPPoE WAN connected, LAN DHCP enabled, SSID Atowar Tea Store, and router menus expose IP Filtering and MAC Filtering. These menu entries do not establish the existence of a stable API or a connected-client endpoint.

**Current implementation status:** Business Owner registration for `legacy_local_app` is implemented in the PR branch. The Android local discovery, credential flow, connected-client reader, Netis MAC-filter adapter, Block/Unblock operations, read-back verification, and physical router validation are not implemented/verified yet. Until that work is complete, the WF2409E must remain registered-only and must not be presented as controllable.

Do not ask for or transmit the ISP PPPoE password. Do not reset or modify the router's working network settings during discovery.

## Optional remote management and captive portal path

Local app control works only while the Owner's phone is on the router LAN. Remote control requires either a vendor-supported cloud API or an always-on site gateway/agent. Never expose the router's admin page to the public Internet.

The separate **AP + Rumin Universal Gateway** topology remains an optional solution when a router has no safe local management adapter, or when the business explicitly needs customer captive portal/payment enforcement. In that topology the gateway becomes the enforcement point and network design may require PPPoE to terminate upstream/on the gateway and the old router to bridge traffic. This is a separate mode and must never be silently imposed on an existing PPPoE router.

## New-router captive portal flow

For a supported hotspot/controller integration or an explicitly configured gateway:
1. Customer joins the business SSID.
2. The captive system redirects to the tenant's Rumin Customer Portal (with browser fallback if the OS popup does not appear).
3. Customer selects a package and submits only the required payment transaction reference/proof.
4. Business Owner verifies payment.
5. Router/gateway acknowledges the single-client authorization.
6. Session duration starts only after successful ACK; expiry/revoke blocks that client again.

Fail closed when the gateway is absent, the authorization ACK fails, or IPv6 enforcement is not controlled. Do not imply that a stock router becomes captive-portal capable merely because it was registered in the dashboard.

## Acceptance tests — legacy local mode

- Register a router under the authenticated active Business Owner; another tenant cannot see or control it.
- Registration does not require a Gateway pairing secret and does not change router settings.
- On the same LAN, the app identifies the router and exact firmware before offering controls.
- Connected client inventory is accurate and does not require customer identity data.
- A test device can be blocked/unblocked only after explicit confirmation and router read-back.
- The Owner's own device remains recoverable; previous filter state can be restored.
- Leaving the LAN changes the UI to local-unavailable and never implies remote control.
- Unsupported firmware stays read-only / not controllable.
