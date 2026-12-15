# Rumin AI Wi-Fi SaaS — App Integration

## Delivered in this branch
- Added a dedicated **Wi-Fi** navigation entry to the existing Rumin AI Android WebView app shell.
- Added a Wi-Fi SaaS landing view with three distinct surfaces: private Super Admin (locked notice), Business Registration, and Customer Captive Portal preview.
- Bundled the shared Business Registration preview and captive portal preview under Android assets so the app can open them locally without a deployed domain.
- Added a close action for the embedded preview frame.

## Safety and product behavior
- The app landing view does not expose a working Super Admin console. Owner-only login and MFA must be implemented and verified on the server before privileged access is added.
- Business registration is still a non-persistent UI prototype. It must not imply that an application has been submitted.
- The customer portal preview clearly states that payment submission does not grant internet access. Real access requires owner verification followed by a server-authorized router session with a fixed expiry.
- No router API, payment gateway, live database, or public registration URL is connected.

## Verification status
- Source edits and asset paths were checked through GitHub after commit.
- Runtime WebView navigation and Android build have not yet been executed in this environment.
- Before merge: run the Android build workflow, install the resulting build on a test device, verify the Wi-Fi tab, open/close both local previews, and confirm existing Home/Chat/Actions/Settings navigation still works.
